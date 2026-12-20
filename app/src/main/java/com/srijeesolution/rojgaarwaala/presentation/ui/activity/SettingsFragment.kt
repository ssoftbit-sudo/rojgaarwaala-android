package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.srijeesolution.rojgaarwaala.BuildConfig
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.UserData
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
 * Settings tab (design 8j): green hero with the profile, then grouped cards
 * of rows with an icon, a title, a line under it and a chevron or a switch.
 */
@AndroidEntryPoint
class SettingsFragment : Fragment() {

    @Inject
    lateinit var sharedPrefs: SharedPrefs

    private lateinit var homePageViewModel: HomePageViewModel
    private var nameView: TextView? = null
    private var subView: TextView? = null
    private var avatarView: android.widget.ImageView? = null
    private var progressView: ProgressBar? = null
    private var progressText: TextView? = null
    private var resumeBadge: TextView? = null

    private val main get() = activity as? MainActivity

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val column = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        column.addView(hero())

        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
        }
        column.addView(body)

        body.addView(group(Lang.t("मेरी जानकारी", "My details"), listOf(
            Row(R.drawable.ic_royal_user, Lang.t("मेरी प्रोफ़ाइल", "My profile"), Lang.t("नाम, मोबाइल, नौकरी की पसंद", "Name, mobile, job preferences")) { main?.selectTabFromFragment(MainTabs.PROFILE) },
            Row(R.drawable.ic_royal_doc, Lang.t("रिज़्यूमे", "Resume"), Lang.t("बनाएँ या बदलें", "Make or edit"), badge = true) { open(ResumeBuilderActivity::class.java) },
        )))
        body.addView(group(Lang.t("मेरे काम", "My work"), listOf(
            Row(R.drawable.ic_royal_plus, Lang.t("काम डालें (नौकरी पोस्ट करें)", "Post a job"), Lang.t("कंपनी / दुकान के लिए", "For company / shop")) { main?.openAddJob() },
            Row(R.drawable.ic_royal_list, Lang.t("मेरे आवेदन का हाल", "Applied job status"), Lang.t("सब आवेदन और पैसे दिए आवेदन", "All and paid applications")) { main?.openJobStatusScreen() },
        )))
        val location = sharedPrefs.getPrefs(SharedPrefsConstant.HOME_SELECTED_LOCATION, "").orEmpty()
        val allState = HomeLocationDefaults.skipsDistrictFilter(location)
        body.addView(group(Lang.t("ऐप", "App"), listOf(
            Row(R.drawable.ic_royal_globe, "भाषा / Language", if (com.srijeesolution.rojgaarwaala.utils.Lang.isEnglish) "English" else "हिंदी") { chooseLanguage() },
            Row(R.drawable.ic_royal_pin, Lang.t("मेरी जगह बदलें", "Change my place"), Lang.t("अभी: ", "Now: ") + location.ifBlank { Lang.t("पूरा छत्तीसगढ़", "All Chhattisgarh") }) { main?.openLocationPicker() },
            Row(R.drawable.ic_royal_globe, Lang.t("पूरे छत्तीसगढ़ के काम देखें", "See jobs across Chhattisgarh"), Lang.t("जगह हटाकर सब काम", "All jobs, no place filter"), switchOn = allState) { on ->
                if (on) {
                    main?.clearSelectedLocation()
                    main?.selectTabFromFragment(MainTabs.SETTINGS)
                } else {
                    main?.openLocationPicker()
                }
            },
        )))
        body.addView(group(Lang.t("मदद", "Help"), listOf(
            Row(R.drawable.ic_royal_help, Lang.t("मदद डेस्क / शिकायत", "Help desk / complaint"), Lang.t("हम 24 घंटे में जवाब देंगे", "We reply within 24 hours")) { open(HelpDeskActivity::class.java) },
            Row(R.drawable.ic_royal_share, Lang.t("ऐप शेयर करें", "Share app"), Lang.t("दोस्तों को बताएँ", "Tell your friends")) { shareApp() },
            Row(R.drawable.ic_royal_star, Lang.t("ऐप को रेटिंग दें", "Rate the app"), null) { rateApp() },
        )))
        body.addView(group(null, listOf(Row(R.drawable.ic_royal_logout, Lang.t("लॉग आउट", "Log out"), null, danger = true) { confirmLogout() })))
        body.addView(TextView(ctx).apply {
            text = Lang.t("रोज़गारवाला · वर्ज़न ${BuildConfig.VERSION_NAME}", "Rojgaarwaala · version ${BuildConfig.VERSION_NAME}")
            gravity = Gravity.CENTER
            textSize = 12f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, dp(14), 0, dp(40))
        })

        return ScrollView(ctx).apply {
            isFillViewport = true
            setBackgroundColor(color(R.color.app_background))
            addView(column)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        homePageViewModel = ViewModelProvider(this)[HomePageViewModel::class.java]
        homePageViewModel.profileUpdateLiveData.observe(viewLifecycleOwner) { result ->
            val user = (result as? ApiResult.Success)?.data?.dataObj?.userDetails ?: return@observe
            bindUser(user)
        }
        homePageViewModel.getProfileData()
    }

    private fun chooseLanguage() {
        val langs = arrayOf(com.srijeesolution.rojgaarwaala.utils.Lang.HINDI, com.srijeesolution.rojgaarwaala.utils.Lang.ENGLISH)
        val current = langs.indexOf(com.srijeesolution.rojgaarwaala.utils.Lang.current()).coerceAtLeast(0)
        androidx.appcompat.app.AlertDialog.Builder(requireContext(), R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle("भाषा चुनें / Choose language")
            .setSingleChoiceItems(arrayOf("हिंदी", "English"), current) { dialog, which ->
                dialog.dismiss()
                if (which != current) com.srijeesolution.rojgaarwaala.utils.Lang.set(langs[which])
            }
            .show()
    }

    /** Resume selfie if the user has one, else the Rojgaarwaala logo. */
    private fun showAvatar() {
        val v = avatarView ?: return
        val file = com.srijeesolution.rojgaarwaala.utils.resume.ResumeStore.photoFile(requireContext())
        val photo = file.takeIf { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.path) }
        if (photo != null) v.setImageBitmap(photo) else v.setImageResource(R.drawable.rojgaarwaala_logo_round_circle)
    }

    private fun bindUser(user: UserData) {
        val name = user.name?.trim()?.takeIf { it.isNotEmpty() }
        nameView?.text = name ?: Lang.t("मेरी प्रोफ़ाइल", "My profile")
        showAvatar()
        val place = listOfNotNull(user.colony, user.district ?: user.city).filter { it.isNotBlank() }.joinToString(", ")
        subView?.text = listOfNotNull(user.mobile?.takeIf { it.isNotBlank() }, place.ifBlank { null }).joinToString(" · ")
        val percent = profilePercent(user)
        progressView?.progress = percent
        progressText?.text = Lang.t("प्रोफ़ाइल $percent% पूरी", "Profile $percent% complete")
        resumeBadge?.visibility = if (user.resumeUrl.isNullOrBlank()) View.GONE else View.VISIBLE
    }

    private data class Row(
        val icon: Int,
        val title: String,
        val sub: String?,
        val danger: Boolean = false,
        val badge: Boolean = false,
        val switchOn: Boolean? = null,
        val onAction: (Boolean) -> Unit,
    )

    private fun hero(): View {
        val ctx = requireContext()
        val gold = color(R.color.royal_gold)
        val hero = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_royal_hero)
            setPadding(dp(18), dp(14), dp(18), dp(24))
        }
        val baseTop = dp(14)
        ViewCompat.setOnApplyWindowInsetsListener(hero) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            v.setPadding(v.paddingLeft, baseTop + top, v.paddingRight, v.paddingBottom)
            insets
        }
        hero.addView(TextView(ctx).apply {
            text = Lang.t("सेटिंग्स", "More")
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        hero.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, 0)
            isClickable = true
            setOnClickListener { main?.selectTabFromFragment(MainTabs.PROFILE) }
            avatarView = android.widget.ImageView(ctx).apply {
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                setPadding(dp(3), dp(3), dp(3), dp(3))
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(gold, color(R.color.royal_gold_deep)),
                ).apply { shape = GradientDrawable.OVAL; setStroke(dp(3), 0x40FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(dp(62), dp(62))
            }
            addView(avatarView)
            showAvatar()
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                nameView = TextView(ctx).apply {
                    text = Lang.t("मेरी प्रोफ़ाइल", "My profile")
                    textSize = 19f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                }
                subView = TextView(ctx).apply {
                    textSize = 12f
                    setTextColor(0xCCFFFFFF.toInt())
                }
                progressView = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    progressDrawable = ContextCompat.getDrawable(ctx, R.drawable.bg_royal_progress)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6)).apply { topMargin = dp(8) }
                }
                progressText = TextView(ctx).apply {
                    textSize = 11f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(gold)
                    setPadding(0, dp(4), 0, 0)
                }
                addView(nameView)
                addView(subView)
                addView(progressView)
                addView(progressText)
            })
            addView(TextView(ctx).apply {
                text = Lang.t("✎ बदलें", "✎ Edit")
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(0x26FFFFFF)
                    setStroke(dp(1), 0x40FFFFFF)
                }
            })
        })
        return hero
    }

    private fun group(title: String?, rows: List<Row>): View {
        val ctx = requireContext()
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(18), 0, 0)
            if (title != null) {
                addView(TextView(ctx).apply {
                    text = title
                    textSize = 12f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(color(R.color.text_secondary))
                    setPadding(dp(4), 0, 0, dp(8))
                })
            }
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_royal_tile)
                elevation = dp(2).toFloat()
                setPadding(dp(12), dp(2), dp(12), dp(2))
            }
            rows.forEachIndexed { i, row ->
                if (i > 0) card.addView(View(ctx).apply {
                    setBackgroundColor(color(R.color.royal_line))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
                })
                card.addView(rowView(row))
            }
            addView(card)
        }
    }

    private fun rowView(row: Row): View {
        val ctx = requireContext()
        val ink = if (row.danger) color(R.color.royal_red) else color(R.color.text_primary)
        val switch = row.switchOn?.let { on ->
            SwitchCompat(ctx).apply {
                isChecked = on
                thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                trackTintList = android.content.res.ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(color(R.color.royal_green), 0xFFD5DBD8.toInt()),
                )
                setOnCheckedChangeListener { _, checked -> row.onAction(checked) }
            }
        }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(62)
            setPadding(0, dp(10), 0, dp(10))
            isClickable = true
            isFocusable = true
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { if (switch != null) switch.toggle() else row.onAction(true) }
            addView(ImageView(ctx).apply {
                setImageResource(row.icon)
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(if (row.danger) 0xFFFDECEC.toInt() else 0xFFE4F1EA.toInt())
                }
                setPadding(dp(8), dp(8), dp(8), dp(8))
                layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            })
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(8), 0)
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
                        setTextColor(color(R.color.text_secondary))
                    })
                }
            })
            if (row.badge) {
                resumeBadge = TextView(ctx).apply {
                    text = Lang.t("✓ है", "✓ Added")
                    textSize = 11f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(color(R.color.royal_green))
                    setBackgroundResource(R.drawable.bg_royal_pill_soft)
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                    visibility = View.GONE
                }
                addView(resumeBadge)
            }
            if (switch != null) {
                addView(switch)
            } else {
                addView(ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_chevron_right_settings)
                    setColorFilter(color(R.color.text_secondary))
                    layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(6) }
                })
            }
        }
    }

    /** Design 8j: white card, red logout icon, "रहने दें" and a red "लॉग आउट". */
    private fun confirmLogout() {
        val ctx = requireContext()
        val dialog = Dialog(ctx)
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(24), dp(22), dp(20))
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(24).toFloat() }
            addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_royal_logout)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFFDECEC.toInt()) }
                setPadding(dp(14), dp(14), dp(14), dp(14))
                layoutParams = LinearLayout.LayoutParams(dp(58), dp(58))
            })
            addView(TextView(ctx).apply {
                text = Lang.t("लॉग आउट करें?", "Log out?")
                textSize = 18f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(color(R.color.text_primary))
                setPadding(0, dp(14), 0, dp(4))
            })
            addView(TextView(ctx).apply {
                text = Lang.t("दोबारा आने के लिए OTP लगेगा", "You will need an OTP to come back")
                textSize = 13f
                setTextColor(color(R.color.text_secondary))
            })
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(18), 0, 0)
                addView(dialogButton(Lang.t("रहने दें", "Cancel"), filled = false) { dialog.dismiss() })
                addView(Space(ctx, dp(10)))
                addView(dialogButton(Lang.t("लॉग आउट", "Log out"), filled = true) { dialog.dismiss(); logout() })
            })
        }
        dialog.setContentView(FrameLayout(ctx).apply {
            setPadding(dp(28), 0, dp(28), 0)
            addView(box)
        })
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun dialogButton(label: String, filled: Boolean, onClick: () -> Unit) = TextView(requireContext()).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(if (filled) Color.WHITE else color(R.color.text_primary))
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            if (filled) setColor(color(R.color.royal_red)) else { setColor(Color.WHITE); setStroke(dp(1), 0xFFD5DBD8.toInt()) }
        }
        layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
        setOnClickListener { onClick() }
    }

    @Suppress("FunctionName")
    private fun Space(ctx: android.content.Context, w: Int) = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(w, 1) }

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
                    putExtra(Intent.EXTRA_TEXT, Lang.t("रोज़गारवाला पर पास का काम देखें: $link", "Find work near you on Rojgaarwaala: $link"))
                },
                Lang.t("ऐप शेयर करें", "Share app"),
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

    private fun color(res: Int) = ContextCompat.getColor(requireContext(), res)

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        nameView = null
        subView = null
        avatarView = null
        progressView = null
        progressText = null
        resumeBadge = null
        super.onDestroyView()
    }

    companion object {
        /** Name, mobile, district, address, job choice, resume: each one-sixth. */
        fun profilePercent(user: UserData): Int {
            val parts = listOf(
                user.name?.trim()?.let { it.isNotEmpty() && !it.startsWith("User_") } == true,
                !user.mobile.isNullOrBlank(),
                !(user.district ?: user.city).isNullOrBlank(),
                !(user.address ?: user.colony).isNullOrBlank(),
                !user.preferredJobCategories.isNullOrEmpty() || !user.preferredJobCategory.isNullOrBlank(),
                !user.resumeUrl.isNullOrBlank(),
            )
            return parts.count { it } * 100 / parts.size
        }
    }
}
