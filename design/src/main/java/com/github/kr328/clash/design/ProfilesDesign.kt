package com.github.kr328.clash.design

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.view.animation.Animation
import android.view.animation.AnimationUtils
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.github.kr328.clash.design.adapter.ProfileAdapter
import com.github.kr328.clash.design.databinding.DesignProfilesBinding
import com.github.kr328.clash.design.databinding.DialogProfilesMenuBinding
import com.github.kr328.clash.design.databinding.DialogProfileQrCodeBinding
import com.github.kr328.clash.design.dialog.AppBottomSheetDialog
import com.github.kr328.clash.design.ui.ToastDuration
import com.github.kr328.clash.design.util.*
import com.github.kr328.clash.service.model.Profile
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

class ProfilesDesign(context: Context) : Design<ProfilesDesign.Request>(context) {
    sealed class Request {
        object UpdateAll : Request()
        object Create : Request()
        data class Active(val profile: Profile) : Request()
        data class Update(val profile: Profile) : Request()
        data class Edit(val profile: Profile) : Request()
        data class Duplicate(val profile: Profile) : Request()
        // FEATURE-5 BEGIN: per-profile node filter picker.
        data class FilterNodes(val profile: Profile) : Request()
        // FEATURE-5 END
        data class ShareQrCode(val profile: Profile) : Request()
        data class Delete(val profile: Profile) : Request()
        // FEATURE-PROFORDER: new card order after a drag, as UUIDs in
        // display order; the activity persists it to UiStore.
        data class Reorder(val uuids: List<java.util.UUID>) : Request()
    }

    private val binding = DesignProfilesBinding
        .inflate(context.layoutInflater, context.root, false)
    private val adapter = ProfileAdapter(context, this::requestActive, this::showMenu)

    private var allUpdating: Boolean
        get() = adapter.states.allUpdating;
        set(value) {
            adapter.states.allUpdating = value
        }
    private val rotateAnimation : Animation = AnimationUtils.loadAnimation(context, R.anim.rotate_infinite)

    override val root: View
        get() = binding.root

    suspend fun patchProfiles(profiles: List<Profile>) {
        adapter.apply {
            patchDataSet(this::profiles, profiles, id = { it.uuid })
        }

        val updatable = withContext(Dispatchers.Default) {
            profiles.any { it.imported && it.type != Profile.Type.File }
        }

        withContext(Dispatchers.Main) {
            binding.updateView.visibility = if (updatable) View.VISIBLE else View.GONE
        }
    }

    suspend fun requestSave(profile: Profile) {
        showToast(R.string.active_unsaved_tips, ToastDuration.Long) {
            setAction(R.string.edit) {
                requests.trySend(Request.Edit(profile))
            }
        }
    }

    // FEATURE-HOME-REDESIGN-3.0: (a) updateElapsed() restored, per the
    // original logic (HEAD): the 1-minute ticker in ProfilesActivity
    // calls it, it refreshes the adapter's ObservableCurrentTime, and
    // the row's second line re-reads "订阅 · x 分钟前". Plain fun, not
    // suspend, exactly as before.
    fun updateElapsed() {
        adapter.updateElapsed()
    }

