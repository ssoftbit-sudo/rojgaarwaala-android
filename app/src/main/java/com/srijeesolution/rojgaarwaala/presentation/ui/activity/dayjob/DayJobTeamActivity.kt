package com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.DayJobTeamData
import com.srijeesolution.rojgaarwaala.data.remote.model.DayJobTeamMember
import com.srijeesolution.rojgaarwaala.data.repository.DayJobOutcome
import com.srijeesolution.rojgaarwaala.data.repository.DayJobRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The gang leader's team. A leader adds people by mobile number (they say yes in
 * their own app) and sees who is free today; a member sees their team and can
 * leave; anyone else can start a team or answer an invite.
 */
@AndroidEntryPoint
class DayJobTeamActivity : AppCompatActivity() {

    @Inject lateinit var repository: DayJobRepository

    private lateinit var content: LinearLayout
    private lateinit var loading: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildScreen())
        load()
    }

    private fun buildScreen(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.app_background))
        }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56))
            addView(ImageButton(context).apply {
                id = R.id.teamBack
                setImageResource(R.drawable.ic_arrow_back_royal)
                setBackgroundResource(android.R.color.transparent)
                contentDescription = Lang.t("पीछे", "Back")
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                setOnClickListener { finish() }
            })
            addView(text(Lang.t("मेरी टीम", "My team"), 19f, R.color.text_primary, bold = true).apply { setPadding(dp(12), 0, 0, 0) })
        })
        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(24))
        }
        frame.addView(ScrollView(this).apply { addView(content) })
        loading = ProgressBar(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER)
            visibility = View.GONE
        }
        frame.addView(loading)
        root.addView(frame)
        return root
    }

    private fun load() {
        loading.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = repository.team()
            loading.visibility = View.GONE
            when (result) {
                is DayJobOutcome.Ok -> render(result.data)
                is DayJobOutcome.Fail -> { DayJobUi.toast(this@DayJobTeamActivity, result.message); finish() }
            }
        }
    }

    private fun render(data: DayJobTeamData) {
        content.removeAllViews()
        data.invites.forEach { invite ->
            content.addView(card().apply {
                addView(text("${invite.leaderName ?: "एक लीडर"} आपको अपनी टीम \"${invite.teamName.orEmpty()}\" में बुला रहे हैं।", 15f, R.color.text_primary))
                addView(text(Lang.t("टीम में रहने पर लीडर आपके लिए काम पक्का कर सकते हैं। न जा सकें तो आप मना कर सकते हैं।", "In a team, the leader can confirm work for you. You can say no if you cannot go."), 13f, R.color.search_hint).apply { setPadding(0, dp(6), 0, dp(10)) })
                addView(button(Lang.t("हाँ, टीम में जुड़ें", "Yes, join team"), 2) { act { repository.respondInvite(invite.id, true) } })
                addView(button(Lang.t("नहीं", "No"), 1) { act { repository.respondInvite(invite.id, false) } })
            })
        }

        val team = data.team
        when (data.role) {
            "leader" -> renderLeader(data)
            "member" -> {
                content.addView(text(team!!.name, 20f, R.color.text_primary, bold = true))
                content.addView(text(Lang.t("लीडर: ${team.leader.name.orEmpty()} · ${team.people} लोग", "Leader: ${team.leader.name.orEmpty()} · ${team.people} people"), 14f, R.color.search_hint).apply { setPadding(0, dp(4), 0, dp(12)) })
                content.addView(note(Lang.t("लीडर आपके लिए काम पक्का करेंगे तो आपको ख़बर आएगी। न जा सकें तो उस काम में 'नहीं जा सकता' दबाएँ।", "You will be told when the leader confirms work for you. If you cannot go, tap 'Cannot go' on that job.")))
                content.addView(button(Lang.t("लीडर को Call करें", "Call leader"), 2) { DayJobUi.call(this, team.leader.mobile) })
                team.members.filter { it.status == "active" }.forEach { content.addView(memberRow(it, forLeader = false)) }
                content.addView(button(Lang.t("टीम छोड़ें", "Leave team"), 1) {
                    ask(Lang.t("टीम छोड़ें?", "Leave team?"), Lang.t("लीडर को ख़बर जाएगी।", "The leader will be told."), Lang.t("हाँ, छोड़ें", "Yes, leave")) { act { repository.leaveTeam() } }
                })
            }
            else -> {
                content.addView(text(Lang.t("टीम बनाएँ", "Make a team"), 20f, R.color.text_primary, bold = true).apply { setPadding(0, dp(8), 0, dp(6)) })
                content.addView(note(Lang.t("आप ठेकेदार या मुखिया हैं? अपने लोगों की टीम बनाइए (आप समेत ${data.maxPeople} लोग तक)। फिर एक बार में सबके लिए काम पक्का कर सकेंगे, और कंपनी सिर्फ़ आपको Call करेगी।", "Are you a contractor or leader? Make a team of your people (up to ${data.maxPeople} including you). Then you can confirm work for everyone at once, and the company calls only you.")))
                content.addView(button(Lang.t("नई टीम बनाएँ", "Create new team"), 0) {
                    askText(Lang.t("टीम का नाम", "Team name"), Lang.t("जैसे: रमेश की टीम", "e.g. Ramesh's team"), InputType.TYPE_CLASS_TEXT) { act { repository.createTeam(it) } }
                })
            }
        }
    }

    private fun renderLeader(data: DayJobTeamData) {
        val team = data.team!!
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(text(team.name, 20f, R.color.text_primary, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(text(Lang.t("नाम बदलें", "Rename"), 14f, R.color.brand_color_yellow, bold = true).apply {
                setPadding(dp(8), dp(8), 0, dp(8))
                setOnClickListener {
                    askText(Lang.t("टीम का नया नाम", "New team name"), team.name, InputType.TYPE_CLASS_TEXT) { act { repository.renameTeam(it) } }
                }
            })
        })
        val free = team.members.count { it.free }
        content.addView(text(Lang.t("${team.people}/${data.maxPeople} लोग · आज $free खाली", "${team.people}/${data.maxPeople} people · $free free today"), 14f, R.color.search_hint).apply { setPadding(0, dp(2), 0, dp(12)) })
        if (team.people + team.members.count { it.status == "invited" } < data.maxPeople) {
            content.addView(button(Lang.t("+ आदमी जोड़ें (मोबाइल नंबर से)", "+ Add person (by mobile number)"), 0) {
                askText(Lang.t("मोबाइल नंबर", "Mobile number"), Lang.t("10 अंकों का नंबर", "10-digit number"), InputType.TYPE_CLASS_PHONE) { act { repository.invite(it) } }
            })
            content.addView(note(Lang.t("जिसे जोड़ना है उसके फ़ोन में यह app होना चाहिए। उसके हाँ करते ही वह टीम में आ जाएगा।", "The person must have this app. They join as soon as they say yes.")))
        } else {
            content.addView(note(Lang.t("टीम में ${data.maxPeople} लोग हो गए, और नहीं जुड़ सकते।", "The team has ${data.maxPeople} people; no more can join.")))
        }
        if (team.members.isEmpty()) content.addView(note(Lang.t("अभी टीम में कोई नहीं।", "No one in the team yet.")))
        team.members.sortedWith(compareBy({ it.status != "active" }, { !it.free })).forEach { content.addView(memberRow(it, forLeader = true)) }
        content.addView(button(Lang.t("टीम बंद करें", "Close team"), 1) {
            ask(Lang.t("टीम बंद करें?", "Close team?"), Lang.t("सबको ख़बर जाएगी। पहले से पक्के काम वैसे ही रहेंगे।", "Everyone will be told. Already confirmed jobs stay as they are."), Lang.t("हाँ, बंद करें", "Yes, close")) { act { repository.disbandTeam() } }
        })
    }

    private fun memberRow(m: DayJobTeamMember, forLeader: Boolean): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundResource(R.drawable.bg_day_job_pill)
        setPadding(dp(12), dp(10), dp(8), dp(10))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(8) }
        // Green dot: free for work today.
        addView(View(context).apply {
            setBackgroundResource(R.drawable.bg_day_job_pill)
            backgroundTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(context,
                if (m.free) R.color.day_job_green else R.color.search_hint))
            layoutParams = LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(10) }
        })
        val state = when {
            m.status == "invited" -> Lang.t("हाँ का इंतज़ार", "Waiting for yes")
            m.bookedToday -> Lang.t("आज काम पर", "At work today")
            m.free -> Lang.t("आज खाली", "Free today")
            else -> Lang.t("आज काम नहीं", "No work today")
        }
        addView(text("${m.name ?: "मज़दूर"}\n${(m.trades.joinToString(", ").ifBlank { "—" })} · $state", 14f, R.color.text_primary).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (forLeader) {
            addView(text(Lang.t("हटाएँ", "Remove"), 14f, R.color.new_tag_red).apply {
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setOnClickListener {
                    ask("${m.name ?: "इन्हें"} टीम से हटाएँ?", Lang.t("उन्हें ख़बर जाएगी।", "They will be told."), Lang.t("हाँ, हटाएँ", "Yes, remove")) { act { repository.removeMember(m.id) } }
                }
            })
            if (m.status == "active") addView(text("Call", 14f, R.color.day_job_on_green, bold = true).apply {
                setBackgroundResource(R.drawable.bg_day_job_green_button)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                setOnClickListener { DayJobUi.call(context, m.mobile) }
            })
        }
    }

    // ------------------------------------------------------------ helpers

    private fun act(block: suspend () -> DayJobOutcome<DayJobTeamData>) {
        loading.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = block()
            loading.visibility = View.GONE
            when (result) {
                is DayJobOutcome.Ok -> { DayJobUi.toast(this@DayJobTeamActivity, result.message); load() }
                is DayJobOutcome.Fail -> DayJobUi.toast(this@DayJobTeamActivity, result.message)
            }
        }
    }

    private fun ask(title: String, message: String, yes: String, onYes: () -> Unit) {
        AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(title).setMessage(message)
            .setPositiveButton(yes) { _, _ -> onYes() }
            .setNegativeButton(Lang.t("नहीं", "No"), null)
            .show()
    }

    private fun askText(title: String, hint: String, type: Int, onOk: (String) -> Unit) {
        val input = EditText(this).apply {
            DayJobUi.readable(this)
            this.hint = hint
            inputType = type
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(context, R.color.search_hint))
        }
        val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
        AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(title).setView(box)
            .setPositiveButton("OK") { _, _ -> input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onOk) }
            .setNegativeButton(Lang.t("रहने दें", "Cancel"), null)
            .show()
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.bg_royal_tile)
        setPadding(dp(14), dp(14), dp(14), dp(6))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(14) }
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(ContextCompat.getColor(context, color))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun note(value: String) = text(value, 14f, R.color.search_hint).apply { setPadding(0, 0, 0, dp(12)) }

    private fun button(label: String, style: Int, onClick: () -> Unit) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = 16f
        setTypeface(typeface, Typeface.BOLD)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)).apply { bottomMargin = dp(10) }
        when (style) {
            0 -> { setBackgroundResource(R.drawable.bg_brand_button); setTextColor(ContextCompat.getColor(context, R.color.on_brand)) }
            1 -> { setBackgroundResource(R.drawable.bg_free_job_map_button); setTextColor(ContextCompat.getColor(context, R.color.brand_color_yellow)) }
            else -> { setBackgroundResource(R.drawable.bg_day_job_green_button); setTextColor(ContextCompat.getColor(context, R.color.day_job_on_green)) }
        }
        setOnClickListener { onClick() }
    }

    private fun dp(v: Int) = DayJobUi.dp(this, v)
}
