package com.pushwoosh.inapp.ui.view

import android.content.Context
import android.graphics.Color
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.graphics.Insets
import com.pushwoosh.inapp.ui.animation.InAppAnimations
import com.pushwoosh.inapp.ui.animation.ReduceMotionUtil
import com.pushwoosh.inapp.ui.image.InAppImageLoader
import com.pushwoosh.inapp.ui.model.SheetContent
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * True when a fling should dismiss the sheet: vertically dominant and downward — the card is pinned
 * to the bottom edge, so that is the way it leaves. iOS's point thresholds (90 / 900) are not
 * ported: `GestureDetector` reports velocity in its own units.
 */
internal fun shouldCloseSheetOnFling(velocityX: Float, velocityY: Float): Boolean =
    velocityY > abs(velocityX)

/** iOS media geometry: the cover is `width × 0.52`. */
private const val COVER_ASPECT = 0.52f

/**
 * …but never more than this share of the height the card was offered — see
 * [SheetInAppView.CoverImage].
 */
private const val COVER_MAX_HEIGHT_FRACTION = 0.4f

/**
 * Bottom sheet: a card pinned to the bottom edge with a grabber, optional cover, left-aligned text
 * and a column of buttons. Swipe down dismisses; `dimsBackground` adds a tap-to-dismiss dimmed
 * backdrop.
 */
