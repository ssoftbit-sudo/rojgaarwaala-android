package com.srijeesolution.rojgaarwaala.utils

/**
 * Maps the `error_code` returned by the employee punch endpoints to the copy shown
 * to the user, plus the follow-up action the screen must take.
 *
 * Pure Kotlin on purpose so it can be covered by JVM unit tests.
 */
object AttendanceErrorMapper {

    const val NOT_AN_EMPLOYEE = "not_an_employee"
    const val EMPLOYEE_INACTIVE = "employee_inactive"
    const val NO_ACTIVE_ASSIGNMENT = "no_active_assignment"
    const val TERMS_NOT_ACCEPTED = "terms_not_accepted"
    const val ALREADY_PUNCHED_IN = "already_punched_in"
    const val NOT_PUNCHED_IN = "not_punched_in"
    const val ALREADY_PUNCHED_OUT = "already_punched_out"
    const val OUTSIDE_GEOFENCE = "outside_geofence"
    const val POOR_ACCURACY = "poor_accuracy"
    const val FACTORY_LOCATION_MISSING = "factory_location_missing"
    const val STAFF_DOES_NOT_PUNCH = "staff_does_not_punch"
    const val ABSENT_NOT_ALLOWED = "absent_not_allowed"
    const val MOCK_LOCATION = "mock_location"

    const val UNAUTHENTICATED_MESSAGE = "आपका सेशन खत्म हो गया है। फिर से लॉगिन करें।"
    const val GENERIC_MESSAGE = "कुछ गड़बड़ हो गई। फिर कोशिश करें।"

    /**
     * @param serverMessage the `message` field of the envelope, used verbatim where the
     * backend already builds richer copy (distance / radius for [OUTSIDE_GEOFENCE]).
     */
    fun message(errorCode: String?, serverMessage: String? = null): String {
        val fallback = serverMessage?.takeIf { it.isNotBlank() }
        return when (errorCode) {
            NOT_AN_EMPLOYEE -> fallback ?: Lang.t("आप कर्मचारी नहीं हैं।", "You are not an employee.")
            EMPLOYEE_INACTIVE -> fallback ?: Lang.t("आपका अकाउंट बंद है।", "Your account is inactive.")
            NO_ACTIVE_ASSIGNMENT -> Lang.t("आज आप किसी फैक्ट्री में नहीं लगे हैं", "You are not assigned to a factory today")
            TERMS_NOT_ACCEPTED ->
                Lang.t("हाज़िरी लगाने से पहले फैक्ट्री के नियम पढ़कर मान लें।", "Read and accept the factory rules before marking attendance.")
            ALREADY_PUNCHED_IN -> Lang.t("आज हाज़िरी पहले ही लग चुकी है", "Attendance already marked today")
            NOT_PUNCHED_IN -> fallback ?: Lang.t("आज अभी पंच इन नहीं लगा है।", "You have not punched in today.")
            ALREADY_PUNCHED_OUT -> fallback ?: Lang.t("आज पंच आउट पहले ही लग चुका है।", "Already punched out today.")
            OUTSIDE_GEOFENCE -> fallback ?: Lang.t("आप फैक्ट्री की सीमा से बाहर हैं", "You are outside the factory area")
            POOR_ACCURACY ->
                Lang.t("सही लोकेशन नहीं मिल रही। खुली जगह पर जाकर फिर कोशिश करें।", "Cannot get an accurate location. Move to an open place and try again.")
            FACTORY_LOCATION_MISSING ->
                fallback ?: Lang.t("फैक्ट्री की लोकेशन सेट नहीं है। सुपरवाइज़र से बात करें।", "Factory location is not set. Talk to your supervisor.")
            STAFF_DOES_NOT_PUNCH ->
                Lang.t("आप हाज़िरी नहीं लगाते। वर्कर की हाज़िरी और OT अप्रूव करें।", "You do not mark attendance. Approve worker attendance and OT.")
            MOCK_LOCATION ->
                Lang.t("फोन में नकली GPS (Fake GPS) ऐप चालू है। उसे बंद करें और फिर कोशिश करें।", "A fake GPS app is on. Turn it off and try again.")
            ABSENT_NOT_ALLOWED -> Lang.t("आज की हाज़िरी पहले ही लग चुकी है, इसलिए नहीं आए नहीं लगा सकते।", "Attendance is already marked today, so you cannot mark absent.")
            else -> fallback ?: GENERIC_MESSAGE
        }
    }

    /** Punch buttons stay hidden for these — retrying can never succeed for this user. */
    fun disablesPunchUi(errorCode: String?): Boolean =
        errorCode == NOT_AN_EMPLOYEE ||
            errorCode == EMPLOYEE_INACTIVE ||
            errorCode == STAFF_DOES_NOT_PUNCH

    /** The employee has to agree to the factory's terms before this punch can be retried. */
    fun requiresTermsAcceptance(errorCode: String?): Boolean = errorCode == TERMS_NOT_ACCEPTED

    /** The backend already moved on, so the screen has to re-sync with it. */
    fun shouldRefreshDashboard(errorCode: String?): Boolean =
        errorCode == ALREADY_PUNCHED_IN ||
            errorCode == ABSENT_NOT_ALLOWED ||
            errorCode == NOT_PUNCHED_IN ||
            errorCode == ALREADY_PUNCHED_OUT
}
