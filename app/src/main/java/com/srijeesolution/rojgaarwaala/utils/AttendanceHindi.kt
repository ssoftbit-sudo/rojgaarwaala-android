package com.srijeesolution.rojgaarwaala.utils

/**
 * Hindi copy for the labour attendance screens. Server payloads stay English so the
 * contract tests do not move; the app translates only what the employee sees.
 */
object AttendanceHindi {

    fun greeting(value: String?): String = when (value?.trim()?.lowercase()) {
        "good morning" -> Lang.t("सुप्रभात", "Good morning")
        "good afternoon" -> Lang.t("नमस्कार", "Good afternoon")
        "good evening" -> Lang.t("शुभ संध्या", "Good evening")
        "welcome" -> Lang.t("स्वागत है", "Welcome")
        else -> value?.takeIf { it.isNotBlank() } ?: Lang.t("स्वागत है", "Welcome")
    }

    fun status(value: String?): String {
        val key = value?.trim()?.lowercase()?.replace('_', ' ') ?: return Lang.t("हाज़िरी नहीं लगी", "Not marked")
        return when (key) {
            "present" -> Lang.t("आए", "Present")
            "absent" -> Lang.t("नहीं आए", "Absent")
            "half day" -> Lang.t("आधा दिन", "Half day")
            "not marked", "unmarked" -> Lang.t("हाज़िरी नहीं लगी", "Not marked")
            "0 hours", "0 hour" -> Lang.t("0 घंटे", "0 hours")
            "marked" -> Lang.t("लग गई", "Marked")
            "paid leave" -> Lang.t("पेड छुट्टी", "Paid leave")
            "unpaid leave" -> Lang.t("बिना पे छुट्टी", "Unpaid leave")
            "pending" -> Lang.t("पेंडिंग", "Pending")
            "approved" -> Lang.t("अप्रूव्ड", "Approved")
            "rejected" -> Lang.t("रिजेक्ट", "Rejected")
            else -> value
        }
    }

    fun punchType(value: String?): String {
        val key = value?.trim()?.lowercase()?.replace('_', ' ') ?: return "-"
        return when (key) {
            "punch in" -> Lang.t("पंच इन", "Punch in")
            "punch out" -> Lang.t("पंच आउट", "Punch out")
            else -> checkNotNull(value)
        }
    }

    fun paymentType(value: String?): String {
        val key = value?.trim()?.lowercase()?.replace('_', ' ') ?: return "-"
        return when (key) {
            "advance" -> Lang.t("एडवांस", "Advance")
            "salary", "salary payment", "salary paid" -> Lang.t("सैलरी", "Salary")
            "bonus" -> Lang.t("बोनस", "Bonus")
            "deduction" -> Lang.t("कटौती", "Deduction")
            "other" -> Lang.t("अन्य", "Other")
            else -> value
        }
    }
}
