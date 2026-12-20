package com.srijeesolution.rojgaarwaala.utils

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * App language (8c): Hindi by default, English when the user picks it in Settings.
 * Resources follow the per-app locale on their own; text built in code goes through [t].
 */
object Lang {
    const val HINDI = "hi"
    const val ENGLISH = "en"

    /** Unit tests have no Android locale store, so they read as Hindi. */
    fun current(): String =
        runCatching { AppCompatDelegate.getApplicationLocales().get(0)?.language }.getOrNull() ?: HINDI

    val isEnglish: Boolean get() = current() == ENGLISH

    /** Hindi text by default, English when the app is in English. */
    fun t(hindi: String, english: String): String = if (isEnglish) english else hindi

    /** Changes the app language; open screens are recreated by AppCompat. */
    fun set(language: String) {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language))
    }

    /**
     * First launch: Hindi, even on an English phone.
     * On Android 13+ AppCompat cannot reach the system store from Application.onCreate
     * (no activity yet), so the empty list was never filled: code-built text read Hindi
     * while XML text followed an English phone. Ask the system directly there.
     */
    fun ensureDefault(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val manager = context.getSystemService(LocaleManager::class.java) ?: return
            if (manager.applicationLocales.isEmpty) {
                manager.applicationLocales = LocaleList.forLanguageTags(HINDI)
            }
            return
        }
        if (AppCompatDelegate.getApplicationLocales().isEmpty) set(HINDI)
    }
}
