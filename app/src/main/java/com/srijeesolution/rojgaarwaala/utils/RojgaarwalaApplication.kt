package com.srijeesolution.rojgaarwaala.utils

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.srijeesolution.rojgaarwaala.BuildConfig
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefs
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class RojgaarwalaApplication : Application(), DefaultLifecycleObserver {

    override fun onCreate() {
        super<Application>.onCreate()
        instance = this
        setDefaultLanguage()

        try {
            FirebaseApp.initializeApp(this)
            FirebaseCrashlytics.getInstance().apply {
                setCustomKey("app_version", BuildConfig.VERSION_NAME)
                setCustomKey("version_code", BuildConfig.VERSION_CODE)
            }
        } catch (t: Throwable) {
            // Never block app launch if Firebase/Crashlytics fails on an OEM build.
            Log.w("RojgaarwalaApplication", "Firebase init failed; continuing", t)
        }

        try {
            NotificationUtils.ensureNotificationChannels(this)
            val prefs = SharedPrefs(this)
            if (PunchReminderStore.dutyStart(prefs).isNotBlank() ||
                PunchReminderStore.dutyEnd(prefs).isNotBlank()
            ) {
                PunchReminderScheduler.schedule(this, prefs)
            }
        } catch (t: Throwable) {
            Log.w("RojgaarwalaApplication", "Notification channel setup failed; continuing", t)
        }

        registerActivityLifecycleCallbacks(SecureWindowLifecycleCallbacks())
        registerActivityLifecycleCallbacks(EdgeToEdgeLifecycleCallbacks())
    }

    companion object {
        @JvmStatic
        @get:Synchronized
        var instance: RojgaarwalaApplication? = null
            private set

        @JvmStatic
        fun getAppContext(): Context {
            return checkNotNull(instance) { "Application not initialized yet" }.applicationContext
        }

        var isActivityVisible = false
            private set

        @JvmField
        var isAppInBackground = false

        @JvmStatic
        fun activityVisible() {
            isActivityVisible = true
        }

        @JvmStatic
        fun activityNotVisible() {
            isActivityVisible = false
        }
    }

    /**
     * On Android 13+ a language set here, before any screen exists, is stored but never reaches
     * the running app: on an English phone the whole first launch stayed in English after
     * choosing Hindi. So it is set when the first screen opens, which Android then redraws.
     */
    private fun setDefaultLanguage() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
            Lang.ensureDefault(this)
            return
        }
        registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: android.app.Activity, state: android.os.Bundle?) {
                unregisterActivityLifecycleCallbacks(this)
                Lang.ensureDefault(activity)
            }
            override fun onActivityStarted(activity: android.app.Activity) = Unit
            override fun onActivityResumed(activity: android.app.Activity) = Unit
            override fun onActivityPaused(activity: android.app.Activity) = Unit
            override fun onActivityStopped(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, state: android.os.Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        })
    }
}
