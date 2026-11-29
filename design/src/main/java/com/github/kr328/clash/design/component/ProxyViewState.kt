package com.github.kr328.clash.design.component

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import com.github.kr328.clash.core.model.Proxy
import com.github.kr328.clash.design.model.ProxyState
import kotlin.math.absoluteValue
import kotlin.math.max

class ProxyViewState(
    val config: ProxyViewConfig,
    val proxy: Proxy,
    private val parent: ProxyState,
    private val link: ProxyState?
) {
    val paint = Paint()
    val rect = Rect()
    val path = Path()

    var title: String = ""
    var subtitle: String = ""
    var delayText: String = ""
    var background: Int = config.unselectedBackground
    var controls: Int = config.unselectedControl

    // FEATURE-HOME-REDESIGN-3.0 BEGIN: public selection flag (the private
    // `selected` below is not visible to ProxyView.draw(), which needs it
    // for the green selection border) and the delay text color, decided
    // here from the same tri-state result as delayText.
    var isSelected: Boolean = false
    var delayColor: Int = config.delayMutedColor
    // FEATURE-HOME-REDESIGN-3.0 END

    private var selected: Boolean = false
    private var parentNow: String = ""
    private var linkNow: String? = null

    private var lastFrameTime = System.currentTimeMillis()

    fun update(snap: Boolean): Boolean {
        val frameTime = System.currentTimeMillis()
        var invalidate = false

        if (proxy.isGroup) {
            title = proxy.name

            if (link == null) {
                subtitle = proxy.type
            } else {
                if (linkNow !== link.now) {
                    linkNow = link.now

                    subtitle = "%s(%s)".format(
                        proxy.type,
                        link.now.ifEmpty { "*" }
                    )
                }
            }
        } else {
            title = proxy.title
            subtitle = proxy.subtitle
        }

        // FEATURE-4 BEGIN: tri-state delay text, recomputed every frame
        // from the proxy's test state (not from Delay alone, which is
        // 0xffff for both untested and failed):
        // - never tested -> "未测"
        // - tested and failed -> "-1"
        // - tested and alive -> "Nms"
        // Group rows previously showed a blank delay for untested/failed;
        // they now show the same three states.
        delayText = when {
            !proxy.tested -> "未测"
            !proxy.alive -> "-1"
            proxy.delay in 0..Short.MAX_VALUE -> "${proxy.delay}ms"
            else -> "-1"
        }
        // FEATURE-4 END

        // FEATURE-HOME-REDESIGN-3.0 BEGIN: only a live, measured delay
        // ("Nms") is drawn dark green; "未测" and "-1" stay muted. The
        // color follows the text that was just computed, so the two can
        // never disagree (e.g. alive but out-of-range delay shows "-1"
        // in muted, not green).
        delayColor = if (delayText.endsWith("ms")) config.delayAliveColor else config.delayMutedColor
        // FEATURE-HOME-REDESIGN-3.0 END

        if (parentNow !== parent.now) {
            parentNow = parent.now
            selected = proxy.name == parent.now
        }

        // FEATURE-HOME-REDESIGN-3.0 BEGIN: mirror the private selection
        // flag for ProxyView.draw().
        isSelected = selected
        // FEATURE-HOME-REDESIGN-3.0 END

        controls = if (selected) config.selectedControl else config.unselectedControl

        if (snap) {
            background = if (selected) config.selectedBackground else config.unselectedBackground
        } else {
            val target = if (selected) config.selectedBackground else config.unselectedBackground

            if (background != target) {
                val sa = Color.alpha(background)
                val sr = Color.red(background)
                val sg = Color.green(background)
                val sb = Color.blue(background)

                val ta = Color.alpha(target)
                val tr = Color.red(target)
                val tg = Color.green(target)
                val tb = Color.blue(target)

                val da = ta - sa
                val dr = tr - sr
                val dg = tg - sg
                val db = tb - sb

                val max = max(
                    da.absoluteValue,
                    max(
                        dr.absoluteValue,
                        max(
                            dg.absoluteValue,
                            db.absoluteValue
                        )
                    )
                )

                val frameOffset = frameTime - lastFrameTime

                val colorOffset = (frameOffset / max.toFloat().coerceAtLeast(0.001f))
                    .coerceIn(0.0f, 1.0f)

                background = if (colorOffset > 0.999f) {
                    target
                } else {
                    Color.argb(
                        (sa + da * colorOffset).toInt(),
                        (sr + dr * colorOffset).toInt(),
                        (sg + dg * colorOffset).toInt(),
                        (sb + db * colorOffset).toInt()
                    )
                }

                invalidate = true
            }
        }

        lastFrameTime = frameTime

        return invalidate
    }
}