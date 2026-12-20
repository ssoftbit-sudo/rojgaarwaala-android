package com.srijeesolution.rojgaarwaala.utils

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.srijeesolution.rojgaarwaala.R

/**
 * Design 8 (Royal) for every screen without hand-made chrome: the status bar
 * strip turns green, and the row that holds a screen's back button becomes
 * the green hero header (rounded bottom, soft rings, white title, a glass
 * back circle). Screens keep their own layouts; only the top changes.
 */
object RoyalChrome {
    private const val TAG = "RoyalChrome"

    /** Back buttons used by the app's screens, in the order they are tried. */
    private val BACK_IDS = listOf(
        "backButton", "companyBack", "dayJobBack", "myJobsBack", "postBack",
        "helpDeskBackButton", "locationBackButton", "mapPinBackButton", "profileBackButton", "resumeBack", "teamBack",
    )

    /** Screens that draw their own dark or full-screen chrome. */
    private val SKIP = setOf(
        "MainActivity", "VideoPlayerActivity", "StoryViewerActivity", "ImageViewerActivity", "SplashActivity",
    )

    fun apply(activity: Activity) {
        if (activity.javaClass.simpleName in SKIP) return
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val root = content.getChildAt(0) ?: return
        if (root.getTag(R.id.tag_royal_chrome) == true) return
        root.setTag(R.id.tag_royal_chrome, true)
        try {
            greenStatusStrip(root)
            findHeader(activity, root)?.let { (header, back) -> styleHeader(header, back) }
        } catch (t: Throwable) {
            Log.w(TAG, "Royal header skipped", t)
        }
    }

    /** No green strip any more: the page colour runs under the status bar, with dark icons. */
    private fun greenStatusStrip(root: View) {
        val activity = root.context as? Activity ?: return
        androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            .isAppearanceLightStatusBars = true
    }

    private fun findHeader(activity: Activity, root: View): Pair<ViewGroup, View?>? {
        root.findToolbar()?.let { return it to null }
        val res = activity.resources
        for (name in BACK_IDS) {
            val id = res.getIdentifier(name, "id", activity.packageName)
            if (id == 0) continue
            val back = root.findViewById<View>(id) ?: continue
            val header = back.parent as? ViewGroup ?: continue
            if (header === root) continue
            return header to back
        }
        return null
    }

    private fun View.findToolbar(): Toolbar? {
        if (this is Toolbar) return this
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).findToolbar()?.let { return it }
        return null
    }

    /** For a screen inside the main tabs: the header also clears the status bar. */
    fun styleTabHeader(header: ViewGroup, back: View?) {
        styleHeader(header, back)
        val base = header.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(header) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            v.setPadding(v.paddingLeft, base + top, v.paddingRight, v.paddingBottom)
            insets
        }
        ViewCompat.requestApplyInsets(header)
    }

    /**
     * Design "bina header": no green bar. The page colour shows through, the back
     * button is a white circle with a green arrow, the title is big and green and
     * the lines under it are grey.
     */
    private fun styleHeader(header: ViewGroup, back: View?) {
        val ctx = header.context
        val dp = ctx.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val green = ContextCompat.getColor(ctx, R.color.royal_green)

        val parent = header.parent as? ViewGroup
        (header.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
            lp.leftMargin = -(parent?.paddingLeft ?: 0)
            lp.rightMargin = -(parent?.paddingRight ?: 0)
            if (lp.height > 0) lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            header.layoutParams = lp
        }
        header.background = null
        header.setPadding(maxOf(header.paddingLeft, px(16)), maxOf(header.paddingTop, px(10)),
            maxOf(header.paddingRight, px(16)), maxOf(header.paddingBottom, px(8)))
        header.elevation = 0f
        (header as? Toolbar)?.apply {
            setTitleTextColor(green)
            setSubtitleTextColor(SUB_GREY)
            navigationIcon?.mutate()?.setTint(green)
            post {
                navigationIcon?.mutate()?.setTint(green)
                for (i in 0 until childCount) {
                    val c = getChildAt(i)
                    if (c is ImageButton && c.drawable != null && c.drawable === navigationIcon) {
                        c.background = android.graphics.drawable.InsetDrawable(backCircle(px(1)), px(9))
                    }
                    if (c is TextView) { c.textSize = 22f; c.setTypeface(c.typeface, android.graphics.Typeface.BOLD) }
                }
            }
        }

        if (back is ImageView) {
            back.setImageResource(R.drawable.ic_arrow_back_white)
            back.imageTintList = ColorStateList.valueOf(green)
            back.clearColorFilter()
            back.background = backCircle(px(1))
            back.setPadding(px(8), px(8), px(8), px(8))
            back.layoutParams = back.layoutParams.apply { width = px(38); height = px(38) }
        } else if (back is TextView) {
            back.setTextColor(green)
        }
        header.greenText(skip = back, green = green)
    }

    private fun backCircle(stroke: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.WHITE)
        setStroke(stroke, LINE)
    }

    /** Big titles turn green and bold; small lines grey. Chips and buttons with their own background keep theirs. */
    private fun View.greenText(skip: View?, green: Int) {
        if (this === skip) return
        when (this) {
            is TextView -> if (background == null) {
                val big = textSize >= 16 * resources.displayMetrics.scaledDensity
                if (big) {
                    setTextColor(green)
                    if (textSize < 22 * resources.displayMetrics.scaledDensity) textSize = 22f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                } else {
                    setTextColor(SUB_GREY)
                }
            }
            is ImageView -> if (background == null) imageTintList = ColorStateList.valueOf(green)
            is ViewGroup -> for (i in 0 until childCount) getChildAt(i).greenText(skip, green)
        }
    }

    private const val SUB_GREY = 0xFF7A7363.toInt()
    private const val LINE = 0xFFE6E1D5.toInt()
}
