package com.github.kr328.clash.design.component

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.github.kr328.clash.common.compat.getDrawableCompat
import com.github.kr328.clash.design.store.UiStore

class ProxyView(
    context: Context,
    config: ProxyViewConfig,
) : View(context) {

    init {
        background = context.getDrawableCompat(config.clickableBackground)
    }

    var state: ProxyViewState? = null
    constructor(context: Context) : this(context, ProxyViewConfig(context, 2))
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val state = state ?: return super.onMeasure(widthMeasureSpec, heightMeasureSpec)

        val width = when (MeasureSpec.getMode(widthMeasureSpec)) {
            MeasureSpec.UNSPECIFIED ->
                resources.displayMetrics.widthPixels
            MeasureSpec.AT_MOST, MeasureSpec.EXACTLY ->
                MeasureSpec.getSize(widthMeasureSpec)
            else ->
                throw IllegalArgumentException("invalid measure spec")
        }

        state.paint.apply {
            reset()

            // FEATURE-HOME-REDESIGN-3.0 BEGIN: measure with the largest
            // row size (title 17sp); the old single proxy_text_size is
            // no longer used for row height.
            textSize = state.config.titleTextSize
            // FEATURE-HOME-REDESIGN-3.0 END

            getTextBounds("Stub!", 0, 1, state.rect)
        }

        val textHeight = state.rect.height()
        // FEATURE-HOME-REDESIGN-3.0 BEGIN: single-line rows are a fixed
        // 64dp tall; two-line cards keep the derived height.
        val exceptHeight = if (state.config.proxyLine == 1) {
            state.config.singleLineHeight.toInt()
        } else {
            (state.config.layoutPadding * 2 +
                    state.config.contentPadding * 2 +
                    textHeight * 2 +
                    state.config.textMargin).toInt()
        }
        // FEATURE-HOME-REDESIGN-3.0 END

        val height = when (MeasureSpec.getMode(heightMeasureSpec)) {
            MeasureSpec.UNSPECIFIED ->
                exceptHeight
            MeasureSpec.AT_MOST, MeasureSpec.EXACTLY ->
                exceptHeight.coerceAtMost(MeasureSpec.getSize(heightMeasureSpec))
            else ->
                throw IllegalArgumentException("invalid measure spec")
        }

        setMeasuredDimension(width, height)
    }

    override fun draw(canvas: Canvas) {
        val state = state ?: return super.draw(canvas)

        if (state.update(false))
            postInvalidate()

        val width = width.toFloat()
        val height = height.toFloat()

        val paint = state.paint

        paint.reset()

        paint.color = state.background
        paint.style = Paint.Style.FILL

        // draw background
        canvas.apply {
            if (state.config.proxyLine==1) {
                drawRect(0f, 0f, width, height, paint)

                // FEATURE-HOME-REDESIGN-3.0 BEGIN: selected single-line
                // row: 1.5dp green stroke rect, drawn after the fill and
                // inset by half the stroke width so the stroke stays
                // inside the row bounds.
                if (state.isSelected) {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = state.config.selectedBorderWidth
                    paint.color = state.config.borderColor
                    paint.isAntiAlias = true

                    val half = state.config.selectedBorderWidth / 2f

                    drawRect(half, half, width - half, height - half, paint)
                }
                // FEATURE-HOME-REDESIGN-3.0 END
            } else {
                val path = state.path

                path.reset()

                path.addRoundRect(
                    state.config.layoutPadding,
                    state.config.layoutPadding,
                    width - state.config.layoutPadding,
                    height - state.config.layoutPadding,
                    state.config.cardRadius,
                    state.config.cardRadius,
                    Path.Direction.CW,
                )

                paint.setShadowLayer(
                    state.config.cardRadius,
                    state.config.cardOffset,
                    state.config.cardOffset,
                    state.config.shadow
                )

                drawPath(path, paint)

                // FEATURE-HOME-REDESIGN-3.0 BEGIN: selected two-line card:
                // stroke the same rounded path with 1.5dp green. Drawn
                // before clipPath (the clip would cut the outer half of
                // the stroke) and with the shadow cleared, so the border
                // itself gets no shadow blur.
                if (state.isSelected) {
                    paint.clearShadowLayer()
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = state.config.selectedBorderWidth
                    paint.color = state.config.borderColor
                    paint.isAntiAlias = true

                    drawPath(path, paint)
                }
                // FEATURE-HOME-REDESIGN-3.0 END

                clipPath(path)
            }
        }

        super.draw(canvas)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val state = state ?: return

        val paint = state.paint

        val width = width.toFloat()
        val height = height.toFloat()

        val leftX = state.config.layoutPadding + state.config.contentPadding
        val rightLimit = width - state.config.layoutPadding - state.config.contentPadding

        paint.reset()
        paint.isAntiAlias = true

        // FEATURE-HOME-REDESIGN-3.0 BEGIN: each text segment is measured
        // and drawn at its own size and color (title 17sp, subtitle 14sp,
        // delay 15sp, chip 12sp). The datacenter chip is only drawn on
        // non-group proxy rows, right after the subtitle, and its width
        // is reserved in mainTextWidth so it never eats the delay column.
        // measure delay text bounds (15sp, delayColor from state)
        paint.textSize = state.config.delayTextSize
        paint.color = state.delayColor

        val delayCount = paint.breakText(
            state.delayText,
            false,
            (rightLimit - leftX).coerceAtLeast(0f),
            null
        )

        state.paint.getTextBounds(state.delayText, 0, delayCount, state.rect)

        val delayWidth = state.rect.width().toFloat()
        val delayOffset = (paint.descent() + paint.ascent()) / 2

        // FEATURE-PROXY-VIEWMODE BEGIN: the title lives on its own
        // line and the chip lives on the subtitle line, so the title
        // must never have the chip reserve subtracted: on a 3-column
        // card (~120dp wide) mainTextWidth with the chip reserve is
        // ~13dp and breakText returned 0, so node names drew nothing.
        // titleWidth is the title line width (delay and text margins
        // only). Below compactThreshold only 3-column cards take the
        // compact path (title 14sp, subtitle 12sp, chip drawn only if
        // it fits after the subtitle text); 1- and 2-column cards
        // keep the exact previous path.
        val titleWidth = (rightLimit -
                leftX -
                delayWidth -
                state.config.textMargin * 2)
            .coerceAtLeast(0f)

        val compact = titleWidth < state.config.compactThreshold

        // measure the datacenter chip ("机房", fixed text: every live
        // node is a datacenter node; Proxy carries no host to classify
        // per node, so the residential style is kept for later use)
        val showChip = !state.proxy.isGroup

        var chipWidth = 0f
        var chipHeight = 0f
        var chipOffset = 0f

        if (showChip) {
            paint.textSize = state.config.chipTextSize

            paint.getTextBounds("机房", 0, 2, state.rect)

            chipWidth = state.rect.width().toFloat() +
                    state.config.chipHorizontalPadding * 2
            chipHeight = state.rect.height().toFloat() +
                    state.config.chipVerticalPadding * 2
            chipOffset = (paint.descent() + paint.ascent()) / 2
        }

        val chipReserve = if (showChip) chipWidth + state.config.chipGap else 0f

        val mainTextWidth = (rightLimit -
                leftX -
                delayWidth -
                state.config.textMargin * 2 -
                chipReserve
                )
            .coerceAtLeast(0f)

        // measure title text bounds (17sp, or 14sp in compact mode)
        paint.textSize = if (compact) {
            state.config.compactTitleTextSize
        } else {
            state.config.titleTextSize
        }
        paint.color = state.controls

        val titleCount = paint.breakText(
            state.title,
            false,
            if (compact) titleWidth else mainTextWidth,
            null,
        )

        val titleOffset = (paint.descent() + paint.ascent()) / 2

        // measure subtitle text bounds (14sp, or 12sp in compact
        // mode); its drawn width decides where the chip starts
        paint.textSize = if (compact) {
            state.config.compactSubtitleTextSize
        } else {
            state.config.subtitleTextSize
        }

        val subtitleCount = paint.breakText(
            state.subtitle,
            false,
            if (compact) titleWidth else mainTextWidth,
            null,
        )

        paint.getTextBounds(state.subtitle, 0, subtitleCount, state.rect)

        val subtitleWidth = state.rect.width().toFloat()
        val subtitleOffset = (paint.descent() + paint.ascent()) / 2

        // draw delay
        canvas.apply {
            paint.textSize = state.config.delayTextSize
            paint.color = state.delayColor

            val x = rightLimit - delayWidth
            val y = height / 2f - delayOffset

            drawText(state.delayText, 0, delayCount, x, y, paint)
        }

        // draw title
        canvas.apply {
            paint.textSize = if (compact) {
                state.config.compactTitleTextSize
            } else {
                state.config.titleTextSize
            }
            paint.color = state.controls

            val x = leftX
            val y = state.config.layoutPadding +
                    (height - state.config.layoutPadding * 2) / 3f - titleOffset

            drawText(state.title, 0, titleCount, x, y, paint)
        }

        // draw subtitle
        val subtitleBaselineY = state.config.layoutPadding +
                (height - state.config.layoutPadding * 2) / 3f * 2 - subtitleOffset

        canvas.apply {
            paint.textSize = if (compact) {
                state.config.compactSubtitleTextSize
            } else {
                state.config.subtitleTextSize
            }
            paint.color = state.controls

            val x = leftX

            drawText(state.subtitle, 0, subtitleCount, x, subtitleBaselineY, paint)
        }

        // draw datacenter chip right after the subtitle text; in
        // compact mode only when it geometrically fits after the
        // actual subtitle text, otherwise no chip is drawn and the
        // subtitle keeps the full titleWidth
        val chipFits = leftX + subtitleWidth + state.config.chipGap + chipWidth <=
                rightLimit - delayWidth

        if (showChip && (!compact || chipFits)) {
            val subtitleCenterY = subtitleBaselineY + subtitleOffset
            val chipLeft = leftX + subtitleWidth + state.config.chipGap
            val chipTop = subtitleCenterY - chipHeight / 2f

            canvas.apply {
                paint.style = Paint.Style.FILL
                paint.color = state.config.chipBackground

                drawRoundRect(
                    chipLeft,
                    chipTop,
                    chipLeft + chipWidth,
                    chipTop + chipHeight,
                    state.config.chipRadius,
                    state.config.chipRadius,
                    paint
                )

                paint.textSize = state.config.chipTextSize
                paint.color = state.config.chipTextColor

                drawText(
                    "机房",
                    chipLeft + state.config.chipHorizontalPadding,
                    subtitleCenterY - chipOffset,
                    paint
                )
            }
        }
        // FEATURE-PROXY-VIEWMODE END
        // FEATURE-HOME-REDESIGN-3.0 END
    }
}