package com.zetilace.gallery.ui.edit

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.zetilace.gallery.R
import com.zetilace.gallery.data.CropArea
import com.zetilace.gallery.data.PhotoEdit
import com.zetilace.gallery.data.Turn
import com.zetilace.gallery.ui.components.BarButton
import com.zetilace.gallery.ui.components.ScreenTitle
import com.zetilace.gallery.ui.components.stableInsets
import com.zetilace.gallery.ui.files.DialogButton
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.theme.ZetilaceTheme
import kotlin.math.min
import kotlin.math.roundToInt

private val Margin = 24.dp
private val Reach = 28.dp
private val SmallestSide = 48.dp
private val ChipShape = RoundedCornerShape(24.dp)
private const val DIMMED = 0.6f

/** Covers the window while a photo is edited. */
@Composable
fun EditScreen(model: EditViewModel, keep: suspend (file: String, target: String) -> Boolean) {
    val context = LocalContext.current
    val notice = model.notice
    if (notice != null) {
        val text = stringResource(
            when (notice) {
                EditNotice.NotSaved -> R.string.edit_not_saved
                EditNotice.Smaller -> R.string.edit_smaller
            },
        )
        LaunchedEffect(notice) {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            model.onNoticeShown()
        }
    }

    val state = model.state ?: return
    val ready = state as? EditState.Ready
    var asksToDiscard by remember { mutableStateOf(false) }
    val leave: () -> Unit = {
        if (ready != null && ready.isChanged && !ready.isSaving) {
            asksToDiscard = true
        } else {
            model.close()
        }
    }
    BackHandler(onBack = leave)
    Column(
        Modifier
            .fillMaxSize()
            .background(ZetilaceTheme.colors.background)
            // Touches are not meant for what is behind.
            .pointerInput(Unit) { detectTapGestures {} }
            .windowInsetsPadding(stableInsets),
    ) {
        ScreenTitle(stringResource(R.string.edit_title), start = 16.dp) {
            if (ready != null) {
                DialogButton(
                    text = if (ready.isSaving) R.string.edit_saving else R.string.edit_save,
                    isEnabled = ready.isChanged && !ready.isSaving,
                    onClick = { model.save(keep) },
                )
            }
            BarButton(ZetilaceIcons.Close, R.string.edit_close, leave)
        }
        if (ready == null) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                val isFailed = state == EditState.Failed
                Text(
                    text = stringResource(if (isFailed) R.string.edit_unreadable else R.string.edit_loading),
                    style = ZetilaceTheme.typography.body,
                    color = ZetilaceTheme.colors.textSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            CropPane(ready, model::crop, Modifier.weight(1f).fillMaxWidth())
            Shapes(ready.shape, model::shape)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                BarButton(ZetilaceIcons.TurnLeft, R.string.edit_turn_left) { model.change(PhotoEdit::turnedLeft) }
                BarButton(ZetilaceIcons.TurnRight, R.string.edit_turn_right) { model.change(PhotoEdit::turnedRight) }
                BarButton(ZetilaceIcons.FlipAcross, R.string.edit_flip_across) {
                    model.change(PhotoEdit::flippedAcross)
                }
                BarButton(ZetilaceIcons.FlipDown, R.string.edit_flip_down) { model.change(PhotoEdit::flippedDown) }
                BarButton(ZetilaceIcons.Restore, R.string.edit_reset, model::reset)
            }
        }
    }
    if (asksToDiscard) {
        AlertDialog(
            onDismissRequest = { asksToDiscard = false },
            confirmButton = {
                DialogButton(R.string.edit_discard, color = ZetilaceTheme.colors.danger) {
                    asksToDiscard = false
                    model.close()
                }
            },
            dismissButton = { DialogButton(R.string.edit_keep) { asksToDiscard = false } },
            title = { Text(stringResource(R.string.edit_discard_title)) },
            text = { Text(stringResource(R.string.edit_discard_text)) },
        )
    }
}

