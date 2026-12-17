package com.srijeesolution.rojgaarwaala.utils

import com.srijeesolution.rojgaarwaala.data.remote.model.ReelItem
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Words and colours shown on a reel. Plain Hindi, as the app uses. */
object ReelText {

    fun badge(item: ReelItem): String = when {
        item.isStory -> Lang.t("📢 स्टोरी", "📢 Story")
        item.isNew -> Lang.t("🆕 नया", "🆕 New")
        !item.categoryName.isNullOrBlank() -> "📂 ${item.categoryName}"
        else -> Lang.t("📂 नौकरी", "📂 Job")
    }

    fun badgeColor(item: ReelItem): Int = when {
        item.isStory -> 0xCC000000.toInt()
        item.isNew -> 0xFFD32F2F.toInt()
        else -> 0xFF0F4D3A.toInt()
    }

    /** "10 मिनट पहले", "2 घंटे पहले", "3 दिन पहले". Server time is IST. */
    fun ago(at: String?, now: Long = System.currentTimeMillis()): String {
        val time = parse(at) ?: return ""
        val minutes = ((now - time) / 60_000).coerceAtLeast(0)
        return when {
            minutes < 1 -> Lang.t("अभी", "just now")
            minutes < 60 -> Lang.t("$minutes मिनट पहले", "$minutes min ago")
            minutes < 24 * 60 -> Lang.t("${minutes / 60} घंटे पहले", "${minutes / 60} h ago")
            else -> Lang.t("${minutes / (24 * 60)} दिन पहले", "${minutes / (24 * 60)} days ago")
        }
    }

    fun shareText(item: ReelItem): String {
        val link = "https://play.google.com/store/apps/details?id=com.srijeesolution.rojgaarwaala"
        val title = item.title?.takeIf { it.isNotBlank() } ?: Lang.t("रोज़गारवाला", "Rojgaarwaala")
        return Lang.t("$title\nरोज़गारवाला ऐप पर देखें: $link", "$title\nSee it on the Rojgaarwaala app: $link")
    }

    fun parse(at: String?): Long? {
        if (at.isNullOrBlank()) return null
        if (at.length >= 19 && at[10] == 'T') {
            // ISO time from the API, e.g. 2026-12-17T04:30:00.000000Z (UTC).
            return runCatching {
                SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone(if (at.endsWith("Z")) "UTC" else "Asia/Kolkata")
                }.parse(at.substring(0, 19))?.time
            }.getOrNull()
        }
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }.parse(at)?.time
        }.getOrNull()
    }
}
