package com.github.kr328.clash.design

import android.content.Context
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doOnTextChanged
import com.github.kr328.clash.design.databinding.DesignAboutBinding
import com.github.kr328.clash.design.databinding.DesignSettingsBinding
import com.github.kr328.clash.design.store.UiStore
import com.github.kr328.clash.design.util.applyFrom
import com.github.kr328.clash.design.util.bindAppBarElevation
import com.github.kr328.clash.design.util.layoutInflater
import com.github.kr328.clash.design.util.root
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

class SettingsDesign(
    context: Context,
    private val uiStore: UiStore,
) : Design<SettingsDesign.Request>(context) {
    enum class Request {
        StartApp, StartNetwork, StartOverride, StartMetaFeature,
        // Moved here from the homepage: Help, Logs and About now live
        // in Settings.
        OpenHelp, OpenLogs, OpenAbout,
        // FEATURE-BACKUP: export/import of profiles + bash settings.
        Backup,
        // FEATURE-UPDATE: manual update check (never automatic).
        CheckUpdate,
    }

    enum class BackupChoice {
        Export, Import, Cancel,
    }

    private val binding = DesignSettingsBinding
        .inflate(context.layoutInflater, context.root, false)

    override val root: View
        get() = binding.root

    init {
        binding.self = this

        binding.activityBarLayout.applyFrom(context)

        binding.scrollRoot.bindAppBarElevation(binding.activityBarLayout)

        // FEATURE-BACKUP-IMPORT-BG: persistent import result note.
        refreshLastImportResult()
    }

    // FEATURE-BACKUP-IMPORT-BG: re-reads the stored result (e.g. from
    // onResume when returning to Settings after a background import
    // finished). The layout hides the note when the string is blank.
    fun refreshLastImportResult() {
        binding.lastImportResult = uiStore.lastBackupImportResult
        binding.executePendingBindings()
    }

    // FEATURE-BACKUP-IMPORT-BG: tapping the note clears it. The note
    // also refreshes on the next import run (the runner overwrites the
    // stored string at start), so clearing is only for tidiness.
    fun clearLastImportResult() {
        uiStore.lastBackupImportResult = ""
        binding.lastImportResult = ""
        binding.executePendingBindings()
    }

    // FEATURE-BACKUP-IMPORT-BG: result dialog shown when an import
    // finishes while this page is still open. A dialog, not a toast:
    // the old toast was the second half of the bug (easy to miss).
    suspend fun showBackupImportResult(message: String) {
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { ctx ->
                val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.backup_import)
                    .setMessage(message)
                    .setPositiveButton(R.string.ok) { _, _ -> ctx.resume(Unit) }
                    .create()
                ctx.invokeOnCancellation { dialog.dismiss() }
                dialog.show()
                dialog.setOnDismissListener { if (!ctx.isCompleted) ctx.resume(Unit) }
            }
        }
    }

    fun request(request: Request) {
        requests.trySend(request)
    }

    // FEATURE-BACKUP: export/import choice dialog. The message states
    // what a backup contains (subscription URLs and keys included) and
    // that it is password-encrypted, so the user knows to keep both the
    // file and the password private — and that a forgotten password
    // cannot be recovered.
    suspend fun showBackupChoice(): BackupChoice {
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { ctx ->
                val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.backup)
                    .setMessage(R.string.backup_dialog_message)
                    .setPositiveButton(R.string.backup_export) { _, _ -> ctx.resume(BackupChoice.Export) }
                    .setNegativeButton(R.string.backup_import) { _, _ -> ctx.resume(BackupChoice.Import) }
                    .setNeutralButton(R.string.cancel) { _, _ -> ctx.resume(BackupChoice.Cancel) }
                    .create()
                ctx.invokeOnCancellation { dialog.dismiss() }
                dialog.show()
                dialog.setOnDismissListener { if (!ctx.isCompleted) ctx.resume(BackupChoice.Cancel) }
            }
        }
    }

    // FEATURE-BACKUP: password for a new export, entered twice. The OK
    // button stays disabled until both fields are non-empty and equal,
    // so a mistyped password cannot silently lock the user out of
    // their own backup. Returns null on cancel.
    suspend fun showBackupExportPassword(): String? {
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { ctx ->
                val binding = com.github.kr328.clash.design.databinding.DialogBackupPasswordBinding
                    .inflate(context.layoutInflater, context.root, false)
                binding.passwordLayout.hint = context.getString(R.string.backup_password)
                binding.confirmLayout.hint = context.getString(R.string.backup_password_confirm)
                val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.backup_export_password_title)
                    .setMessage(R.string.backup_password_warning)
                    .setView(binding.root)
                    .setPositiveButton(R.string.ok) { _, _ ->
                        ctx.resume(binding.passwordField.text?.toString() ?: "")
                    }
                    .setNegativeButton(R.string.cancel) { _, _ -> ctx.resume(null) }
                    .create()
                ctx.invokeOnCancellation { dialog.dismiss() }
                dialog.show()
                val updateOk = {
                    val password = binding.passwordField.text?.toString() ?: ""
                    val confirm = binding.confirmField.text?.toString() ?: ""
                    val ok = password.isNotEmpty() && password == confirm
                    binding.confirmLayout.error =
                        if (confirm.isNotEmpty() && password != confirm)
                            context.getString(R.string.backup_password_mismatch) else null
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = ok
                }
                binding.passwordField.doOnTextChanged { _, _, _, _ -> updateOk() }
                binding.confirmField.doOnTextChanged { _, _, _, _ -> updateOk() }
                updateOk()
                dialog.setOnDismissListener { if (!ctx.isCompleted) ctx.resume(null) }
            }
        }
    }

    // FEATURE-BACKUP: password for an import, entered once and masked.
    // Returns null on cancel.
    suspend fun showBackupImportPassword(): String? {
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { ctx ->
                val binding = com.github.kr328.clash.design.databinding.DialogTextFieldBinding
                    .inflate(context.layoutInflater, context.root, false)
                binding.textLayout.hint = context.getString(R.string.backup_password)
                binding.textField.inputType =
                    android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                binding.textField.transformationMethod =
                    android.text.method.PasswordTransformationMethod.getInstance()
                val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.backup_import_password_title)
                    .setView(binding.root)
                    .setPositiveButton(R.string.ok) { _, _ ->
                        ctx.resume(binding.textField.text?.toString())
                    }
                    .setNegativeButton(R.string.cancel) { _, _ -> ctx.resume(null) }
                    .create()
                ctx.invokeOnCancellation { dialog.dismiss() }
                dialog.show()
                val updateOk = {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled =
                        !(binding.textField.text?.toString().isNullOrEmpty())
                }
                binding.textField.doOnTextChanged { _, _, _, _ -> updateOk() }
                updateOk()
                dialog.setOnDismissListener { if (!ctx.isCompleted) ctx.resume(null) }
            }
        }
    }

    // FEATURE-BACKUP-SELECTIVE: restore checklist shown after the
    // picked backup file has been parsed, so the user picks exactly
    // what to restore before anything is written. One row per label,
    // all checked by default (accepting everything reproduces the old
    // restore-everything behaviour). OK stays disabled until at least
    // one row is checked, so an empty selection cannot start an
    // import that restores nothing; the neutral button flips between
    // select-all and select-none without closing the dialog. Returns
    // the checked states in label order, or null on cancel/dismiss.
    //
    // 2.11.48 fix: the list used to be the dialog's built-in
    // multi-choice list combined with a setMessage() call — but an
    // AlertDialog shows either a message or a choice list, never
    // both: with a message set, AlertController never adds the list
    // to the layout, so on Boss's phone the dialog showed the
    // explanation and the buttons but no checkboxes at all (the
    // items existed — the access/service rows are always built).
    // The list therefore lives in a custom view under the message.
    suspend fun showBackupImportConfirm(labels: List<String>): BooleanArray? {
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { ctx ->
                val checked = BooleanArray(labels.size) { true }
                var dialog: AlertDialog? = null
                var listView: ListView? = null
                fun refreshButtons() {
                    val d = dialog ?: return
                    d.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled =
                        checked.any { it }
                    d.getButton(AlertDialog.BUTTON_NEUTRAL)?.text = context.getString(
                        if (checked.all { it }) R.string.backup_import_select_none
                        else R.string.backup_import_select_all
                    )
                }
                val density = context.resources.displayMetrics.density
                fun dp(v: Int) = (v * density + 0.5f).toInt()
                val content = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(context).apply {
                        text = context.getString(R.string.backup_import_select_message)
                        setPadding(dp(24), dp(8), dp(24), dp(12))
                        textSize = 16f
                    })
                    listView = ListView(context).apply {
                        adapter = ArrayAdapter(
                            context,
                            android.R.layout.select_dialog_multichoice,
                            labels.toTypedArray()
                        )
                        choiceMode = ListView.CHOICE_MODE_MULTIPLE
                        dividerHeight = 0
                        for (i in labels.indices) setItemChecked(i, true)
                        onItemClickListener =
                            AdapterView.OnItemClickListener { _, _, which, _ ->
                                checked[which] = isItemChecked(which)
                                refreshButtons()
                            }
                    }
                    // At most 7 rows visible; more scroll inside the
                    // dialog instead of pushing it off screen.
                    val rows = labels.size.coerceAtMost(7)
                    addView(
                        listView,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dp(56) * rows
                        )
                    )
                }
                dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.backup_import)
                    .setView(content)
                    .setPositiveButton(R.string.ok) { _, _ -> ctx.resume(checked) }
                    .setNegativeButton(R.string.cancel) { _, _ -> ctx.resume(null) }
                    .setNeutralButton(R.string.backup_import_select_none) { _, _ -> }
                    .create()
                ctx.invokeOnCancellation { dialog?.dismiss() }
                dialog?.show()
                // The builder's own neutral listener would dismiss the
                // dialog, so replace it after show(): flip every row
                // and refresh the check marks in place instead.
                dialog?.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                    val allChecked = checked.all { it }
                    checked.fill(!allChecked)
                    for (i in checked.indices) listView?.setItemChecked(i, checked[i])
                    refreshButtons()
                }
                refreshButtons()
                dialog?.setOnDismissListener { if (!ctx.isCompleted) ctx.resume(null) }
            }
        }
    }

    // FEATURE-UPDATE: new-version dialog. Returns true only when the
    // user taps download; anything else (cancel, dismiss) is false.
    // The caller passes the manifest's version name and notes, already
    // formatted, so this design knows nothing about UpdateInfo.
    suspend fun showUpdateAvailable(message: String): Boolean {
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { ctx ->
                val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.update_available)
                    .setMessage(message)
                    .setPositiveButton(R.string.update_download) { _, _ -> ctx.resume(true) }
                    .setNegativeButton(R.string.cancel) { _, _ -> ctx.resume(false) }
                    .create()
                ctx.invokeOnCancellation { dialog.dismiss() }
                dialog.show()
                dialog.setOnDismissListener { if (!ctx.isCompleted) ctx.resume(false) }
            }
        }
    }

    // FEATURE-UPDATE: download progress dialog. The handle lets the
    // caller update the bar from the download thread (posts to Main
    // internally via the view system); tapping Cancel only flags
    // cancellation — the caller still owns dismissing in finally, so a
    // finished download never leaves a stale dialog behind.
    class UpdateProgressHandle(
        private val dialog: AlertDialog,
        private val bar: android.widget.ProgressBar,
        val cancelled: java.util.concurrent.atomic.AtomicBoolean,
    ) {
        fun setProgress(downloaded: Long, total: Long) {
            val pct = if (total > 0) {
                ((downloaded * 100 / total).toInt()).coerceIn(0, 100)
            } else {
                0
            }
            bar.progress = pct
        }

        fun dismiss() {
            dialog.dismiss()
        }
    }

    suspend fun showUpdateProgress(): UpdateProgressHandle {
        return withContext(Dispatchers.Main) {
            val bar = android.widget.ProgressBar(
                context, null, android.R.attr.progressBarStyleHorizontal
            ).apply {
                max = 100
                progress = 0
                val padding = (16 * context.resources.displayMetrics.density).toInt()
                setPadding(padding, padding, padding, padding)
            }
            val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
            val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(R.string.update_downloading)
                .setView(bar)
                .setNegativeButton(R.string.update_cancel) { _, _ ->
                    cancelled.set(true)
                }
                .setCancelable(false)
                .create()
            dialog.show()
            UpdateProgressHandle(dialog, bar, cancelled)
        }
    }

    // FEATURE-UPDATE: first-time unknown-sources grant dialog. Returns
    // true when the user agrees to be taken to system settings.
    suspend fun showUpdateNeedPermission(): Boolean {
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { ctx ->
                val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.update_need_permission_title)
                    .setMessage(R.string.update_need_permission_message)
                    .setPositiveButton(R.string.ok) { _, _ -> ctx.resume(true) }
                    .setNegativeButton(R.string.cancel) { _, _ -> ctx.resume(false) }
                    .create()
                ctx.invokeOnCancellation { dialog.dismiss() }
                dialog.show()
                dialog.setOnDismissListener { if (!ctx.isCompleted) ctx.resume(false) }
            }
        }
    }

    // Same About dialog the homepage used to show (version + core).
    suspend fun showAbout(versionName: String) {
        withContext(Dispatchers.Main) {
            val binding = DesignAboutBinding.inflate(context.layoutInflater).apply {
                this.versionName = versionName
            }

            AlertDialog.Builder(context)
                .setView(binding.root)
                .show()
        }
    }
}