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
        "backButton", "companyBack", "detailBack", "dayJobBack", "myJobsBack", "postBack",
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

    /** Green under the status bar, the page colour below it. */
    private fun greenStatusStrip(root: View) {
        val ctx = root.context
        val page = (root.background as? ColorDrawable)?.color ?: ContextCompat.getColor(ctx, R.color.app_background)
        val green = ContextCompat.getColor(ctx, R.color.royal_green_dark)
        val layers = LayerDrawable(arrayOf(ColorDrawable(page), ColorDrawable(green)))
        root.background = layers
        root.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val top = ViewCompat.getRootWindowInsets(v)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
            layers.setLayerHeight(1, top)
            layers.setLayerGravity(1, android.view.Gravity.TOP)
        }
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

    private fun styleHeader(header: ViewGroup, back: View?) {
        val ctx = header.context
        val dp = ctx.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val white = Color.WHITE

        // Reach the screen edges even when the parent has side padding.
        val parent = header.parent as? ViewGroup
        (header.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
            val padL = parent?.paddingLeft ?: 0
            val padR = parent?.paddingRight ?: 0
            lp.leftMargin = -padL
            lp.rightMargin = -padR
            lp.bottomMargin = lp.bottomMargin + px(8)
            // A fixed-height bar (56dp, actionBarSize) would clip the taller hero.
            if (lp.height > 0) lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            header.layoutParams = lp
        }
        header.background = ContextCompat.getDrawable(ctx, R.drawable.bg_royal_hero)
        header.setPadding(
            maxOf(header.paddingLeft, px(16)),
            maxOf(header.paddingTop, px(14)),
            maxOf(header.paddingRight, px(16)),
            maxOf(header.paddingBottom, px(20)),
        )
        header.minimumHeight = px(72)
        header.elevation = 0f
        (header as? Toolbar)?.apply {
            setTitleTextColor(white)
            setSubtitleTextColor(0xCCFFFFFF.toInt())
            navigationIcon?.mutate()?.setTint(white)
            // The up arrow is added after setSupportActionBar, so style it a frame later:
            // white arrow in the same glass circle as the other screens.
            post {
                navigationIcon?.mutate()?.setTint(white)
                for (i in 0 until childCount) {
                    val b = getChildAt(i) as? ImageButton ?: continue
                    if (b.drawable == null || b.drawable !== navigationIcon) continue
                    val inset = px(9)
                    b.background = android.graphics.drawable.InsetDrawable(GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0x26FFFFFF)
                        setStroke(px(1), 0x33FFFFFF)
                    }, inset)
                }
            }
        }

        if (back is ImageView) {
            back.setImageResource(R.drawable.ic_arrow_back_white)
            back.imageTintList = ColorStateList.valueOf(white)
            back.clearColorFilter()
            back.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x26FFFFFF)
                setStroke(px(1), 0x33FFFFFF)
            }
            back.setPadding(px(8), px(8), px(8), px(8))
            back.layoutParams = back.layoutParams.apply { width = px(38); height = px(38) }
        } else if (back is TextView) {
            back.setTextColor(white)
        }
        header.whitenText(skip = back)
    }

    /** Titles and plain lines turn white; chips and buttons with their own background keep theirs. */
    private fun View.whitenText(skip: View?) {
        if (this === skip) return
        when (this) {
            is TextView -> if (background == null) {
                val big = textSize >= 16 * resources.displayMetrics.scaledDensity
                setTextColor(if (big) Color.WHITE else 0xD9FFFFFF.toInt())
            }
            is ImageView -> if (background == null) imageTintList = ColorStateList.valueOf(Color.WHITE)
            is ViewGroup -> for (i in 0 until childCount) getChildAt(i).whitenText(skip)
        }
    }
}
