package com.zetilace.gallery.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.zetilace.gallery.GalleryApp
import com.zetilace.gallery.MainActivity
import com.zetilace.gallery.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the process alive while [FileJobs] works, and shows its progress. */
class FileJobService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val jobs by lazy { (application as GalleryApp).container.jobs }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var updates: Job? = null
    private var lastStart = 0

    override fun attachBaseContext(base: Context) {
        val settings = (base.applicationContext as GalleryApp).container.settings.settings.value
        val language = settings?.let { languageOverride(it.language) }
        super.attachBaseContext(if (language == null) base else base.createConfigurationContext(language))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        if (intent?.action == ACTION_CANCEL) jobs.cancel()
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION,
                notification(jobs.running.value),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } catch (e: IllegalStateException) {
            // The daily limit of Android 15 is used up. The job goes on while the app is open.
            Log.w(TAG, "Not allowed to run in the foreground", e)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (updates?.isActive != true) {
            updates = scope.launch {
                while (jobs.isBusy) {
                    notifications.notify(NOTIFICATION, notification(jobs.running.value))
                    delay(UPDATE_MS)
                }
                stop()
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15 and later allow six hours a day. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        jobs.cancelAll()
        updates?.cancel()
        stop()
    }

    override fun onDestroy() = scope.cancel()

    private fun stop() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Does nothing if another start is on its way.
        stopSelf(lastStart)
    }

    private fun notification(job: RunningJob?): Notification {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.job_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
        if (job == null) {
            return builder.setContentTitle(getString(R.string.job_finishing)).setProgress(0, 0, true).build()
        }
        val title = when (job.kind) {
            JobKind.Copy -> R.string.job_copying
            JobKind.Move, JobKind.MoveBack -> R.string.job_moving
            JobKind.Trash -> R.string.job_trashing
            JobKind.Restore -> R.string.job_restoring
            JobKind.Delete -> R.string.job_deleting
        }
        val permille = if (job.totalBytes > 0) (job.bytes * 1000 / job.totalBytes).toInt() else 0
        builder.setContentTitle(getString(title))
            .setContentText(getString(R.string.job_progress, job.items, job.count))
            .setProgress(1000, permille, job.totalBytes == 0L)
        if (!job.isCancelling) {
            val cancel = PendingIntent.getService(
                this,
                0,
                Intent(this, FileJobService::class.java).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, getString(R.string.cancel), cancel)
        }
        return builder.build()
    }

    companion object {
        private const val TAG = "FileJobService"
        private const val ACTION_CANCEL = "com.zetilace.gallery.CANCEL"
        private const val CHANNEL = "file-jobs"
        private const val NOTIFICATION = 1
        private const val UPDATE_MS = 500L

        /**
         * A plain start, because the app is visible: after `startForegroundService`, the system would kill the app
         * if [onStartCommand] is not allowed to show its notification.
         */
        internal fun start(context: Context) {
            try {
                context.startService(Intent(context, FileJobService::class.java))
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Could not start", e)
            }
        }
    }
}