internal class SheetInAppView(context: Context, content: SheetContent) :
    InAppTemplateView(context) {

    private val reduceMotion = ReduceMotionUtil.isReduceMotionEnabled(context)
    private val bottomPad = dp(16f)
    private val closeMargin = dp(9f)
    private val card: FrameLayout
    private val scroll = ScrollView(context)
    private val column: LinearLayout
    private var closeButton: View? = null
    private var pendingEntrance: View.OnLayoutChangeListener? = null

    private val gestureDetector =
        GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                // A gesture that begins over scrolled-down content is the user paging back toward
                // the
                // top, not a dismiss — even when the drag itself reaches the top before the fling
                // fires.
                // Sampled at DOWN for exactly that reason: by fling time the ScrollView has already
                // eaten
                // the drag and scrollY may be back at 0.
                private var startedAtTop = true

                override fun onDown(e: MotionEvent): Boolean {
                    startedAtTop = scroll.scrollY == 0
                    return false
                }

                override fun onFling(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    velocityX: Float,
                    velocityY: Float
                ): Boolean {
                    if (startedAtTop && shouldCloseSheetOnFling(velocityX, velocityY)) {
                        requestClose()
                        return true
                    }
                    return false
                }
            })

    init {
        if (content.dimsBackground) {
            addView(
                View(context).apply {
                    setBackgroundColor(Color.parseColor("#99000000"))
                    setOnClickListener { requestClose() }
                },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        // The gesture is read in dispatchTouchEvent, not a listener: a clickable child consumes
        // the stream it starts, so a swipe starting on a button would never reach a listener.
        card =
            object : FrameLayout(context) {
                    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                        gestureDetector.onTouchEvent(ev)
                        return super.dispatchTouchEvent(ev)
                    }
                }
                .apply {
                    background =
                        InAppViewUtils.topRoundedBackground(
                            content.backgroundColor, dp(28f).toFloat())
                    elevation = dp(8f).toFloat()
                    // Clickable so the card swallows body taps: otherwise a tap falls through to
                    // the backdrop's tap-to-dismiss, or on a floating sheet into the app below.
                    isClickable = true
                }
        addView(
            card,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        // The column scrolls: measured AT_MOST against the card, overflowing copy squashed the tail
        // children, leaving the last CTA an untappable sliver on a landscape phone.
        card.addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        column =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, bottomPad)
            }
        scroll.addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        column.addView(
            View(context).apply {
                background =
                    InAppViewUtils.roundedBackground(
                        grabberColor(content.backgroundColor), dp(2.5f).toFloat())
            },
            LinearLayout.LayoutParams(dp(36f), dp(5f)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(8f)
            })

        val hasCover = content.imageUrl != null
        content.imageUrl?.let { url ->
            val image = CoverImage(context)
            column.addView(image, row(topMargin = dp(12f), horizontalMargin = dp(14f)))
            InAppViewUtils.clipToRoundedCorners(image, dp(18f).toFloat())
            InAppImageLoader.load(url, image)
        }

        // iOS's stack puts 14 between blocks and the text block carries its own 2pt inset; with no
        // cover above, the text starts 8 under the grabber instead.
        val textTop = if (hasCover) dp(16f) else dp(8f)
        var hasBlockAbove = hasCover
        content.title?.let {
            column.addView(
                InAppViewUtils.makeText(context, it.text, it.color, 22f, true),
                row(topMargin = textTop, horizontalMargin = dp(24f)))
            hasBlockAbove = true
        }
        content.message?.let {
            // iOS gets the 6 from UIStackView.spacing, which applies between items: a message with
            // no title above it starts the text block instead of being pushed down by a gap.
            val top = if (content.title != null) dp(6f) else textTop
            column.addView(
                InAppViewUtils.makeText(context, it.text, it.color, 15f, false),
                row(topMargin = top, horizontalMargin = dp(24f)))
            hasBlockAbove = true
        }
        content.buttons.forEachIndexed { index, button ->
            // The first button pays the stack gap (14) on top of the block's own inset (10) only
            // when there is a block above it to be separated from.
            val top = if (index == 0 && hasBlockAbove) dp(24f) else dp(10f)
            column.addView(
                InAppViewUtils.makeButton(context, button) { dispatchAction(it) },
                row(topMargin = top, horizontalMargin = dp(20f)))
        }

        // Strictly by the flag, no forced show: a downward fling always dismisses the sheet, so the
        // ✕ is never the only way out (banner's rule, and iOS's for this template).
        if (content.showCloseButton) {
            val size = dp(InAppViewUtils.CLOSE_BUTTON_SIZE_DP)
            closeButton =
                InAppViewUtils.makeCardCloseButton(context) { requestClose() }
                    .also {
                        card.addView(
                            it,
                            LayoutParams(size, size, Gravity.TOP or Gravity.END).apply {
                                topMargin = closeMargin
                                marginEnd = closeMargin
                            })
                    }
        }
    }

    /**
     * iOS uses `tertiaryLabel` here, which follows the *device* theme instead of the surface: on a
     * white sheet in dark mode the grabber disappears. Contrast against the card colour instead.
     */
    private fun grabberColor(background: Int): Int {
        val luminance =
            (0.299f * Color.red(background) +
                0.587f * Color.green(background) +
                0.114f * Color.blue(background)) / 255f
        return if (luminance > 0.65f) Color.parseColor("#4D000000")
        else Color.parseColor("#4DFFFFFF")
    }

    private fun dp(value: Float) = InAppViewUtils.dp(context, value)

    private fun row(topMargin: Int, horizontalMargin: Int) =
        LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply {
                this.topMargin = topMargin
                marginStart = horizontalMargin
                marginEnd = horizontalMargin
            }

    override fun onInsetsApplied(insets: Insets) {
        // The top inset caps the card, not pads the column: a tall bottom-pinned sheet would
        // otherwise grow under the status bar, taking the corners, grabber and ✕ with it.
        card.layoutParams = (card.layoutParams as LayoutParams).apply { topMargin = insets.top }
        column.setPadding(insets.left, 0, insets.right, bottomPad + insets.bottom)
        closeButton?.let {
            // The card is edge-to-edge, so the ✕ needs the side inset itself, or a landscape nav
            // bar or cutout on the END edge eats the tap; the card never reaches the status bar.
            InAppViewUtils.applyChipInsets(it, layoutDirection, insets, closeMargin, closeMargin)
        }
    }

    // The ✕ inset picks its physical side from layoutDirection, but the direction resolves only at
    // the first measure — after the first insets pass — so an RTL host would keep the LTR side
    // until the next insets change. Re-apply when the resolution lands. The null check is not
    // showCloseButton in disguise: the base View constructor delivers a first resolution before
    // this class's fields exist, and the ✕ is the only side-aware consumer anyway.
    override fun onRtlPropertiesChanged(layoutDirection: Int) {
        super.onRtlPropertiesChanged(layoutDirection)
        if (closeButton != null) onInsetsApplied(systemInsets)
    }

    private fun enterOffset() = (card.height + dp(40f)).toFloat()

    override fun animateIn() {
        // The card is not laid out yet, so its height and slide offset are 0: hide it now and slide
        // from the first layout pass; a fixed offset would slide a tall sheet in from mid-screen.
        card.alpha = 0f
        if (card.height > 0) {
            slideCardIn()
            return
        }
        pendingEntrance =
            object : View.OnLayoutChangeListener {
                    override fun onLayoutChange(
                        v: View,
                        left: Int,
                        top: Int,
                        right: Int,
                        bottom: Int,
                        oldLeft: Int,
                        oldTop: Int,
                        oldRight: Int,
                        oldBottom: Int
                    ) {
                        cancelPendingEntrance()
                        slideCardIn()
                    }
                }
                .also { card.addOnLayoutChangeListener(it) }
    }

    private fun slideCardIn() = InAppAnimations.slideIn(card, enterOffset(), reduceMotion) {}

    /**
     * Disarms the deferred entrance. Kept out of the listener's own body only in name: it runs
     * there too, so the entrance stays one-shot.
     */
    private fun cancelPendingEntrance() {
        pendingEntrance?.let { card.removeOnLayoutChangeListener(it) }
        pendingEntrance = null
    }

    override fun animateOut(onEnd: () -> Unit) {
        // A dismiss before the first layout would let the armed entrance restart the slide on the
        // same animator and cancel the exit, while the cancelled slideOut still calls onEnd.
        cancelPendingEntrance()
        InAppAnimations.slideOut(card, enterOffset(), reduceMotion, onEnd)
    }

    /**
     * The cover recomputes its proportion on every measure: `InAppOverlayActivity` declares
     * `configChanges="orientation|…"`, so the view is never rebuilt and a height computed once from
     * `displayMetrics` would be left over from the previous orientation. The fixed proportion also
     * holds the frame on a broken image — the placeholder has no intrinsic size.
     */
    private class CoverImage(context: Context) : AppCompatImageView(context) {
        init {
            scaleType = ScaleType.CENTER_CROP
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            var height = (width * COVER_ASPECT).roundToInt()
            // On a landscape phone width × 0.52 outgrows the card: cap it by the offered height.
            // The ScrollView offers UNSPECIFIED (hence not EXACTLY); size 0 means no constraint.
            val available = MeasureSpec.getSize(heightMeasureSpec)
            if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY && available > 0) {
                height = height.coerceAtMost((available * COVER_MAX_HEIGHT_FRACTION).roundToInt())
            }
            super.onMeasure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        }
    }
}
