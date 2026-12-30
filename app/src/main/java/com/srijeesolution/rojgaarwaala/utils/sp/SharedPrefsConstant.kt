package com.srijeesolution.rojgaarwaala.utils.sp

object SharedPrefsConstant {
    const val USER_AUTH_TOKEN = "user_auth_token"
    const val USER_LOGGED_IN_STATUS = "user_logged_in_status"
    const val USER_SKIP_STATUS = "user_skip_status"
    const val USER_LOGIN_SKIP_STATUS = "user_log_in_skip_status"
    const val FCM_TOKEN = "fcm_token"
    /** Set when a push is shown; cleared when user opens the bell inbox. */
    const val NOTIFICATION_BADGE_PENDING = "notification_badge_pending"
    /** JSON list of user-specific in-app notifications shown under the bell. */
    const val IN_APP_NOTIFICATIONS = "in_app_notifications"
    /** Persisted district / location label for home filters. */
    const val HOME_SELECTED_LOCATION = "home_selected_location"
    /** Anonymous device id for story seen state. */
    const val DEVICE_KEY = "device_key"
    /** Locally played videos — hide NEW tag immediately after playback. */
    const val VIEWED_VIDEO_IDS = "viewed_video_ids_for_new_tag"
    /** True when admin updates application status or user submits a new application. */
    const val JOB_STATUS_UPDATE_PENDING = "job_status_update_pending"
    const val PROFILE_LATITUDE = "profile_latitude"
    const val PROFILE_LONGITUDE = "profile_longitude"
    const val PROFILE_MAP_ADDRESS = "profile_map_address"
    const val FREE_JOB_RADIUS_KM = "free_job_radius_km"
    const val NEARBY_JOBS_POPUP_DATE = "nearby_jobs_popup_date"
    const val SEEN_NEW_JOB_IDS = "seen_new_job_ids"
    const val PREFERRED_JOB_CATEGORY = "preferred_job_category"
    const val CANDIDATE_PROFILE_COMPLETE = "candidate_profile_complete"
    const val PUNCH_DUTY_START = "punch_duty_start"
    const val PUNCH_DUTY_END = "punch_duty_end"
    const val PUNCH_IN_DONE_TODAY = "punch_in_done_today"
    const val PUNCH_OUT_DONE_TODAY = "punch_out_done_today"
    const val PUNCH_REMINDER_DATE = "punch_reminder_date"
    const val PUNCH_FACTORY_NAME = "punch_factory_name"
    const val PUNCH_FACTORY_LAT = "punch_factory_lat"
    const val PUNCH_FACTORY_LNG = "punch_factory_lng"
    const val PUNCH_FACTORY_RADIUS = "punch_factory_radius"
    const val EXACT_ALARM_PROMPTED = "exact_alarm_prompted"
    /** The update admin last required of this phone; blocks an old app without the server too. */
    const val REQUIRED_UPDATE_MIN_CODE = "required_update_min_code"
    const val REQUIRED_UPDATE_TITLE = "required_update_title"
    const val REQUIRED_UPDATE_MESSAGE = "required_update_message"
    const val REQUIRED_UPDATE_STORE_URL = "required_update_store_url"
}
