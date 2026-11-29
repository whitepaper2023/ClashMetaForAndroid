package com.github.kr328.clash.design.component

import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import androidx.core.content.ContextCompat
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.util.getPixels
import com.github.kr328.clash.design.util.resolveThemedColor
import com.github.kr328.clash.design.util.resolveThemedResourceId

class ProxyViewConfig(val context: Context, var proxyLine: Int) {
    private val colorSurface = context.resolveThemedColor(com.google.android.material.R.attr.colorSurface)

    val clickableBackground =
        context.resolveThemedResourceId(android.R.attr.selectableItemBackground)

    // FEATURE-HOME-REDESIGN-3.0 BEGIN: selected rows no longer get a green
    // fill; the background stays the same as unselected (the background
    // interpolation in ProxyViewState is therefore a no-op, kept as-is)
    // and selection is shown by a green border drawn in ProxyView.draw().
    // Text must stay readable on the surface, so the selected control color
    // is colorOnSurface now, not colorOnPrimary (white-on-green).
    val selectedControl = context.resolveThemedColor(com.google.android.material.R.attr.colorOnSurface)
    val selectedBackground: Int
        get() = unselectedBackground
    // FEATURE-HOME-REDESIGN-3.0 END

    val unselectedControl = context.resolveThemedColor(com.google.android.material.R.attr.colorOnSurface)
    val unselectedBackground: Int
        get() = if (proxyLine==1) Color.TRANSPARENT else colorSurface

    // FEATURE-HOME-REDESIGN-3.0 BEGIN: per-segment text sizes (sp, computed
    // here so dimens.xml stays untouched) and the Bash 3.0 row colors.
    // Design: node name 17sp, protocol/subtitle 14sp, delay 15sp,
    // datacenter chip text 12sp; single-line rows are a fixed 64dp tall.
    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, context.resources.displayMetrics)

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics)

    val titleTextSize = sp(17f)
    val subtitleTextSize = sp(14f)
    val delayTextSize = sp(15f)
    val chipTextSize = sp(12f)

    val singleLineHeight = dp(64f)
    val selectedBorderWidth = dp(1.5f)
    val chipHorizontalPadding = dp(6f)
    val chipVerticalPadding = dp(1f)
    val chipGap = dp(6f)
    val chipRadius = dp(4f)

    val borderColor = ContextCompat.getColor(context, R.color.color_bash_green)
    val delayAliveColor = ContextCompat.getColor(context, R.color.color_bash_green_dark_text)
    val delayMutedColor = ContextCompat.getColor(context, R.color.color_bash_muted)
    val chipBackground = ContextCompat.getColor(context, R.color.color_bash_chip_datacenter_bg)
    val chipTextColor = ContextCompat.getColor(context, R.color.color_bash_green_dark_text)
    // FEATURE-HOME-REDESIGN-3.0 END

    // FEATURE-PROXY-VIEWMODE BEGIN: compact rendering for narrow
    // (3-column) cards. Below compactThreshold the title/subtitle drop
    // to 14sp/12sp so node names fit; see ProxyView.onDraw for the
    // drawing path and why the chip reserve must not be subtracted
    // from the title line.
    val compactThreshold = dp(80f)
    val compactTitleTextSize = sp(14f)
    val compactSubtitleTextSize = sp(12f)
    // FEATURE-PROXY-VIEWMODE END

    val layoutPadding = context.getPixels(R.dimen.proxy_layout_padding).toFloat()
    val contentPadding
        get() = if (proxyLine==2) context.getPixels(R.dimen.proxy_content_padding).toFloat() else context.getPixels(R.dimen.proxy_content_padding_grid3).toFloat()
    val textMargin
        get() = if (proxyLine==2) context.getPixels(R.dimen.proxy_text_margin).toFloat() else context.getPixels(R.dimen.proxy_text_margin_grid3).toFloat()
    val textSize
        get() = if (proxyLine==2) context.getPixels(R.dimen.proxy_text_size).toFloat() else context.getPixels(R.dimen.proxy_text_size_grid3).toFloat()

    val shadow = Color.argb(
        0x15,
        Color.red(Color.DKGRAY),
        Color.green(Color.DKGRAY),
        Color.blue(Color.DKGRAY),
    )

    val cardRadius = context.getPixels(R.dimen.proxy_card_radius).toFloat()
    var cardOffset = context.getPixels(R.dimen.proxy_card_offset).toFloat()
}