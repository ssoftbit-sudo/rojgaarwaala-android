package com.srijeesolution.rojgaarwaala.presentation.ui.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator

/** Skeleton placeholder: a soft grey block with a light sweep moving across. */
class ShimmerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val base = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE6E1D5.toInt() }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val shift = Matrix()
    private val radius = 8 * resources.displayMetrics.density
    private var progress = 0f

    private val sweep = ValueAnimator.ofFloat(-1f, 2f).apply {
        duration = 1200
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { progress = it.animatedValue as Float; invalidate() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        shine.shader = LinearGradient(
            0f, 0f, w * 0.5f, 0f,
            intArrayOf(0x00FFFFFF, 0x99FFFFFF.toInt(), 0x00FFFFFF),
            null, Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        box.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(box, radius, radius, base)
        shift.setTranslate(progress * width - width * 0.25f, 0f)
        shine.shader?.setLocalMatrix(shift)
        canvas.drawRoundRect(box, radius, radius, shine)
    }

    private fun update() {
        val run = isAttachedToWindow && isShown
        if (run && !sweep.isStarted) sweep.start()
        if (!run && sweep.isStarted) sweep.cancel()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); update() }
    override fun onDetachedFromWindow() { sweep.cancel(); super.onDetachedFromWindow() }
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        update()
    }
}
