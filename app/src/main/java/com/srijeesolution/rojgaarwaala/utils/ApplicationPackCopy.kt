package com.srijeesolution.rojgaarwaala.utils

import com.srijeesolution.rojgaarwaala.data.remote.model.ApplicationPackDto
import com.srijeesolution.rojgaarwaala.data.remote.model.ApplicationPackMove
import kotlin.math.roundToInt

/** Words for application packs, shared by the apply, pack, success and my applications screens. */
object ApplicationPackCopy {

    /** Applications left, as last heard from the server; the reels pill reads it. */
    @Volatile var lastBalance: Int = 0

    fun left(count: Int): String = Lang.t("$count आवेदन बाकी", "$count applications left")

    fun title(pack: ApplicationPackDto): String = Lang.t("${pack.applications} आवेदन", "${pack.applications} applications")

    fun each(pack: ApplicationPackDto): String {
        val one = if (pack.applications > 0) (pack.rupees.toDouble() / pack.applications).roundToInt() else pack.rupees
        return Lang.t("लगभग ₹$one का एक · ${pack.validDays} दिन चलेगा", "About ₹$one each · valid ${pack.validDays} days")
    }

    /** How much cheaper one application is than in the smallest pack; null when it is not. */
    fun saving(pack: ApplicationPackDto, packs: List<ApplicationPackDto>): Int? {
        val base = packs.filter { it.applications > 0 }.minByOrNull { it.rupees } ?: return null
        if (pack.applications <= 0 || base.rupees <= 0) return null
        val percent = 100 - (100.0 * pack.rupees * base.applications / (pack.applications.toDouble() * base.rupees))
        return percent.roundToInt().takeIf { it >= 5 }
    }

    fun noGuarantee(): String =
        Lang.t("यह आवेदन की फ़ीस है, नौकरी की गारंटी नहीं।", "This is a fee to apply, not a promise of a job.")

    fun move(m: ApplicationPackMove): String {
        val what = when (m.reason) {
            "bought" -> Lang.t("पैक ख़रीदा", "Pack bought")
            "used" -> m.title ?: Lang.t("आवेदन भेजा", "Applied")
            "returned" -> Lang.t("वापस मिला", "Given back") + (m.title?.let { " · $it" } ?: "")
            "refunded" -> Lang.t("पैसे वापस हुए", "Money refunded")
            else -> Lang.t("रोज़गारवाला ने बदला", "Changed by Rojgaarwaala")
        }
        val count = if (m.change > 0) "+${m.change}" else m.change.toString()
        val note = m.note?.takeIf { it.isNotBlank() && m.reason != "refunded" }?.let { " · $it" }.orEmpty()
        return "$count   $what$note\n${m.at.orEmpty()}"
    }
}
