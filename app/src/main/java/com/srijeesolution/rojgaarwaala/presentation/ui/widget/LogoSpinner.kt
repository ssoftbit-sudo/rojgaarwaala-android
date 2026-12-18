package com.srijeesolution.rojgaarwaala.presentation.ui.widget

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.View
import androidx.appcompat.widget.AppCompatImageView
import com.srijeesolution.rojgaarwaala.R

/** Loader: the Rojgaarwaala logo gently pulsing (a heartbeat) while visible. */
class LogoSpinner @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : AppCompatImageView(context, attrs) {

    private val spin = ObjectAnimator.ofPropertyValuesHolder(
        this,
        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 0.86f, 1.08f),
        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.86f, 1.08f),
        android.animation.PropertyValuesHolder.ofFloat(View.ALPHA, 0.75f, 1f),
    ).apply {
        duration = 650
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.REVERSE
        interpolator = android.view.animation.AccelerateDecelerateInterpolator()
    }

    init {
        if (drawable == null) setImageResource(R.drawable.rojgaarwaala_logo_rounded)
        scaleType = ScaleType.FIT_CENTER
    }

    private fun update() {
        val run = isAttachedToWindow && isShown
        if (run && !spin.isStarted) spin.start()
        if (!run && spin.isStarted) { spin.cancel(); scaleX = 1f; scaleY = 1f; alpha = 1f }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); update() }
    override fun onDetachedFromWindow() { spin.cancel(); super.onDetachedFromWindow() }
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        update()
    }
}