    init {
        binding.self = this

        binding.activityBarLayout.applyFrom(context)

        binding.mainList.recyclerList.also {
            it.bindAppBarElevation(binding.activityBarLayout)
            it.applyLinearAdapter(context, adapter)
        }

        // FEATURE-HOME-REDESIGN-3.0 BEGIN: (d) the drag-hint footer
        // overlays the list bottom, so lift the list's bottom padding
        // by exactly the footer height and the last row stays fully
        // visible. Same trick as DomainNodeDesign's footnote
        // compensation. Runs once, in post{} after layout, on the main
        // thread; no background thread touches any View.
        // The footer's bottom margin is set here in code, not in XML:
        // data binding has no setter for layout_marginBottom (margins
        // live on LayoutParams, not on the View), so binding it in XML
        // failed kapt ("Cannot find a setter ... 'int'"). Reassigning
        // layoutParams triggers a re-layout; the margin does not change
        // the measured height, so the padding compensation below stays
        // correct.
        binding.profilesDragHintView.post {
            val list = binding.mainList.recyclerList
            binding.profilesDragHintView.layoutParams =
                (binding.profilesDragHintView.layoutParams as ViewGroup.MarginLayoutParams).apply {
                    bottomMargin = surface.insets.bottom
                }
            val hintHeight = binding.profilesDragHintView.height
            if (hintHeight > 0) {
                list.setPadding(
                    list.paddingLeft,
                    list.paddingTop,
                    list.paddingRight,
                    list.paddingBottom + hintHeight
                )
            }
        }
        // FEATURE-HOME-REDESIGN-3.0 END

        // FEATURE-PROFORDER: long-press a card to drag it up or down.
        // The adapter list is moved directly (notifyItemMoved) so the drag
        // animates; the new order is only persisted on drop (clearView),
        // never mid-drag, so a cancelled drag saves nothing new.
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder,
            ): Boolean {
                val from = viewHolder.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION)
                    return false
                val moved = adapter.profiles.toMutableList()
                val item = moved.removeAt(from)
                moved.add(to, item)
                adapter.profiles = moved
                adapter.notifyItemMoved(from, to)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                requests.trySend(Request.Reorder(adapter.profiles.map { it.uuid }))
            }
        }).attachToRecyclerView(binding.mainList.recyclerList)
    }

    private fun showMenu(profile: Profile) {
        val dialog = AppBottomSheetDialog(context)

        val binding = DialogProfilesMenuBinding
            .inflate(context.layoutInflater, dialog.window?.decorView as ViewGroup?, false)

        binding.master = this
        binding.self = dialog
        binding.profile = profile

        dialog.setContentView(binding.root)
        dialog.show()
    }

    fun requestUpdateAll() {
        allUpdating = true;
        changeUpdateAllButtonStatus()
        requests.trySend(Request.UpdateAll)
    }

    fun finishUpdateAll() {
        allUpdating = false;
        changeUpdateAllButtonStatus()
    }

    fun requestCreate() {
        requests.trySend(Request.Create)
    }

    private fun requestActive(profile: Profile) {
        requests.trySend(Request.Active(profile))
    }

    fun requestUpdate(dialog: Dialog, profile: Profile) {
        requests.trySend(Request.Update(profile))

        dialog.dismiss()
    }

    fun requestEdit(dialog: Dialog, profile: Profile) {
        requests.trySend(Request.Edit(profile))

        dialog.dismiss()
    }

    fun requestDuplicate(dialog: Dialog, profile: Profile) {
        requests.trySend(Request.Duplicate(profile))

        dialog.dismiss()
    }

    // FEATURE-5 BEGIN: mirrors requestEdit/requestDuplicate: send the
    // request and dismiss the menu dialog.
    fun requestFilterNodes(dialog: Dialog, profile: Profile) {
        requests.trySend(Request.FilterNodes(profile))

        dialog.dismiss()
    }
    // FEATURE-5 END

    fun requestDelete(dialog: Dialog, profile: Profile) {
        requests.trySend(Request.Delete(profile))

        dialog.dismiss()
    }

    fun requestShareQrCode(dialog: Dialog, profile: Profile) {
        requests.trySend(Request.ShareQrCode(profile))

        dialog.dismiss()
    }

    suspend fun showProfileQrCode(profile: Profile) {
        if (profile.type != Profile.Type.Url || profile.source.isBlank()) return

        val bitmap = try {
            withContext(Dispatchers.Default) {
                val matrix = QRCodeWriter().encode(
                    profile.source, BarcodeFormat.QR_CODE, 768, 768,
                    mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")
                )
                val pixels = IntArray(matrix.width * matrix.height) { index ->
                    if (matrix[index % matrix.width, index / matrix.width]) Color.BLACK else Color.WHITE
                }
                Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
            }
        } catch (_: WriterException) {
            showToast(R.string.qr_code_generation_failed, ToastDuration.Long)
            return
        }

        withContext(Dispatchers.Main) {
            val binding = DialogProfileQrCodeBinding.inflate(context.layoutInflater)
            binding.qrCode.setImageBitmap(bitmap)

            suspendCancellableCoroutine<Unit> { continuation ->
                val dialog = MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.share_qr_code)
                    .setView(binding.root)
                    .setPositiveButton(R.string.close) { _, _ -> }
                    .setOnDismissListener {
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                    .show()

                continuation.invokeOnCancellation { dialog.dismiss() }
            }
        }
    }

    private fun changeUpdateAllButtonStatus() {
        if (allUpdating) {
            binding.updateView.startAnimation(rotateAnimation)
        } else {
            binding.updateView.clearAnimation()
        }
    }
}
