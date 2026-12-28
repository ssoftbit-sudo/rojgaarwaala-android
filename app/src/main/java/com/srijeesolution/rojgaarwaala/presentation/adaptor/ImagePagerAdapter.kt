package com.srijeesolution.rojgaarwaala.presentation.adaptor

import android.app.Dialog
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.srijeesolution.rojgaarwaala.utils.Lang
import android.graphics.Color
import android.graphics.drawable.Animatable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.BannerList

/**
 * Home banners. Still images and animated ones (GIF) both show; an animated
 * banner gets a pause/play button, and every banner can open full screen.
 */
class ImagePagerAdapter(
    private val imageUrls: ArrayList<BannerList>?,
    /** true while the user has paused a banner or opened it full screen: the slider should wait. */
    private val onHold: (Boolean) -> Unit = {},
) : RecyclerView.Adapter<ImagePagerAdapter.ImageViewHolder>() {

    inner class ImageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val imageView: ImageView = itemView.findViewById(R.id.imageView)
        val shimmer: View = itemView.findViewById(R.id.imageShimmer)
        val playPause: ImageView = itemView.findViewById(R.id.bannerPlayPause)
        val fullScreen: View = itemView.findViewById(R.id.bannerFullScreen)
        val link: android.widget.TextView = itemView.findViewById(R.id.bannerLink)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ImageViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.image_item, parent, false)
        return ImageViewHolder(view)
    }

    override fun onBindViewHolder(holder: ImageViewHolder, position: Int) {
        holder.shimmer.visibility = View.VISIBLE
        holder.playPause.visibility = View.GONE
        holder.fullScreen.visibility = View.GONE
        bindLink(holder, imageUrls?.getOrNull(position))
        val url = imageUrls?.getOrNull(position)?.imageUrl
        if (TextUtils.isEmpty(url)) return

        Glide.with(holder.imageView.context)
            .load(url)
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Drawable>, isFirstResource: Boolean) = false

                override fun onResourceReady(resource: Drawable, model: Any, target: Target<Drawable>?, dataSource: DataSource, isFirstResource: Boolean): Boolean {
                    val w = resource.intrinsicWidth
                    val h = resource.intrinsicHeight
                    if (w > 0 && h > 0 && holder.imageView.width > 0) {
                        holder.imageView.layoutParams.height = (holder.imageView.width * h.toFloat() / w).toInt()
                        holder.imageView.requestLayout()
                    }
                    holder.shimmer.visibility = View.GONE
                    holder.fullScreen.visibility = View.VISIBLE
                    holder.fullScreen.setOnClickListener { openFullScreen(holder.imageView, url!!) }
                    val anim = resource as? Animatable
                    if (anim != null) {
                        showPlaying(holder.playPause, true)
                        holder.playPause.visibility = View.VISIBLE
                        holder.playPause.setOnClickListener {
                            if (anim.isRunning) anim.stop() else anim.start()
                            showPlaying(holder.playPause, anim.isRunning)
                            onHold(!anim.isRunning)
                        }
                    }
                    return false
                }
            })
            .into(holder.imageView)
    }

    /** A banner with a link gets a button; the button and the banner both open the website. */
    private fun bindLink(holder: ImageViewHolder, banner: BannerList?) {
        val link = banner?.linkUrl?.trim()?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
        holder.link.visibility = if (link == null) View.GONE else View.VISIBLE
        if (link == null) {
            holder.imageView.setOnClickListener(null)
            holder.imageView.isClickable = false
            return
        }
        holder.link.text = (banner.linkText?.takeIf { it.isNotBlank() } ?: Lang.t("आवेदन करें", "Apply")) + "  ↗"
        val open = View.OnClickListener { v ->
            runCatching { v.context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
                .onFailure { Toast.makeText(v.context, Lang.t("लिंक नहीं खुला", "Could not open the link"), Toast.LENGTH_SHORT).show() }
        }
        holder.link.setOnClickListener(open)
        holder.imageView.setOnClickListener(open)
    }

    private fun showPlaying(button: ImageView, playing: Boolean) {
        button.setImageResource(if (playing) R.drawable.ic_banner_pause else R.drawable.ic_banner_play)
        button.contentDescription = button.context.getString(if (playing) R.string.banner_pause else R.string.banner_play)
    }

    /** Black full screen with the whole banner (animated ones keep playing) and a close button. */
    private fun openFullScreen(from: View, url: String) {
        val ctx = from.context
        val dp = ctx.resources.displayMetrics.density
        val dialog = Dialog(ctx, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(ctx).apply { setBackgroundColor(Color.BLACK) }
        val image = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener { dialog.dismiss() }
        }
        root.addView(image, FrameLayout.LayoutParams(-1, -1))
        root.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(Color.WHITE)
            background = ctx.getDrawable(R.drawable.bg_banner_control)
            val pad = (10 * dp).toInt()
            setPadding(pad, pad, pad, pad)
            contentDescription = ctx.getString(R.string.banner_close)
            setOnClickListener { dialog.dismiss() }
        }, FrameLayout.LayoutParams((44 * dp).toInt(), (44 * dp).toInt(), Gravity.TOP or Gravity.END).apply {
            val m = (16 * dp).toInt()
            setMargins(m, (40 * dp).toInt(), m, m)
        })
        dialog.setContentView(root)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        Glide.with(ctx).load(url).into(image)
        onHold(true)
        dialog.setOnDismissListener { onHold(false) }
        dialog.show()
    }

    override fun getItemCount(): Int = imageUrls?.size ?: 0
}
