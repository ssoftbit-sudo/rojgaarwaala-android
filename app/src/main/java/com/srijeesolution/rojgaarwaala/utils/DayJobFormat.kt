package com.srijeesolution.rojgaarwaala.utils

import com.srijeesolution.rojgaarwaala.data.remote.model.DayJob
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.util.Locale

/**
 * Words for 1 Day Job screens, in plain everyday Hindi: many workers and thekedars
 * do not read English. Pure, so JVM tests cover it.
 */
object DayJobFormat {

    private val months = listOf(Lang.t("जनवरी", "January"), Lang.t("फ़रवरी", "February"), Lang.t("मार्च", "March"), Lang.t("अप्रैल", "April"), Lang.t("मई", "May"), Lang.t("जून", "June"), Lang.t("जुलाई", "July"), Lang.t("अगस्त", "August"), Lang.t("सितंबर", "September"), Lang.t("अक्टूबर", "October"), Lang.t("नवंबर", "November"), Lang.t("दिसंबर", "December"))

    /** "15 अगस्त" */
    fun dayMonth(date: LocalDate): String = "${date.dayOfMonth} ${months[date.monthValue - 1]}"

    /** "सुबह 8:00", "दोपहर 2:30", "शाम 5:00", "रात 9:00". */
    fun clock(time: LocalTime): String {
        val part = when (time.hour) {
            in 4..11 -> "सुबह"
            in 12..15 -> "दोपहर"
            in 16..18 -> "शाम"
            else -> "रात"
        }
        val h = if (time.hour % 12 == 0) 12 else time.hour % 12
        return "$part $h:%02d".format(time.minute)
    }

    /** "आज, सुबह 8:00", "कल, दोपहर 2:30" या "28 अक्टूबर, सुबह 8:00". */
    fun whenText(workDate: String, startTime: String, today: LocalDate = LocalDate.now()): String {
        val date = runCatching { LocalDate.parse(workDate) }.getOrNull() ?: return "$workDate $startTime"
        val time = runCatching { LocalTime.parse(startTime.take(5)) }.getOrNull()
        val day = when (date) {
            today -> Lang.t("आज", "Today")
            today.plusDays(1) -> Lang.t("कल", "Tomorrow")
            else -> dayMonth(date)
        }
        return if (time == null) day else "$day, ${clock(time)}"
    }

    fun wageText(wage: Int): String = Lang.t("₹$wage/दिन", "₹$wage/day")

    /** The job's pay as the server words it: one wage, or each trade's own. */
    fun wageText(job: com.srijeesolution.rojgaarwaala.data.remote.model.DayJob): String = job.wageText ?: wageText(job.wagePerDay)

    fun distanceText(km: Double?): String = when {
        km == null -> ""
        km < 1 -> Lang.t("${(km * 1000).toInt()} मीटर दूर", "${(km * 1000).toInt()} m away")
        else -> String.format(Locale.ENGLISH, Lang.t("%.1f km दूर", "%.1f km away"), km)
    }

    /** "मिस्त्री 1, हेल्पर 2" */
    fun slotsText(job: DayJob): String = job.slots.joinToString(", ") { "${it.label} ${it.needed}" }

    /** "3 में से 2 जगह खाली" for a worker; "1/3 आ रहे हैं" for the company. */
    fun seatsLeftText(job: DayJob): String {
        val left = (job.neededTotal - job.filledTotal).coerceAtLeast(0)
        return if (left == 0) Lang.t("सब जगह भर गईं", "All places filled") else Lang.t("${job.neededTotal} में से $left जगह खाली", "$left of ${job.neededTotal} places open")
    }

    /** The short card a worker sees in the list: label to value, in this order. */
    fun cardFacts(job: DayJob): List<Pair<String, String>> = listOf(
        Lang.t("👷 काम", "👷 Work") to job.slots.joinToString(", ") { it.label },
        Lang.t("💰 रोज़ी", "💰 Daily wage") to wageText(job),
        Lang.t("🪑 खाली जगह", "🪑 Open places") to (job.neededTotal - job.filledTotal).coerceAtLeast(0).toString(),
        Lang.t("📍 आपसे दूरी", "📍 Distance") to distanceText(job.distanceKm).removeSuffix(" दूर"),
        Lang.t("🏢 कंपनी", "🏢 Company") to job.company.name,
    ).filter { it.second.isNotBlank() }

    /** The full Job Card on the detail screen. */
    fun jobCardFacts(job: DayJob): List<Pair<String, String>> = listOf(
        Lang.t("🛠️ काम", "🛠️ Work") to job.title,
        Lang.t("👷 किसकी ज़रूरत", "👷 Needed") to slotsText(job),
        Lang.t("💰 रोज़ी", "💰 Daily wage") to wageText(job),
        Lang.t("🪑 खाली जगह", "🪑 Open places") to seatsLeftText(job),
        Lang.t("📅 कब", "📅 When") to whenText(job.workDate, job.startTime),
        Lang.t("⏱️ कितने घंटे", "⏱️ Hours") to Lang.t("${job.hours} घंटे", "${job.hours} hours"),
        Lang.t("📍 कहाँ", "📍 Where") to listOfNotNull(job.place.ifBlank { null }, job.district).joinToString(", "),
        Lang.t("🚶 आपसे दूरी", "🚶 Distance from you") to distanceText(job.distanceKm).removeSuffix(" दूर"),
        Lang.t("🏢 कंपनी", "🏢 Company") to job.company.name,
    ).filter { it.second.isNotBlank() }

