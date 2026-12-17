package com.srijeesolution.rojgaarwaala.utils

/**
 * Bottom bar: Reels, Free Job, Home (middle), Notifications, Settings.
 * Profile, Categories, Stories and Add Job open from other screens, not the bar.
 */
object MainTabs {
    const val REELS = 0
    const val FREE_JOB = 1
    const val HOME = 2
    const val NOTIFICATIONS = 3
    const val SETTINGS = 4
    const val ADD_JOB = 5
    const val PROFILE = 6
    const val CATEGORIES = 7
    const val STORIES = 8

    val bottomOrder = listOf(REELS, FREE_JOB, HOME, NOTIFICATIONS, SETTINGS)
}
