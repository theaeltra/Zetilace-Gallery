package com.zetilace.gallery.ui.files

import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.R
import com.zetilace.gallery.core.ConflictChoice
import com.zetilace.gallery.core.FailureReason
import com.zetilace.gallery.data.Storage
import com.zetilace.gallery.ui.albums.FolderEdit
import com.zetilace.gallery.ui.components.countText
import com.zetilace.gallery.ui.theme.ZetilaceTheme

@Composable
internal fun ConflictDialog(
    step: FilesStep.Conflicts,
    onResolve: (ConflictChoice, forAll: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var choice by rememberSaveable { mutableStateOf(ConflictChoice.KeepBoth) }
    var forAll by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { DialogButton(R.string.conflict_continue) { onResolve(choice, forAll) } },
        dismissButton = { DialogButton(R.string.cancel, onClick = onDismiss) },
        title = { Text(stringResource(R.string.conflict_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.conflict_text, step.name, step.target.name),
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                Column(Modifier.selectableGroup()) {
                    Choice(R.string.conflict_keep_both, choice == ConflictChoice.KeepBoth) {
                        choice = ConflictChoice.KeepBoth
                    }
                    Choice(R.string.conflict_skip, choice == ConflictChoice.Skip) { choice = ConflictChoice.Skip }
                    Choice(R.string.conflict_replace, choice == ConflictChoice.Replace) {
                        choice = ConflictChoice.Replace
                    }
                }
                if (step.left > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(forAll, role = Role.Checkbox) { forAll = it }
                            .heightIn(min = 48.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = forAll, onCheckedChange = null)
                        Text(countText(R.plurals.conflict_for_all, step.left))
                    }
                }
            }
        },
    )
}

@Composable
private fun Choice(@StringRes text: Int, isSelected: Boolean, onClick: () -> Unit) = Choice(
    text = stringResource(text),
    isSelected = isSelected,
    onClick = onClick,
)

@Composable
private fun Choice(text: String, isSelected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = isSelected, onClick = null)
        Text(text)
    }
}

@Composable
internal fun ProblemDialog(problem: FilesStep.Problem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val text = when (problem) {
        is FilesStep.AlreadyThere -> stringResource(R.string.files_already_there, problem.folder)
        is FilesStep.NoSpace -> stringResource(
            R.string.files_no_space,
            problem.storage,
            Formatter.formatShortFileSize(context, problem.missingBytes),
        )
        is FilesStep.Impossible -> stringResource(reasonText(problem.reason))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { DialogButton(R.string.ok, onClick = onDismiss) },
        title = { Text(stringResource(R.string.files_nothing_changed)) },
        text = { Text(text) },
    )
}

/** Asks for the name of a folder, and for a new one also for its storage if there are several. */
@Composable
internal fun FolderDialog(
    edit: FolderEdit,
    onCreate: (Storage, String) -> Unit,
    onRename: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val old = (edit as? FolderEdit.Rename)?.folder?.name.orEmpty()
    var name by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(old, TextRange(0, old.length)))
    }
    val storages = (edit as? FolderEdit.Create)?.storages.orEmpty()
    var storage by remember { mutableStateOf(storages.firstOrNull()) }
    val wanted = name.text.trim()
    val canConfirm = wanted.isNotEmpty() && wanted != old && !edit.isWorking
    val confirm = {
        val chosen = storage
        when {
            !canConfirm -> Unit
            edit is FolderEdit.Rename -> onRename(wanted)
            chosen != null -> onCreate(chosen, wanted)
        }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }

    AlertDialog(
        onDismissRequest = { if (!edit.isWorking) onDismiss() },
        confirmButton = {
            val action = if (edit is FolderEdit.Rename) R.string.folder_rename else R.string.folder_create
            DialogButton(action, isEnabled = canConfirm, onClick = confirm)
        },
        dismissButton = { DialogButton(R.string.cancel, isEnabled = !edit.isWorking, onClick = onDismiss) },
        title = {
            Text(stringResource(if (edit is FolderEdit.Rename) R.string.folder_rename_title else R.string.folder_new))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val error = edit.error
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    enabled = !edit.isWorking,
                    label = { Text(stringResource(R.string.folder_name)) },
                    supportingText = if (error == null) null else ({ Text(stringResource(reasonText(error))) }),
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { confirm() }),
                    singleLine = true,
                )
                if (storages.size > 1) {
                    Column(Modifier.padding(top = 8.dp).selectableGroup()) {
                        storages.forEach { Choice(it.label, it == storage) { storage = it } }
                    }
                }
            }
        },
    )
}

@Composable
private fun DialogButton(@StringRes text: Int, isEnabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp), enabled = isEnabled) {
        Text(stringResource(text), style = ZetilaceTheme.typography.body)
    }
}

@StringRes
internal fun reasonText(reason: FailureReason): Int = when (reason) {
    FailureReason.Other -> R.string.reason_other
    FailureReason.Cancelled -> R.string.reason_cancelled
    FailureReason.SourceMissing -> R.string.reason_source_missing
    FailureReason.SourceChanged -> R.string.reason_source_changed
    FailureReason.Unreadable -> R.string.reason_unreadable
    FailureReason.TargetMissing -> R.string.reason_target_missing
    FailureReason.NotWritable -> R.string.reason_not_writable
    FailureReason.NoSpace -> R.string.reason_no_space
    FailureReason.TooLarge -> R.string.reason_too_large
    FailureReason.BadName -> R.string.reason_bad_name
    FailureReason.NameTaken -> R.string.reason_name_taken
    FailureReason.SameFile -> R.string.reason_same_file
    FailureReason.StorageGone -> R.string.reason_storage_gone
    FailureReason.Damaged -> R.string.reason_damaged
    FailureReason.Busy -> R.string.reason_busy
}
