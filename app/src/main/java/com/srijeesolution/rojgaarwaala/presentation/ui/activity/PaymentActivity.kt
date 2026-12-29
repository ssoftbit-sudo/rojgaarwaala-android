package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.ApplicationPackInfo
import com.srijeesolution.rojgaarwaala.databinding.ItemApplicationPackBinding
import com.srijeesolution.rojgaarwaala.utils.ApplicationPackCopy
import com.srijeesolution.rojgaarwaala.databinding.ActivityPaymentBinding
import com.srijeesolution.rojgaarwaala.presentation.viewmodel.PaymentViewModel
import com.srijeesolution.rojgaarwaala.presentation.viewmodel.PaymentViewModel.PaymentState
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * Chooses and pays for an application pack, for one job application or on its own.
 *
 * Checkout happens on the gateway's own page inside a Custom Tab, so no card
 * data passes through this app. The tab is closed for the customer as soon as
 * the server sees the payment; otherwise they come back by the receipt page's
 * deep link or by dismissing the tab, and the server is asked what happened.
 */
@AndroidEntryPoint
class PaymentActivity : AppCompatActivity() {

  private lateinit var binding: ActivityPaymentBinding
  private val viewModel: PaymentViewModel by viewModels()

  private var applicationId: Int = 0
  private var jobTitle: String? = null

  /** Buying a pack with no job application waiting. */
  private var packOnly = false
  private var packInfo: ApplicationPackInfo? = null
  private var chosenPackId: Int = 0

  private val canVerify get() = applicationId > 0 || (packOnly && !viewModel.currentOrderId.isNullOrBlank())

  /** Guards against re-opening the tab when the activity is recreated. */
  private var paymentPageOpened = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (forwardCoinReturn(intent)) {
      finish()
      return
    }
    binding = ActivityPaymentBinding.inflate(layoutInflater)
    setContentView(binding.root)

    applicationId = intent.getStringExtra(EXTRA_APPLICATION_ID)?.toIntOrNull()
      ?: intent.data?.getQueryParameter("application_id")?.toIntOrNull()
      ?: savedInstanceState?.getInt(STATE_APPLICATION_ID, 0)
      ?: 0
    jobTitle = intent.getStringExtra(EXTRA_JOB_TITLE) ?: savedInstanceState?.getString(STATE_JOB_TITLE)
    packOnly = applicationId <= 0 && (isPackOnly(intent) || savedInstanceState?.getBoolean(STATE_PACK_ONLY) == true)
    chosenPackId = savedInstanceState?.getInt(STATE_PACK_ID, 0) ?: 0
    paymentPageOpened = savedInstanceState?.getBoolean(STATE_PAGE_OPENED) ?: false

    binding.noGuaranteeText.text = ApplicationPackCopy.noGuarantee()
    binding.backButton.setOnClickListener { finish() }
    binding.payButton.setOnClickListener { startPayment() }

    observeViewModel()
    viewModel.loadPacks()
    handleReturn(intent)