    /** What the "सुनें" button says: the card as plain sentences, without the icons. */
    fun spokenCard(job: DayJob, facts: List<Pair<String, String>>): String = forSpeech(job,
        facts.joinToString("। ") { (label, value) ->
            label.substringAfter(' ') + ": " + value.replace("₹", "").replace("/दिन", " रुपये रोज़")
        } + "।" + (job.description?.takeIf { it.isNotBlank() }?.let { " काम के बारे में: $it।" } ?: ""))

    /** Swaps the job's English words for the Devanagari the server wrote, longest first. */
    fun forSpeech(job: DayJob, text: String): String =
        job.speechHi.orEmpty().entries.sortedByDescending { it.key.length }
            .fold(text) { acc, (en, hi) -> acc.replace(en, hi) }

    fun comingText(job: DayJob): String = Lang.t("${job.filledTotal}/${job.neededTotal} आ रहे हैं", "${job.filledTotal}/${job.neededTotal} coming")

    fun statusText(status: String): String = when (status) {
        "in_review" -> Lang.t("जाँच बाकी", "In review")
        "open" -> Lang.t("खुला है", "Open")
        "full" -> Lang.t("सब मिल गए", "All filled")
        "closed" -> Lang.t("बुकिंग बंद (लोग आ रहे)", "Booking closed (workers coming)")
        "cancelled" -> Lang.t("रद्द", "Cancelled")
        "expired" -> Lang.t("कोई नहीं आया", "No one came")
        "completed" -> Lang.t("पूरा हुआ", "Completed")
        else -> status
    }

    /** "2 घंटे 10 मिनट में बंद", "25 मिनट में बंद", या "बंद" once accepting has ended. */
    fun closesInText(acceptClosesAt: String?, now: OffsetDateTime = OffsetDateTime.now()): String {
        val closes = acceptClosesAt?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() } ?: return ""
        val left = Duration.between(now, closes)
        if (left.isNegative || left.isZero) return Lang.t("बंद", "Closed")
        val hours = left.toHours()
        val minutes = left.minusHours(hours).toMinutes()
        return when {
            hours >= 24 -> Lang.t("${hours / 24} दिन ${hours % 24} घंटे में बंद", "Closes in ${hours / 24} d ${hours % 24} h")
            hours > 0 -> Lang.t("$hours घंटे $minutes मिनट में बंद", "Closes in $hours h $minutes min")
            else -> Lang.t("${minutes.coerceAtLeast(1)} मिनट में बंद", "Closes in ${minutes.coerceAtLeast(1)} min")
        }
    }

    /** "कभी भी" या "सुबह 6:00 – रात 8:00". */
    fun alertHoursText(from: String?, to: String?): String {
        if (from.isNullOrBlank() || to.isNullOrBlank()) return Lang.t("कभी भी", "Any time")
        fun t(v: String) = runCatching { clock(LocalTime.parse(v.take(5))) }.getOrDefault(v)
        return "${t(from)} – ${t(to)}"
    }

    /** "2 नवंबर" from an ISO date-time, or the text as is. */
    fun dayText(iso: String?): String =
        iso?.let { runCatching { dayMonth(OffsetDateTime.parse(it).toLocalDate()) }.getOrNull() ?: it }.orEmpty()

    /** "शाम 7:00" from an ISO date-time, in the phone's time zone; empty when unreadable. */
    fun clockText(iso: String?, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String =
        iso?.let { runCatching { clock(OffsetDateTime.parse(it).atZoneSameInstant(zone).toLocalTime()) }.getOrNull() }.orEmpty()

    /** "Raipur में हेल्पर को आम तौर पर ₹600–₹650/दिन मिलते हैं" */
    fun wageHintText(label: String, low: Int, high: Int, district: String?): String {
        val range = if (low == high) "₹$low" else "₹$low–₹$high"
        val where = district?.let { Lang.t("$it में ", "In $it, ") }.orEmpty()
        return Lang.t("$where$label को आम तौर पर $range/दिन मिलते हैं", "$where$label usually get $range/day")
    }

    /** Problems with a job form, in the order the fields appear. Empty means it can be posted. */
    fun postErrors(
        title: String,
        slots: Map<String, Int>,
        wage: Int?,
        hasDate: Boolean,
        hasTime: Boolean,
        hasPin: Boolean,
    ): List<String> = buildList {
        if (title.isBlank()) add(Lang.t("काम का नाम लिखें", "Write the job title"))
        if (slots.values.none { it > 0 }) add(Lang.t("कम से कम एक मज़दूर जोड़ें", "Add at least one worker"))
        if (wage == null || wage < 100) add(Lang.t("मज़दूरी कम से कम ₹100/दिन हो", "Wage must be at least ₹100/day"))
        if (!hasDate) add(Lang.t("तारीख़ चुनें", "Choose a date"))
        if (!hasTime) add(Lang.t("काम शुरू होने का समय चुनें", "Choose the start time"))
        if (!hasPin) add(Lang.t("नक्शे पर काम की जगह लगाएँ", "Pin the work place on the map"))
    }

    /** Tabs on मेरे काम (Royal 8e): चालू, पूरे, रद्द. */
    enum class MyTab { LIVE, DONE, CANCELLED }

    fun myTab(jobStatus: String, bookingStatus: String?): MyTab = when {
        jobStatus in setOf("cancelled", "expired") || bookingStatus in setOf("cancelled", "rejected", "no_show") -> MyTab.CANCELLED
        jobStatus == "completed" || bookingStatus == "completed" -> MyTab.DONE
        else -> MyTab.LIVE
    }
}
