package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.utils.InAppNotification
import com.srijeesolution.rojgaarwaala.utils.InAppNotificationStore
import com.srijeesolution.rojgaarwaala.utils.NotificationGroups
import com.srijeesolution.rojgaarwaala.utils.NotificationGroups.Kind
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefs
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Notifications tab (design 8k): green hero with "सब पढ़ लिया", chips by kind,
 * cards grouped by day. Unread cards are pale gold with a red dot. Swipe left
 * to remove one.
 */
@AndroidEntryPoint
class NotificationsFragment : Fragment() {

    @Inject
    lateinit var sharedPrefs: SharedPrefs

    private var chip = Kind.ALL
    private var subtitle: TextView? = null
    private var chipRow: LinearLayout? = null
    private var list: RecyclerView? = null
    private var empty: View? = null
    private val adapter = Adapter()

    // WhatsApp-style 24h stories, as on the old Stories tab.
    private var storyRow: RecyclerView? = null
    private var circleAdapter: com.srijeesolution.rojgaarwaala.presentation.adaptor.StoriesCircleAdapter? = null
    private var circleStories: List<com.srijeesolution.rojgaarwaala.data.remote.model.CircleStory> = emptyList()
    private val homeVm by lazy {
        androidx.lifecycle.ViewModelProvider(requireActivity())[com.srijeesolution.rojgaarwaala.presentation.viewmodel.HomePageViewModel::class.java]
    }
    private val storyViewerLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { loadStories() }

