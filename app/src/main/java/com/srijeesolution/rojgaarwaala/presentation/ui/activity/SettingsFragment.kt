package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.srijeesolution.rojgaarwaala.BuildConfig
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.network.handler.ApiResult
import com.srijeesolution.rojgaarwaala.presentation.viewmodel.HomePageViewModel
import com.srijeesolution.rojgaarwaala.utils.HomeLocationDefaults
import com.srijeesolution.rojgaarwaala.utils.MainTabs
import com.srijeesolution.rojgaarwaala.utils.SessionExpiry
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefs
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefsConstant
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Settings tab (took Profile's place in the bottom bar). Holds the old ⋮ menu
 * items and Add Job, grouped the way the Royal design shows them.
 */
@AndroidEntryPoint
class SettingsFragment : Fragment() {

    @Inject
    lateinit var sharedPrefs: SharedPrefs

    private lateinit var homePageViewModel: HomePageViewModel
    private var nameView: TextView? = null
    private var subView: TextView? = null

    private val main get() = activity as? MainActivity

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(24))
        }
        column.addView(header())

        column.addView(group("मेरी जानकारी", listOf(
            Row("मेरी प्रोफ़ाइल", "नाम, मोबाइल, नौकरी की पसंद") { main?.selectTabFromFragment(MainTabs.PROFILE) },
            Row("रिज़्यूमे", "बनाएँ या बदलें") { open(ResumeBuilderActivity::class.java) },
        )))
        column.addView(group("मेरे काम", listOf(
            Row("काम डालें (नौकरी पोस्ट करें)", "कंपनी / दुकान के लिए") { main?.openAddJob() },
            Row("नौकरी का हाल", "मेरे आवेदन") { main?.openJobStatusScreen() },
            Row("पैसे दिए आवेदन", null) { main?.openPaidApplicationsScreen() },
            Row("जॉब अलर्ट", "नया काम आते ही ख़बर") { open(JobAlertsActivity::class.java) },
        )))
        val location = sharedPrefs.getPrefs(SharedPrefsConstant.HOME_SELECTED_LOCATION, "").orEmpty()
        val appRows = mutableListOf(
            Row("मेरी जगह बदलें", location.ifBlank { null }?.let { "अभी: $it" }) { main?.openLocationPicker() },
        )
        if (!HomeLocationDefaults.skipsDistrictFilter(location)) {
            appRows += Row("पूरे छत्तीसगढ़ के काम देखें", "जगह हटाकर सब काम") {
                main?.clearSelectedLocation()
                main?.selectTabFromFragment(MainTabs.SETTINGS)
            }
        }
        column.addView(group("ऐप", appRows))
        column.addView(group("मदद", listOf(
            Row("मदद डेस्क / शिकायत", "अपनी परेशानी लिखें") { open(HelpDeskActivity::class.java) },
            Row("ऐप शेयर करें", "दोस्तों को बताएँ") { shareApp() },
            Row("ऐप को रेटिंग दें", null) { rateApp() },
        )))
        column.addView(group(null, listOf(Row("लॉग आउट", null, danger = true) { confirmLogout() })))
        column.addView(TextView(ctx).apply {
            text = "रोज़गारवाला · वर्ज़न ${BuildConfig.VERSION_NAME}"
            gravity = Gravity.CENTER
            textSize = 12f
            setTextColor(ContextCompat.getColor(ctx, R.color.tab_unselected))
            setPadding(0, dp(12), 0, dp(80))
        })

        return ScrollView(ctx).apply {
            isFillViewport = true
            addView(column)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        homePageViewModel = ViewModelProvider(this)[HomePageViewModel::class.java]
        homePageViewModel.profileUpdateLiveData.observe(viewLifecycleOwner) { result ->
            val user = (result as? ApiResult.Success)?.data?.dataObj?.userDetails ?: return@observe
            user.name?.takeIf { it.isNotBlank() }?.let { nameView?.text = it }
            subView?.text = listOfNotNull(user.mobile?.takeIf { it.isNotBlank() }).joinToString(" · ")
                .ifBlank { getString(R.string.nav_settings) }
        }
        homePageViewModel.getProfileData()
    }

    private data class Row(val title: String, val sub: String?, val danger: Boolean = false, val onClick: () -> Unit)

    private fun header(): View {
        val ctx = requireContext()
        val gold = ContextCompat.getColor(ctx, R.color.royal_gold)
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = rounded(ContextCompat.getColor(ctx, R.color.royal_green), 22)
            isClickable = true
            setOnClickListener { main?.selectTabFromFragment(MainTabs.PROFILE) }
            addView(TextView(ctx).apply {
                text = "👤"
                textSize = 24f
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(gold) }
                layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
            })
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                nameView = TextView(ctx).apply {
                    text = "मेरी प्रोफ़ाइल"
                    textSize = 18f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                }
                subView = TextView(ctx).apply {
                    textSize = 13f
                    setTextColor(ContextCompat.getColor(ctx, R.color.nav_unselected))
                }
                addView(nameView)
                addView(subView)
            })
            addView(TextView(ctx).apply {
                text = "बदलें"
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(gold)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), gold)
                }
            })
        }
    }

    private fun group(title: String?, rows: List<Row>): View {
        val ctx = requireContext()
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, 0)
            if (title != null) {
                addView(TextView(ctx).apply {
                    text = title
                    textSize = 13f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(ctx, R.color.tab_unselected))
                    setPadding(dp(4), 0, 0, dp(6))
                })
            }
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(ContextCompat.getColor(ctx, R.color.card_bg), 18)
                setPadding(dp(14), dp(2), dp(14), dp(2))
            }
            rows.forEachIndexed { i, row -> card.addView(rowView(row, last = i == rows.lastIndex)) }
            addView(card)
        }
    }

    private fun rowView(row: Row, last: Boolean): View {
        val ctx = requireContext()
        val ink = if (row.danger) Color.parseColor("#EF5350") else ContextCompat.getColor(ctx, R.color.text_primary)
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(0, dp(10), 0, dp(10))
            isClickable = true
            isFocusable = true
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { row.onClick() }
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(ctx).apply {
                    text = row.title
                    textSize = 15f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(ink)
                })
                if (row.sub != null) {
                    addView(TextView(ctx).apply {
                        text = row.sub
                        textSize = 12f
                        setTextColor(ContextCompat.getColor(ctx, R.color.tab_unselected))
                    })
                }
            })
            addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_chevron_right_settings)
                setColorFilter(ContextCompat.getColor(ctx, R.color.tab_unselected))
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            })
        }.also { if (!last) it.setPadding(0, dp(10), 0, dp(10)) }
    }

    private fun confirmLogout() {
        AlertDialog.Builder(requireContext(), R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle("लॉग आउट करें?")
            .setMessage("दोबारा आने के लिए OTP लगेगा")
            .setPositiveButton("लॉग आउट") { _, _ -> logout() }
            .setNegativeButton("रहने दें", null)
            .show()
    }

    private fun logout() {
        val act = activity ?: return
        SessionExpiry.clearSession(act, sharedPrefs)
        startActivity(
            Intent(act, LoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        act.finish()
    }

    private fun shareApp() {
        val link = "https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "रोज़गारवाला पर पास का काम देखें: $link")
                },
                "ऐप शेयर करें",
            ),
        )
    }

    private fun rateApp() {
        val id = BuildConfig.APPLICATION_ID
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id"))
        runCatching { startActivity(market) }.onFailure {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id")))
        }
    }

    private fun open(cls: Class<*>) = startActivity(Intent(requireContext(), cls))

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        nameView = null
        subView = null
        super.onDestroyView()
    }
}