    // Collected while stopped too: that is exactly when the tab is on top.
    lifecycleScope.launch {
      viewModel.paidWhileAway.collect { closePaymentPage() }
    }
  }

  override fun onStart() {
    super.onStart()
    viewModel.stopAwayPolling()
  }

  override fun onStop() {
    super.onStop()
    if (paymentPageOpened && (applicationId > 0 || packOnly)) {
      viewModel.startAwayPolling(applicationId)
    }
  }

  override fun onSaveInstanceState(outState: Bundle) {
    super.onSaveInstanceState(outState)
    outState.putInt(STATE_APPLICATION_ID, applicationId)
    outState.putBoolean(STATE_PAGE_OPENED, paymentPageOpened)
    outState.putBoolean(STATE_PACK_ONLY, packOnly)
    outState.putInt(STATE_PACK_ID, chosenPackId)
    outState.putString(STATE_JOB_TITLE, jobTitle)
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    if (forwardCoinReturn(intent)) return
    setIntent(intent)

    // singleTask: a fresh launch from Apply arrives here when the screen exists.
    if (intent.hasExtra(EXTRA_APPLICATION_ID) || intent.hasExtra(EXTRA_PACK_ONLY)) {
      applicationId = 0
      packOnly = isPackOnly(intent)
      jobTitle = intent.getStringExtra(EXTRA_JOB_TITLE)
      viewModel.reset()
      viewModel.loadPacks()
    }
    (intent.getStringExtra(EXTRA_APPLICATION_ID)?.toIntOrNull()
      ?: intent.data?.getQueryParameter("application_id")?.toIntOrNull())
      ?.let { applicationId = it }

    // Arrived back from the gateway's receipt page. The status in the deep link
    // is only a hint — the server is the one that decides.
    handleReturn(intent)
  }

  /**
   * The gateway sends every payment back to rojgaarwaala://payment. Coin packs
   * (order ids starting with COIN) belong to the coin wallet, not this screen.
   */
  private fun forwardCoinReturn(intent: Intent?): Boolean {
    val data = intent?.data ?: return false
    if (data.scheme != RETURN_SCHEME) return false
    val orderId = data.getQueryParameter("order_id") ?: return false
    if (!orderId.startsWith("COIN")) return false
    startActivity(
      Intent(this, com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob.CoinWalletActivity::class.java)
        .putExtra(com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob.CoinWalletActivity.EXTRA_RETURN_ORDER, orderId)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    )
    return true
  }

  private fun handleReturn(intent: Intent?) {
    if (intent?.data?.scheme != RETURN_SCHEME) return
    viewModel.rememberOrderId(intent.data?.getQueryParameter("order_id"))
    if (canVerify) {
      paymentPageOpened = false
      viewModel.verifyPayment(applicationId)
    }
  }

  /**
   * Brings this screen back over the Custom Tab. The tab sits above us in the
   * same task, so CLEAR_TOP finishes it — the customer does not have to tap ✕.
   */
  private fun closePaymentPage() {
    paymentPageOpened = false
    try {
      startActivity(
        Intent(this, PaymentActivity::class.java)
          .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
      )
    } catch (e: RuntimeException) {
      // Some Android versions refuse to launch from behind another app's
      // screen. The state is already Paid, so closing the tab still lands on
      // the success path.
    }
  }

  override fun onResume() {
    super.onResume()

    // The customer swiped the Custom Tab away instead of being redirected.
    // Check anyway: they may well have paid before closing it.
    if (paymentPageOpened && viewModel.awaitingGatewayResult && canVerify) {
      paymentPageOpened = false
      viewModel.verifyPayment(applicationId)
    }
  }

  private fun startPayment() {
    if (applicationId <= 0 && !packOnly) {
      Toast.makeText(this, Lang.t("आवेदन नहीं मिला। फिर से आवेदन करें।", "Application not found. Please apply again."), Toast.LENGTH_LONG).show()
      return
    }

    val info = packInfo
    if (info == null) {
      viewModel.loadPacks()
      return
    }
    viewModel.startPayment(applicationId, if (usesOwn(info)) null else chosenPackId)
  }

  private fun isPackOnly(intent: Intent?): Boolean = intent?.getBooleanExtra(EXTRA_PACK_ONLY, false) == true ||
    intent?.data?.getQueryParameter("order_id")?.startsWith("PACK") == true

  /** Applications are left, so this job application needs no payment. */
  private fun usesOwn(info: ApplicationPackInfo) = !packOnly && (info.balance ?: 0) > 0

  private fun renderPacks(info: ApplicationPackInfo?) {
    packInfo = info
    binding.packLoading.visibility = View.GONE
    binding.packList.removeAllViews()
    if (info == null) {
      showHint(Lang.t("पैक नहीं खुले। इंटरनेट देखें।", "Packs did not load. Check your internet."))
      renderIdleButton()
      return
    }
    val balance = info.balance ?: 0
    ApplicationPackCopy.lastBalance = balance
    val own = usesOwn(info)
    binding.packTitle.text = if (own) Lang.t("आवेदन भेजें", "Send application") else Lang.t("आवेदन पैक चुनें", "Choose a pack")
    binding.packSub.text = when {
      own -> Lang.t("आपके पास $balance आवेदन हैं। इस नौकरी में 1 लगेगा, ${balance - 1} बचेंगे।", "You have $balance applications. This job uses 1, leaving ${balance - 1}.")
      packOnly -> Lang.t("अभी $balance आवेदन बाकी हैं।", "You have $balance applications left.")
      else -> Lang.t("पैसे देते ही 1 आवेदन इसी नौकरी में लगेगा, बाकी अगली नौकरियों के लिए बचेंगे।", "1 application goes to this job as soon as you pay; keep the rest for other jobs.")
    }
    val packs = info.packs.orEmpty()
    if (packs.none { it.id == chosenPackId }) chosenPackId = packs.firstOrNull()?.id ?: 0
    if (!own) packs.forEach { pack ->
      val card = ItemApplicationPackBinding.inflate(layoutInflater, binding.packList, false)
      card.packCount.text = ApplicationPackCopy.title(pack)
      card.packEach.text = ApplicationPackCopy.each(pack)
      card.packPrice.text = "₹${pack.rupees}"
      val saving = ApplicationPackCopy.saving(pack, packs)
      card.packSaving.visibility = if (saving == null) View.GONE else View.VISIBLE
      card.packSaving.text = Lang.t("$saving% सस्ता", "$saving% cheaper")
      card.root.isSelected = pack.id == chosenPackId
      card.root.setBackgroundResource(if (pack.id == chosenPackId) R.drawable.bg_pack_chosen else R.drawable.bg_royal_tile)
      card.root.setOnClickListener {
        if (!binding.payButton.isEnabled) return@setOnClickListener
        chosenPackId = pack.id
        renderPacks(info)
      }
      binding.packList.addView(card.root)
    }
    renderIdleButton()
  }

  /** The button's words while nothing is being paid; a running payment keeps its own. */
  private fun renderIdleButton() {
    when (viewModel.state.value) {
      null, is PaymentState.Idle, is PaymentState.NotPaid, is PaymentState.Error -> Unit
      else -> return
    }
    val info = packInfo
    val price = info?.packs?.firstOrNull { it.id == chosenPackId }?.rupees
    val label = when {
      info == null -> Lang.t("फिर कोशिश करें", "Try again")
      usesOwn(info) -> Lang.t("हाँ, आवेदन भेजें", "Yes, send application")
      price == null -> Lang.t("अभी कोई पैक नहीं", "No packs right now")
      packOnly -> Lang.t("₹$price दें", "Pay ₹$price")
      else -> Lang.t("₹$price दें और आवेदन भेजें", "Pay ₹$price and apply")
    }
    setPayButton(enabled = info == null || usesOwn(info) || price != null, label = label)
  }

  private fun observeViewModel() {
    viewModel.packs.observe(this) { renderPacks(it) }
    viewModel.state.observe(this) { state ->
      when (state) {
        is PaymentState.Idle -> {
          if (binding.packLoading.visibility == View.VISIBLE) setPayButton(enabled = false, label = Lang.t("रुकें…", "Wait…")) else renderIdleButton()
        }

        is PaymentState.Preparing -> {
          setPayButton(enabled = false, label = Lang.t("तैयार हो रहा है…", "Preparing…"))
          showHint(null)
        }

        is PaymentState.OpenPaymentPage -> {
          setPayButton(enabled = false, label = Lang.t("पेमेंट पेज खुल रहा है…", "Opening payment page…"))
          openPaymentPage(state.url)
        }

        is PaymentState.AwaitingResult -> {
          setPayButton(enabled = false, label = Lang.t("पेमेंट का इंतज़ार…", "Waiting for payment…"))
        }

        is PaymentState.Verifying -> {
          setPayButton(enabled = false, label = Lang.t("पेमेंट पक्का हो रहा है…", "Confirming payment…"))
          showHint(Lang.t("पेमेंट पक्का हो रहा है। ऐप बंद न करें।", "Confirming your payment. Please do not close the app."))
        }

        is PaymentState.Paid -> {
          setPayButton(enabled = false, label = Lang.t("पेमेंट हो गया ✓", "Payment successful ✓"))
          openStatusScreen()
        }

        is PaymentState.NotPaid -> {
          setPayButton(enabled = true, label = Lang.t("फिर कोशिश करें", "Try again"))
          showHint(
            state.reason
              ?: Lang.t("पेमेंट पक्का नहीं हुआ। पैसे कटे हों तो अपने-आप पक्का होगा या 3 दिन में वापस आएँगे। दोबारा देने से पहले नौकरी का हाल देखें।", "Payment was not confirmed. If money was debited it will be confirmed or refunded within 3 days. Check Job status before paying again."),
          )
        }

        is PaymentState.Confirming -> {
          setPayButton(enabled = false, label = Lang.t("पक्का हो रहा है…", "Confirming…"))
          showHint(state.message)
        }

        is PaymentState.Error -> {
          setPayButton(enabled = true, label = Lang.t("फिर कोशिश करें", "Try again"))
          showHint(state.message)
        }
      }
    }
  }

  private fun openPaymentPage(url: String) {
    if (paymentPageOpened) return

    val intent = CustomTabsIntent.Builder()
      .setShowTitle(true)
      .setUrlBarHidingEnabled(false)
      .setDefaultColorSchemeParams(
        CustomTabColorSchemeParams.Builder()
          .setToolbarColor(ContextCompat.getColor(this, R.color.app_background))
          .build(),
      )
      .build()

    try {
      intent.launchUrl(this, Uri.parse(url))
      paymentPageOpened = true
      viewModel.onPaymentPageLaunched()
    } catch (e: ActivityNotFoundException) {
      viewModel.onPaymentPageDismissed()
      Toast.makeText(
        this,
        Lang.t("पेमेंट के लिए ब्राउज़र नहीं मिला।", "No browser found to complete the payment."),
        Toast.LENGTH_LONG,
      ).show()
    }
  }

  private fun setPayButton(enabled: Boolean, label: String) {
    binding.payButton.isEnabled = enabled
    binding.payButton.isClickable = enabled
    binding.payButton.alpha = if (enabled) 1f else 0.6f
    binding.payButton.text = label
  }

  private fun showHint(message: String?) {
    binding.paymentModeHint.text = message.orEmpty()
    binding.paymentModeHint.visibility = if (message.isNullOrBlank()) View.GONE else View.VISIBLE
  }

  private fun openStatusScreen() {
    startActivity(ApplySuccessActivity.intent(this, applicationId, jobTitle, viewModel.applicationsLeft))
    finish()
  }

  companion object {
    const val EXTRA_APPLICATION_ID = "application_id"
    const val EXTRA_JOB_TITLE = "job_title"
    const val EXTRA_PACK_ONLY = "pack_only"

    private const val RETURN_SCHEME = "rojgaarwaala"
    private const val STATE_APPLICATION_ID = "application_id"
    private const val STATE_PACK_ONLY = "pack_only"
    private const val STATE_PACK_ID = "pack_id"
    private const val STATE_JOB_TITLE = "job_title"
    private const val STATE_PAGE_OPENED = "payment_page_opened"
  }
}