@Composable
private fun CropPane(state: EditState.Ready, onCrop: (CropArea) -> Unit, modifier: Modifier) {
    val current by rememberUpdatedState(state)
    val currentOnCrop by rememberUpdatedState(onCrop)
    val image = remember(state.photo) { state.photo.preview.asImageBitmap() }
    val stored = state.edit.storedArea(state.photo.width, state.photo.height)
    val isSideways = state.edit.turn.isSideways
    val width = if (isSideways) stored.height else stored.width
    val height = if (isSideways) stored.width else stored.height
    val description = stringResource(R.string.edit_area, width, height)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .systemGestureExclusion()
                .semantics { contentDescription = description }
                .pointerInput(Unit) {
                    var handle: CropHandle? = null
                    var start = CropArea.All
                    var moved = Offset.Zero
                    fun frame() = frameOf(current.width, current.height, size.toSize(), Margin.toPx())
                    detectDragGestures(
                        onDragStart = { position ->
                            start = current.edit.crop
                            moved = Offset.Zero
                            handle = handleAt(position, start.on(frame()), Reach.toPx())
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            moved += amount
                            val frame = frame()
                            handle?.let {
                                val area = start.dragged(
                                    handle = it,
                                    moveX = moved.x / frame.width,
                                    moveY = moved.y / frame.height,
                                    ratio = current.ratio,
                                    minWidth = min(1f, SmallestSide.toPx() / frame.width),
                                    minHeight = min(1f, SmallestSide.toPx() / frame.height),
                                )
                                currentOnCrop(area)
                            }
                        },
                    )
                },
        ) {
            val frame = frameOf(state.width, state.height, size, Margin.toPx())
            drawPhoto(image, frame, state.edit.turn)
            drawCrop(frame, state.edit.crop.on(frame))
        }
        Text(
            text = stringResource(R.string.edit_size, width, height),
            style = ZetilaceTheme.typography.caption,
            color = ZetilaceTheme.colors.textSecondary,
        )
    }
}

private fun DrawScope.drawPhoto(image: ImageBitmap, frame: Rect, turn: Turn) {
    val width = (if (turn.isSideways) frame.height else frame.width).roundToInt()
    val height = (if (turn.isSideways) frame.width else frame.height).roundToInt()
    withTransform({
        translate(frame.center.x, frame.center.y)
        rotate(turn.quarterTurns * 90f, Offset.Zero)
        if (turn.isMirrored) scale(-1f, 1f, Offset.Zero)
    }) {
        drawImage(
            image = image,
            dstOffset = IntOffset(-width / 2, -height / 2),
            dstSize = IntSize(width, height),
            filterQuality = FilterQuality.Medium,
        )
    }
}

private fun DrawScope.drawCrop(frame: Rect, box: Rect) {
    val dim = Color.Black.copy(alpha = DIMMED)
    drawRect(dim, frame.topLeft, Size(frame.width, box.top - frame.top))
    drawRect(dim, Offset(frame.left, box.bottom), Size(frame.width, frame.bottom - box.bottom))
    drawRect(dim, Offset(frame.left, box.top), Size(box.left - frame.left, box.height))
    drawRect(dim, Offset(box.right, box.top), Size(frame.right - box.right, box.height))

    val line = Color.White.copy(alpha = 0.5f)
    for (third in 1..2) {
        val x = box.left + box.width * third / 3
        val y = box.top + box.height * third / 3
        drawLine(line, Offset(x, box.top), Offset(x, box.bottom), 1.dp.toPx())
        drawLine(line, Offset(box.left, y), Offset(box.right, y), 1.dp.toPx())
    }
    // Dark below white, so that it can be seen on any photo.
    drawRect(Color.Black, box.topLeft, box.size, style = Stroke(3.dp.toPx()))
    drawRect(Color.White, box.topLeft, box.size, style = Stroke(1.5.dp.toPx()))
    val length = min(20.dp.toPx(), min(box.width, box.height) / 3)
    for (corner in listOf(box.topLeft, box.topRight, box.bottomLeft, box.bottomRight)) {
        val inwards = Offset(
            if (corner.x == box.left) length else -length,
            if (corner.y == box.top) length else -length,
        )
        for ((color, thickness) in listOf(Color.Black to 6.dp, Color.White to 4.dp)) {
            drawLine(color, corner, corner + Offset(inwards.x, 0f), thickness.toPx(), StrokeCap.Round)
            drawLine(color, corner, corner + Offset(0f, inwards.y), thickness.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
private fun Shapes(selected: CropShape, onSelect: (CropShape) -> Unit) {
    val colors = ZetilaceTheme.colors
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CropShape.entries.forEach { shape ->
                val isSelected = shape == selected
                Box(
                    modifier = Modifier
                        .clip(ChipShape)
                        .background(if (isSelected) colors.surfaceSubtle else Color.Transparent)
                        .selectable(isSelected, role = Role.RadioButton) { onSelect(shape) }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(shape.label),
                        style = ZetilaceTheme.typography.body,
                        color = if (isSelected) colors.accent else colors.textPrimary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
