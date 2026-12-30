package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.utils.Lang

/**
 * First screen on a fresh install (after splash, before login): pick Hindi or English.
 * Shown once; later changes go through Settings.
 */
class LanguageActivity : AppCompatActivity() {

    private var choice = Lang.HINDI

    /** The language was just changed; the redrawn screen goes on to login. */
    private var leaving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_language)
        supportActionBar?.hide()
        choice = savedInstanceState?.getString(STATE_CHOICE) ?: Lang.current()

        val hindi = findViewById<View>(R.id.langHindi)
        val english = findViewById<View>(R.id.langEnglish)
        val hindiCheck = findViewById<View>(R.id.langHindiCheck)
        val englishCheck = findViewById<View>(R.id.langEnglishCheck)
        val go = findViewById<Button>(R.id.langContinue)

        fun render() {
            val isHindi = choice != Lang.ENGLISH
            hindi.isSelected = isHindi
            english.isSelected = !isHindi
            hindiCheck.visibility = if (isHindi) View.VISIBLE else View.INVISIBLE
            englishCheck.visibility = if (isHindi) View.INVISIBLE else View.VISIBLE
            go.text = if (isHindi) "आगे बढ़ें  →" else "Continue  →"
        }
        hindi.setOnClickListener { choice = Lang.HINDI; render() }
        english.setOnClickListener { choice = Lang.ENGLISH; render() }
        render()

        go.setOnClickListener {
            markChosen(this)
            if (choice == Lang.current()) {
                openLogin()
                return@setOnClickListener
            }
            // Set while this screen is still open: Android redraws it in the new language and
            // login opens from there. Set while leaving, login stayed in the old language.
            leaving = true
            Lang.set(choice)
            go.postDelayed({ if (!isFinishing && !isDestroyed) openLogin() }, 1_500)
        }
        if (savedInstanceState?.getBoolean(STATE_LEAVING) == true) openLogin()
    }

    private fun openLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_CHOICE, choice)
        outState.putBoolean(STATE_LEAVING, leaving)
    }

    companion object {
        private const val PREFS = "language_choice"
        private const val KEY_CHOSEN = "chosen"
        private const val STATE_CHOICE = "choice"
        private const val STATE_LEAVING = "leaving"

        fun isChosen(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_CHOSEN, false)

        fun markChosen(context: Context) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_CHOSEN, true).apply()
        }
    }
}