    private fun loadStories() {
        homeVm.getActiveStories(com.srijeesolution.rojgaarwaala.utils.DeviceKeyUtils.getOrCreateDeviceKey(sharedPrefs), forceRefresh = true)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        homeVm.activeStoriesLiveData.observe(viewLifecycleOwner) { r ->
            if (r is com.srijeesolution.rojgaarwaala.network.handler.ApiResult.Success) {
                circleStories = r.data?.data?.stories.orEmpty()
                circleAdapter?.updateStories(circleStories)
                storyRow?.visibility = if (circleStories.isEmpty()) View.GONE else View.VISIBLE
            }
        }
        loadStories()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(R.color.app_background))
        }
        root.addView(hero())
        storyRow = RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx, LinearLayoutManager.HORIZONTAL, false)
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(dp(12), dp(12), dp(12), 0)
            visibility = View.GONE
            circleAdapter = com.srijeesolution.rojgaarwaala.presentation.adaptor.StoriesCircleAdapter(emptyList()) { _, index ->
                storyViewerLauncher.launch(
                    android.content.Intent(ctx, StoryViewerActivity::class.java)
                        .putParcelableArrayListExtra(StoryViewerActivity.EXTRA_STORIES, ArrayList(circleStories))
                        .putExtra(StoryViewerActivity.EXTRA_START_INDEX, index),
                )
            }
            adapter = circleAdapter
        }
        root.addView(storyRow)
        root.addView(HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(14), dp(14), dp(14), dp(4))
            chipRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            addView(chipRow)
        })
        val frame = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        list = RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx)
            adapter = this@NotificationsFragment.adapter
            clipToPadding = false
            setPadding(dp(14), 0, dp(14), dp(24))
        }
        frame.addView(list)
        empty = emptyState()
        frame.addView(empty)
        root.addView(frame)
        ItemTouchHelper(SwipeToRemove()).attachToRecyclerView(list)
        return root
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val all = InAppNotificationStore.list(sharedPrefs).sortedByDescending { it.receivedAt }
        val unread = all.count { !it.read }
        subtitle?.text = if (unread > 0) Lang.t("$unread नई सूचनाएँ", "$unread new") else Lang.t("सब पढ़ ली गईं", "All read")
        renderChips()
        val shown = all.filter { NotificationGroups.matches(it.type, chip) }
        val rows = mutableListOf<Any>()
        var lastDay: String? = null
        shown.forEach {
            val day = NotificationGroups.dayLabel(it.receivedAt)
            if (day != lastDay) { rows += day; lastDay = day }
            rows += it
        }
        adapter.submit(rows)
        empty?.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        list?.visibility = if (shown.isEmpty()) View.GONE else View.VISIBLE
        (activity as? MainActivity)?.refreshNotificationUi()
    }

    private fun hero(): View {
        val ctx = requireContext()
        val hero = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_royal_hero)
            setPadding(dp(18), dp(14), dp(18), dp(20))
        }
        val baseTop = dp(14)
        ViewCompat.setOnApplyWindowInsetsListener(hero) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            v.setPadding(v.paddingLeft, baseTop + top, v.paddingRight, v.paddingBottom)
            insets
        }
        hero.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(ctx).apply {
                text = Lang.t("सूचनाएँ", "Alerts")
                textSize = 22f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(ctx).apply {
                text = Lang.t("✓ सब पढ़ लिया", "✓ Mark all read")
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(color(R.color.royal_gold))
                setPadding(dp(8), dp(6), 0, dp(6))
                setOnClickListener {
                    InAppNotificationStore.markAllRead(sharedPrefs)
                    render()
                }
            })
        })
        subtitle = TextView(ctx).apply {
            textSize = 13f
            setTextColor(0xCCFFFFFF.toInt())
            setPadding(0, dp(4), 0, 0)
        }
        hero.addView(subtitle)
        return hero
    }

    private fun renderChips() {
        val row = chipRow ?: return
        row.removeAllViews()
        Kind.entries.forEach { kind ->
            val on = kind == chip
            row.addView(TextView(requireContext()).apply {
                text = kind.label
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (on) Color.WHITE else color(R.color.text_primary))
                background = GradientDrawable().apply {
                    cornerRadius = dp(99).toFloat()
                    if (on) setColor(color(R.color.royal_green)) else { setColor(Color.WHITE); setStroke(dp(1), color(R.color.royal_line)) }
                }
                setPadding(dp(16), dp(8), dp(16), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(8) }
                setOnClickListener { chip = kind; render() }
            })
        }
    }

    private fun emptyState(): View {
        val ctx = requireContext()
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(32), dp(56), dp(32), dp(32))
            visibility = View.GONE
            addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_royal_bell)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFE4F1EA.toInt()) }
                setPadding(dp(24), dp(24), dp(24), dp(24))
                layoutParams = LinearLayout.LayoutParams(dp(84), dp(84))
            })
            addView(TextView(ctx).apply {
                text = Lang.t("अभी कोई सूचना नहीं", "No notifications yet")
                textSize = 18f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(color(R.color.text_primary))
                setPadding(0, dp(16), 0, dp(6))
            })
            addView(TextView(ctx).apply {
                text = Lang.t("नया काम, हाज़िरी या पेमेंट की ख़बर यहाँ आएगी", "New work, attendance and payment alerts will show here")
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(color(R.color.text_secondary))
            })
        }
    }

    private fun open(item: InAppNotification) {
        InAppNotificationStore.markRead(sharedPrefs, item.dedupeKey)
        if (item.type.isBlank()) { render(); return }
        startActivity(
            Intent(requireContext(), MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("type", item.type)
                putExtra("notification_type", item.type)
                putExtra("id", item.targetId)
                putExtra("notification_id", item.targetId)
                putExtra("scheduled_image_id", item.targetId)
                putExtra("application_id", item.targetId)
                putExtra("video_id", item.targetId)
                putExtra("from_inbox", true)
            },
        )
    }

    /** Icon, its tint box and the button word for each kind. */
    private fun style(kind: Kind): Triple<Int, Int, String> = when (kind) {
        Kind.WORK -> Triple(R.drawable.ic_royal_bricks_dark, 0xFFFFF0C8.toInt(), Lang.t("काम देखें", "View job"))
        Kind.ATTENDANCE -> Triple(R.drawable.ic_royal_check, 0xFFE4F1EA.toInt(), Lang.t("देखें", "View"))
        Kind.PAYMENT -> Triple(R.drawable.ic_royal_rupee_blue, 0xFFE3EEFD.toInt(), Lang.t("देखें", "View"))
        else -> Triple(R.drawable.ic_royal_play_purple, 0xFFF3E5F5.toInt(), Lang.t("देखें", "View"))
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var rows: List<Any> = emptyList()
            private set

        fun submit(newRows: List<Any>) {
            rows = newRows
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

        override fun getItemViewType(position: Int) = if (rows[position] is String) 0 else 1
        override fun getItemCount() = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val ctx = parent.context
            val v: View = if (viewType == 0) {
                TextView(ctx).apply {
                    textSize = 12f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(color(R.color.text_secondary))
                    setPadding(dp(4), dp(16), 0, dp(8))
                    layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                }
            } else {
                LayoutInflater.from(ctx).inflate(R.layout.item_royal_notification, parent, false)
            }
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val row = rows[position]
            if (row is String) { (holder.itemView as TextView).text = row; return }
            val item = row as InAppNotification
            val v = holder.itemView
            val (icon, tint, action) = style(NotificationGroups.kindOf(item.type))
            v.findViewById<ImageView>(R.id.royalNotifIcon).apply {
                setImageResource(icon)
                background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(tint) }
            }
            v.findViewById<TextView>(R.id.royalNotifTitle).text = item.title.ifBlank { getString(R.string.app_name) }
            // "2 दिन · message" on one line: the time leads the message, a red dot if unread.
            v.findViewById<TextView>(R.id.royalNotifBody).text = android.text.SpannableStringBuilder().apply {
                val ago = NotificationGroups.shortAgo(item.receivedAt)
                append(ago)
                setSpan(android.text.style.RelativeSizeSpan(0.85f), 0, length, 0)
                setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, length, 0)
                if (!item.read) {
                    val at = length
                    append(" ●")
                    setSpan(android.text.style.ForegroundColorSpan(0xFFD32F2F.toInt()), at, length, 0)
                }
                if (item.body.isNotBlank()) append("  ·  ").append(item.body)
            }
            v.findViewById<TextView>(R.id.royalNotifTime).visibility = View.GONE
            v.findViewById<View>(R.id.royalNotifDot).visibility = View.GONE
            v.findViewById<View>(R.id.royalNotifAction).apply {
                contentDescription = action
                visibility = if (item.type.isBlank()) View.GONE else View.VISIBLE
                setOnClickListener { open(item) }
            }
            v.setBackgroundResource(if (item.read) R.drawable.bg_royal_tile else R.drawable.bg_royal_notif_unread)
            v.setOnClickListener { open(item) }
        }
    }

    /** Swipe left: a red "✕ हटाएँ" shows under the card, then it is removed. */
    private inner class SwipeToRemove : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT) {
        private val red = Paint().apply { color = 0xFFC62828.toInt(); isAntiAlias = true }
        private val label = Paint().apply {
            color = Color.WHITE
            isAntiAlias = true
            textSize = dp(14).toFloat()
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }

        override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder) =
            if (vh.itemViewType == 1) super.getMovementFlags(rv, vh) else 0

        override fun onMove(rv: RecyclerView, a: RecyclerView.ViewHolder, b: RecyclerView.ViewHolder) = false

        override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
            val item = adapter.rows.getOrNull(vh.bindingAdapterPosition) as? InAppNotification ?: return
            InAppNotificationStore.remove(sharedPrefs, item.dedupeKey)
            render()
        }

        override fun onChildDraw(c: Canvas, rv: RecyclerView, vh: RecyclerView.ViewHolder, dX: Float, dY: Float, state: Int, active: Boolean) {
            val v = vh.itemView
            if (dX < 0) {
                val r = RectF(v.right + dX, v.top.toFloat(), v.right.toFloat(), (v.bottom - dp(10)).toFloat())
                c.drawRoundRect(r, dp(20).toFloat(), dp(20).toFloat(), red)
                c.drawText(Lang.t("✕ हटाएँ", "✕ Remove"), v.right - dp(48).toFloat(), v.top + (v.height - dp(10)) / 2f + dp(5), label)
            }
            super.onChildDraw(c, rv, vh, dX, dY, state, active)
        }
    }

    private fun color(res: Int) = ContextCompat.getColor(requireContext(), res)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        subtitle = null
        chipRow = null
        list = null
        empty = null
        super.onDestroyView()
    }
}
