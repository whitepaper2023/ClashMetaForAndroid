package com.github.kr328.clash.design.adapter

import android.content.Context
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.github.kr328.clash.design.databinding.AdapterProfileBinding
import com.github.kr328.clash.design.model.ProfilePageState
import com.github.kr328.clash.design.ui.ObservableCurrentTime
import com.github.kr328.clash.design.util.layoutInflater
import com.github.kr328.clash.service.model.Profile

class ProfileAdapter(
    private val context: Context,
    private val onClicked: (Profile) -> Unit,
    private val onMenuClicked: (Profile) -> Unit,
) : RecyclerView.Adapter<ProfileAdapter.Holder>() {
    class Holder(val binding: AdapterProfileBinding) : RecyclerView.ViewHolder(binding.root)

    // FEATURE-HOME-REDESIGN-3.0: (a) elapsed readout restored, per the
    // original logic (HEAD): the adapter owns one ObservableCurrentTime,
    // updateElapsed() refreshes it, and each row binding reads it. The
    // readout is drawn on the row's second line (see
    // adapter_profile.xml), not as a separate right-aligned view.
    private val currentTime = ObservableCurrentTime()

    var profiles: List<Profile> = emptyList()
    val states = ProfilePageState()

    fun updateElapsed() {
        currentTime.update()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        return Holder(
            AdapterProfileBinding
                .inflate(context.layoutInflater, parent, false)
                .also { it.currentTime = currentTime }
        )
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val current = profiles[position]
        val binding = holder.binding

        if (current === binding.profile)
            return

        binding.profile = current
        // FEATURE-HOME-REDESIGN-3.0 BEGIN: fade only the chip's background
        // drawable to ~10% alpha so the "currently in use" chip reads as
        // the design draft's light-green tint. mutate() keeps this row's
        // drawable independent; the chip text itself is untouched and stays
        // full-strength ?attr/colorPrimary. Done on the main thread in
        // onBindViewHolder, like all other binding work here.
        binding.activeChipView.background?.mutate()?.alpha = 26
        // FEATURE-HOME-REDESIGN-3.0 END
        binding.setClicked {
            onClicked(current)
        }
        binding.setMenu {
            onMenuClicked(current)
        }
    }

    override fun getItemCount(): Int {
        return profiles.size
    }
}
