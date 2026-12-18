package com.srijeesolution.rojgaarwaala.presentation.ui.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.appcompat.widget.AppCompatImageView
import com.srijeesolution.rojgaarwaala.R

/** Loader: the Rojgaarwaala logo stays still while a thin gold ring turns round it. */
class LogoSpinner @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : AppCompatImageView(context, attrs) {

    private val density = resources.displayMetrics.density
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * density
        strokeCap = Paint.Cap.ROUND
        color = 0xFFD9A93A.toInt()
    }
    private val track = Paint(ring).apply { color = 0x33D9A93A }
    private val box = RectF()
    private var angle = 0f

    private val spin = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 1000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { angle = it.animatedValue as Float; invalidate() }
    }

    init {
        if (drawable == null) setImageResource(R.drawable.rojgaarwaala_logo_rounded)
        scaleType = ScaleType.CENTER_CROP
        // Logo sits inside the ring, a little smaller than the view.
        val pad = (16 * density).toInt()
        setPadding(pad, pad, pad, pad)
    }

    private val clip = android.graphics.Path()

    override fun onDraw(canvas: Canvas) {
        // Logo cut to a circle inside the ring.
        clip.reset()
        clip.addCircle(width / 2f, height / 2f, (width - paddingLeft - paddingRight) / 2f, android.graphics.Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        super.onDraw(canvas)
        canvas.restore()
        val inset = ring.strokeWidth
        box.set(inset, inset, width - inset, height - inset)
        canvas.drawOval(box, track)
        canvas.drawArc(box, angle - 90f, 110f, false, ring)
    }

    private fun update() {
        val run = isAttachedToWindow && isShown
        if (run && !spin.isStarted) spin.start()
        if (!run && spin.isStarted) spin.cancel()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); update() }
    override fun onDetachedFromWindow() { spin.cancel(); super.onDetachedFromWindow() }
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        update()
    }
}
