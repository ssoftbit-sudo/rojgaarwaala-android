package com.srijeesolution.rojgaarwaala.utils

import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.Category
import com.srijeesolution.rojgaarwaala.presentation.adaptor.CategoryGridAdapter

/** Royal sheet with every category; a tap opens that category's reels. */
object CategoryPicker {
    fun show(context: Context, categories: List<Category>, onPick: (Category) -> Unit) {
        val dialog = BottomSheetDialog(context)
        val dp = context.resources.displayMetrics.density
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_royal_sheet)
            setPadding((16 * dp).toInt(), (18 * dp).toInt(), (16 * dp).toInt(), (20 * dp).toInt())
        }
        root.addView(TextView(context).apply {
            text = Lang.t("सब कैटेगरी", "All categories")
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(context.getColor(R.color.text_primary))
        })
        root.addView(TextView(context).apply {
            text = Lang.t("कैटेगरी चुनें, उसकी रील्स खुलेंगी", "Pick a category to open its reels")
            textSize = 13f
            setTextColor(context.getColor(R.color.text_secondary))
            setPadding(0, (2 * dp).toInt(), 0, (12 * dp).toInt())
        })
        root.addView(RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 4)
            overScrollMode = View.OVER_SCROLL_NEVER
            adapter = CategoryGridAdapter(categories, onItemClick = { dialog.dismiss(); onPick(it) }, showViewAll = false)
        })
        dialog.setContentView(root)
        (root.parent as? View)?.setBackgroundColor(Color.TRANSPARENT)
        dialog.show()
    }
}
