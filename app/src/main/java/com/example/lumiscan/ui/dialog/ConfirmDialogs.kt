package com.example.lumiscan.ui.dialog

import android.content.Context
import androidx.appcompat.app.AlertDialog
import com.example.lumiscan.R

object ConfirmDialogs {

    fun showConfirm(
        context: Context,
        title: String = context.getString(R.string.common_tip),
        message: String,
        positiveText: String = context.getString(R.string.common_confirm),
        negativeText: String = context.getString(R.string.common_cancel),
        onConfirm: () -> Unit
    ) {
        AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(positiveText) { _, _ -> onConfirm() }
            .setNegativeButton(negativeText, null)
            .show()
    }

    fun showDelete(
        context: Context,
        message: String,
        onConfirm: () -> Unit
    ) {
        showConfirm(
            context = context,
            title = context.getString(R.string.confirm_dialog_delete_title),
            message = message,
            positiveText = context.getString(R.string.confirm_dialog_delete_action),
            negativeText = context.getString(R.string.common_cancel),
            onConfirm = onConfirm
        )
    }

    fun showLoginRequired(
        context: Context,
        onConfirm: () -> Unit
    ) {
        showConfirm(
            context = context,
            title = context.getString(R.string.common_tip),
            message = context.getString(R.string.confirm_dialog_login_required_message),
            positiveText = context.getString(R.string.confirm_dialog_go_login),
            negativeText = context.getString(R.string.common_cancel),
            onConfirm = onConfirm
        )
    }

    fun showDiscardChanges(
        context: Context,
        onConfirm: () -> Unit
    ) {
        showConfirm(
            context = context,
            title = context.getString(R.string.confirm_dialog_discard_title),
            message = context.getString(R.string.confirm_dialog_discard_message),
            positiveText = context.getString(R.string.confirm_dialog_delete_action),
            negativeText = context.getString(R.string.confirm_dialog_continue_editing),
            onConfirm = onConfirm
        )
    }

    fun showExitWithoutSaving(
        context: Context,
        message: String,
        onConfirm: () -> Unit
    ) {
        showConfirm(
            context = context,
            title = context.getString(R.string.confirm_dialog_save_failed_title),
            message = message,
            positiveText = context.getString(R.string.confirm_dialog_exit_without_saving),
            negativeText = context.getString(R.string.common_cancel),
            onConfirm = onConfirm
        )
    }

    fun showSaveChanges(
        context: Context,
        onSave: () -> Unit,
        onDiscard: () -> Unit
    ) {
        AlertDialog.Builder(context)
            .setTitle(R.string.confirm_dialog_unsaved_changes_title)
            .setMessage(R.string.confirm_dialog_unsaved_changes_message)
            .setPositiveButton(R.string.common_save) { _, _ -> onSave() }
            .setNegativeButton(R.string.confirm_dialog_delete_action) { _, _ -> onDiscard() }
            .setNeutralButton(R.string.common_cancel, null)
            .show()
    }
}
