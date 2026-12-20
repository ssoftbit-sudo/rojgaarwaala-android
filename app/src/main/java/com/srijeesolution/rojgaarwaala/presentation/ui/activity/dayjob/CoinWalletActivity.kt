package com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.CoinPack
import com.srijeesolution.rojgaarwaala.data.remote.model.CoinWallet
import com.srijeesolution.rojgaarwaala.data.repository.DayJobOutcome
import com.srijeesolution.rojgaarwaala.data.repository.DayJobRepository
import com.srijeesolution.rojgaarwaala.utils.Lang
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

/**
 * The 1 Day Job coin wallet: how many coins, how many are held for work not done yet,
 * what can be used, the packs to buy, and every coin movement.
 */
@AndroidEntryPoint
class CoinWalletActivity : AppCompatActivity() {

    @Inject lateinit var repository: DayJobRepository

    private lateinit var body: LinearLayout
    private lateinit var loading: ProgressBar
    private var pendingOrder: String? = null
    private var pageOpened = false
    private var selected: CoinPack? = null

    private val green by lazy { ContextCompat.getColor(this, R.color.royal_green) }
    private val grey = Color.parseColor("#7A7363")
    private val line = Color.parseColor("#E6E1D5")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = true
        pendingOrder = savedInstanceState?.getString(STATE_ORDER)
        pageOpened = savedInstanceState?.getBoolean(STATE_PAGE_OPENED) ?: false
        val root = FrameLayout(this).apply { setBackgroundColor(ContextCompat.getColor(context, R.color.app_background)) }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(36), dp(18), dp(32))
        }
        scroll.addView(body)
        root.addView(scroll)
        loading = ProgressBar(this).apply { visibility = View.GONE }
        root.addView(loading, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))
        setContentView(root)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        load()
        if (savedInstanceState == null) handleReturn(intent)
    }

    /** Back from the gateway's receipt page (forwarded by PaymentActivity). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleReturn(intent)
    }

    private fun handleReturn(intent: Intent?) {
        val order = intent?.getStringExtra(EXTRA_RETURN_ORDER) ?: return
        intent.removeExtra(EXTRA_RETURN_ORDER)
        pageOpened = false
        pendingOrder = order
        verify(order)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_ORDER, pendingOrder)
        outState.putBoolean(STATE_PAGE_OPENED, pageOpened)
    }

    override fun onResume() {
        super.onResume()
        // Back from the payment page: ask the server whether it was paid.
        val order = pendingOrder
        if (order != null && pageOpened) {
            pageOpened = false
            verify(order)
        }
    }

    private fun load() {
        loading.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = repository.coins()
            loading.visibility = View.GONE
            when (result) {
                is DayJobOutcome.Ok -> render(result.data)
                is DayJobOutcome.Fail -> DayJobUi.toast(this@CoinWalletActivity, result.message)
            }
        }
    }

    private fun render(wallet: CoinWallet) {
        body.removeAllViews()
        // Header: plain back circle + green title, like the other inner screens.
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_arrow_back_royal)
            setColorFilter(green)
            setBackgroundResource(R.drawable.bg_plain_back_circle)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            contentDescription = Lang.t("वापस", "Back")
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        head.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
            addView(text(Lang.t("मेरे coin", "My coins"), 24f, green, bold = true))
            addView(text(Lang.t("1 दिन का काम", "1 Day Job"), 13f, grey))
        })
        body.addView(head)

        // Balance card.
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = round(green, 18)
        }
        card.addView(text(Lang.t("कुल coin", "Total coins"), 13f, Color.parseColor("#CFE3D9")))
        card.addView(text("🪙 ${wallet.balance}", 34f, Color.WHITE, bold = true))
        val split = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        split.addView(text(Lang.t("काम के लिए रुके: ${wallet.held}", "Held for work: ${wallet.held}"), 13f, Color.parseColor("#CFE3D9")), LinearLayout.LayoutParams(0, -2, 1f))
        split.addView(text(Lang.t("इस्तेमाल लायक: ${wallet.available}", "Usable: ${wallet.available}"), 13f, Color.WHITE, bold = true))
        card.addView(split)
        body.addView(card, lp(top = 18))

        // How it works, in one place.
        body.addView(text(
            Lang.t(
                "• काम डालने पर हर मज़दूर के ${wallet.companyRate} coin और काम लेने पर ${wallet.workerRate} coin रुकते हैं।\n• coin सिर्फ़ काम पूरा होने पर कटते हैं।\n• काम रद्द हुआ या मज़दूर नहीं आया तो coin नहीं कटते।\n• काम पूरा नहीं बताया तो उसी रात 11:30 बजे अपने आप कटते हैं।",
                "• Posting holds ${wallet.companyRate} coin per worker; taking a job holds ${wallet.workerRate} coin.\n• Coins are cut only when the work is done.\n• A cancelled job or a no-show cuts nothing.\n• If nobody marks it done, coins are cut at 11:30 pm that night.",
            ), 13f, grey,
        ).apply { setLineSpacing(0f, 1.25f) }, lp(top = 12))

        // Packs.
        body.addView(text(Lang.t("coin खरीदें", "Buy coins"), 18f, green, bold = true), lp(top = 20))
        if (selected == null || wallet.packs.none { it.coins == selected?.coins }) {
            selected = wallet.packs.firstOrNull { it.coins == 100 } ?: wallet.packs.firstOrNull()
        }
        val packViews = mutableListOf<Pair<CoinPack, LinearLayout>>()
        val buy = text("", 16f, Color.parseColor("#3B2A05"), bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(14))
            background = round(ContextCompat.getColor(context, R.color.royal_gold), 26)
        }
        fun refreshPacks() {
            packViews.forEach { (pack, view) ->
                view.background = round(Color.WHITE, 14, if (pack == selected) green else line, if (pack == selected) 2 else 1)
            }
            buy.text = selected?.let { Lang.t("₹${it.rupees} देकर ${it.coins} coin लें", "Pay ₹${it.rupees} for ${it.coins} coins") }.orEmpty()
        }
        wallet.packs.forEach { pack ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
                isClickable = true
                setOnClickListener { selected = pack; refreshPacks() }
            }
            row.addView(text("🪙 ${pack.coins} coin", 16f, Color.parseColor("#1F2A24"), bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            if (pack.rupees < pack.coins) {
                row.addView(text(Lang.t("₹${pack.coins - pack.rupees} बचत", "Save ₹${pack.coins - pack.rupees}"), 12f, Color.parseColor("#6B4A06")).apply {
                    setPadding(dp(8), dp(2), dp(8), dp(2)); background = round(Color.parseColor("#FFF4D6"), 10)
                }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) })
            }
            row.addView(text("₹${pack.rupees}", 16f, green, bold = true))
            packViews += pack to row
            body.addView(row, lp(top = 8))
        }
        buy.setOnClickListener { selected?.let { buy(it) } }
        body.addView(buy, lp(top = 12))
        refreshPacks()

        // History.
        body.addView(text(Lang.t("हिसाब", "History"), 18f, green, bold = true), lp(top = 24))
        if (wallet.history.isEmpty()) {
            body.addView(text(Lang.t("अभी कोई हिसाब नहीं।", "Nothing yet."), 14f, grey), lp(top = 6))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = round(Color.WHITE, 14, line, 1) }
        wallet.history.forEachIndexed { i, move ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(14), dp(12), dp(14), dp(12)) }
            val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            left.addView(text(move.text, 14f, Color.parseColor("#1F2A24")))
            left.addView(text(when(move.at) { null -> "" else -> when_(move.at) }, 12f, grey))
            row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
            val sign = if (move.change > 0) "+${move.change}" else move.change.toString()
            row.addView(text(sign, 15f, if (move.change < 0) Color.parseColor("#A32D2D") else green, bold = true))
            if (i > 0) list.addView(View(this).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(-1, 1))
            list.addView(row)
        }
        if (wallet.history.isNotEmpty()) body.addView(list, lp(top = 8))
    }

    private fun buy(pack: CoinPack) {
        loading.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = repository.coinOrder(pack.coins)
            loading.visibility = View.GONE
            when (result) {
                is DayJobOutcome.Ok -> {
                    val link = result.data.paymentLink
                    if (link.isNullOrBlank()) {
                        DayJobUi.toast(this@CoinWalletActivity, Lang.t("पेमेंट पेज नहीं खुला। फिर कोशिश करें।", "Could not open the payment page. Try again."))
                        return@launch
                    }
                    pendingOrder = result.data.orderId
                    openPage(link)
                }
                is DayJobOutcome.Fail -> DayJobUi.toast(this@CoinWalletActivity, result.message)
            }
        }
    }

    private fun openPage(url: String) {
        try {
            CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(this, Uri.parse(url))
            pageOpened = true
        } catch (e: ActivityNotFoundException) {
            DayJobUi.toast(this, Lang.t("पेमेंट के लिए ब्राउज़र नहीं मिला।", "No browser found for the payment."))
        }
    }

    /** Asks a few times: a UPI payment can take a moment to be confirmed. */
    private var verifying = false

    private fun verify(orderId: String) {
        if (verifying) return
        verifying = true
        loading.visibility = View.VISIBLE
        lifecycleScope.launch {
          try {
            repeat(4) { attempt ->
                val result = repository.coinVerify(orderId)
                if (result is DayJobOutcome.Ok && result.data.paid) {
                    loading.visibility = View.GONE
                    pendingOrder = null
                    DayJobUi.toast(this@CoinWalletActivity, Lang.t("✅ ${result.data.coins} coin जुड़ गए। अब ${result.data.balance} coin हैं।", "✅ ${result.data.coins} coins added. You now have ${result.data.balance}."))
                    setResult(RESULT_OK)
                    load()
                    return@launch
                }
                if (result is DayJobOutcome.Ok && result.data.cancelled) {
                    loading.visibility = View.GONE
                    pendingOrder = null
                    DayJobUi.toast(this@CoinWalletActivity, Lang.t("पेमेंट नहीं हुआ, coin नहीं जुड़े। अगर फिर भी पैसे कटे हैं तो coin अपने आप जुड़ जाएँगे।", "Payment not done, no coins added. If money was still taken, coins will be added automatically."))
                    return@launch
                }
                if (result is DayJobOutcome.Ok && !result.data.pending) {
                    loading.visibility = View.GONE
                    pendingOrder = null
                    DayJobUi.toast(this@CoinWalletActivity, Lang.t("पेमेंट पूरा नहीं हुआ। coin नहीं जुड़े।", "Payment not completed. No coins added."))
                    return@launch
                }
                if (attempt < 3) delay(3_000)
            }
            loading.visibility = View.GONE
            DayJobUi.toast(this@CoinWalletActivity, Lang.t("पेमेंट पक्का हो रहा है। पैसे कटे हैं तो coin थोड़ी देर में अपने आप जुड़ जाएँगे।", "Confirming the payment. If money was taken, coins will be added shortly."))
            load()
          } finally {
            verifying = false
          }
        }
    }

    private fun when_(iso: String): String = runCatching {
        OffsetDateTime.parse(iso).format(DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH))
    }.getOrDefault("")

    private fun text(value: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = sp
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun round(color: Int, radiusDp: Int, stroke: Int? = null, strokeDp: Int = 1) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) setStroke(dp(strokeDp), stroke)
    }

    private fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val STATE_ORDER = "coin_order"
        private const val STATE_PAGE_OPENED = "coin_page_opened"
        const val EXTRA_RETURN_ORDER = "coin_return_order"
        fun intent(context: Context) = Intent(context, CoinWalletActivity::class.java)
    }
}
