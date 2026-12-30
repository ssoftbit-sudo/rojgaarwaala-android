package com.srijeesolution.rojgaarwaala.utils

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.srijeesolution.rojgaarwaala.BuildConfig
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.AndroidUpdateConfig
import com.srijeesolution.rojgaarwaala.network.constant.NetworkBaseUrls
import com.srijeesolution.rojgaarwaala.network.retorfit.RetrofitApiService
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefs
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefsConstant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Silent version check against /api/app-config, for the screens an old app can start on
 * (login and home). Runs on every return to the screen, not only cold start, so an app
 * left in the background still learns about a release once admin raises the version code.
 *
 * A required update is remembered on the phone, so it still blocks when the server cannot
 * be reached. Only a fresh answer from the server, or the update itself, lifts it.
 */
class AppUpdateChecker(
    private val activity: AppCompatActivity,
    private val sharedPrefs: SharedPrefs,
) : DefaultLifecycleObserver {

    private var checkJob: Job? = null
    private var dialog: AlertDialog? = null
    private var dialogRequired = false
    private var dialogContent: List<Any>? = null

    override fun onStart(owner: LifecycleOwner) {
        val remembered = remembered()
        if (remembered != null) {
            show(remembered, required = true)
        } else {
            val sinceLastCheck = SystemClock.elapsedRealtime() - lastCheckAt
            if (dialog?.isShowing == true || (lastCheckAt > 0 && sinceLastCheck < CHECK_INTERVAL_MS)) return
        }
        if (checkJob?.isActive == true) return

        checkJob = activity.lifecycleScope.launch {
            val config = fetch() ?: return@launch
            lastCheckAt = SystemClock.elapsedRealtime()
            if (activity.isFinishing || activity.isDestroyed) return@launch
            apply(config)
        }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        dialog?.dismiss()
        dialog = null
    }

    private suspend fun fetch(): AndroidUpdateConfig? = try {
        val response = withContext(Dispatchers.IO) {
            RetrofitApiService.create(NetworkBaseUrls.BASE_URL).getAppConfig(BuildConfig.VERSION_CODE)
        }
        if (response.isSuccessful) response.body()?.data?.android else null
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Log.w("AppUpdateChecker", "app-config check failed; continuing", t)
        null
    }

    private fun apply(config: AndroidUpdateConfig) {
        val prompt = AppUpdatePolicy.decide(
            installedVersionCode = BuildConfig.VERSION_CODE,
            minVersionCode = config.minVersionCode,
            latestVersionCode = config.latestVersionCode,
            forceUpdate = config.forceUpdate,
        )
        if (prompt == AppUpdatePolicy.Prompt.REQUIRED) {
            remember(config)
            show(config, required = true)
            return
        }

        forget()
        if (dialogRequired) dialog?.dismiss()
        // "Later" hides the prompt for this release until the app is reopened.
        if (prompt == AppUpdatePolicy.Prompt.OPTIONAL && snoozedLatestVersionCode != config.latestVersionCode) {
            show(config, required = false)
        }
    }

    private fun show(config: AndroidUpdateConfig, required: Boolean) {
        val title = if (required) {
            AppUpdatePolicy.customText(config.title)
                ?: Lang.t("अपडेट ज़रूरी है", "Update required")
        } else {
            Lang.t("नया अपडेट आया है", "Update available")
        }
        val message = AppUpdatePolicy.customText(config.message) ?: if (required) {
            Lang.t(
                "रोज़गारवाला का नया ऐप आ गया है। आगे चलाने के लिए Play Store से अपडेट करें।",
                "A new version of Rojgaarwaala is here. Update from Play Store to keep using the app.",
            )
        } else {
            Lang.t(
                "रोज़गारवाला का नया ऐप आ गया है। Play Store से अपडेट करें।",
                "A new version of Rojgaarwaala is ready. Update from Play Store.",
            )
        }
        val storeUrl = config.storeUrl?.takeIf { it.isNotBlank() }
            ?: "https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"

        // A remembered dialog may already be up; replace it only if admin changed something.
        val content = listOf(required, title, message, storeUrl)
        if (dialog?.isShowing == true) {
            if (content == dialogContent) return
            dialog?.dismiss()
        }

        val shown = AlertDialog.Builder(activity, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(title)
            .setMessage(message)
            .setCancelable(!required)
            .setPositiveButton(Lang.t("अपडेट करें", "Update"), null)
            .setNegativeButton(if (required) Lang.t("बंद करें", "Exit") else Lang.t("बाद में", "Later")) { _, _ ->
                if (required) activity.finishAffinity() else snoozedLatestVersionCode = config.latestVersionCode
            }
            .setOnCancelListener { snoozedLatestVersionCode = config.latestVersionCode }
            .show()
        // Set after show() so a required dialog stays up when the user comes
        // back from Play Store without updating.
        shown.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            openPlayStore(storeUrl)
            if (!required) shown.dismiss()
        }
        dialog = shown
        dialogRequired = required
        dialogContent = content
    }

    private fun openPlayStore(storeUrl: String) {
        val market = "market://details?id=${BuildConfig.APPLICATION_ID}"
        val opened = listOf(storeUrl, market).any { url ->
            runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isSuccess
        }
        if (!opened) {
            Toast.makeText(activity, Lang.t("Play Store नहीं खुला।", "Play Store could not be opened."), Toast.LENGTH_SHORT).show()
        }
    }

    private fun remember(config: AndroidUpdateConfig) {
        sharedPrefs.setPrefsData(Pair(SharedPrefsConstant.REQUIRED_UPDATE_MIN_CODE, config.minVersionCode ?: 0))
        sharedPrefs.setPrefsData(Pair(SharedPrefsConstant.REQUIRED_UPDATE_TITLE, config.title.orEmpty()))
        sharedPrefs.setPrefsData(Pair(SharedPrefsConstant.REQUIRED_UPDATE_MESSAGE, config.message.orEmpty()))
        sharedPrefs.setPrefsData(Pair(SharedPrefsConstant.REQUIRED_UPDATE_STORE_URL, config.storeUrl.orEmpty()))
    }

    /** The update last required of this phone, or null once the app is new enough. */
    private fun remembered(): AndroidUpdateConfig? {
        val min = sharedPrefs.getPrefs(SharedPrefsConstant.REQUIRED_UPDATE_MIN_CODE, 0)
        if (AppUpdatePolicy.decide(BuildConfig.VERSION_CODE, min, min, true) != AppUpdatePolicy.Prompt.REQUIRED) return null
        return AndroidUpdateConfig(
            minVersionCode = min,
            title = sharedPrefs.getPrefs(SharedPrefsConstant.REQUIRED_UPDATE_TITLE, ""),
            message = sharedPrefs.getPrefs(SharedPrefsConstant.REQUIRED_UPDATE_MESSAGE, ""),
            storeUrl = sharedPrefs.getPrefs(SharedPrefsConstant.REQUIRED_UPDATE_STORE_URL, ""),
        )
    }

    private fun forget() {
        listOf(
            SharedPrefsConstant.REQUIRED_UPDATE_MIN_CODE,
            SharedPrefsConstant.REQUIRED_UPDATE_TITLE,
            SharedPrefsConstant.REQUIRED_UPDATE_MESSAGE,
            SharedPrefsConstant.REQUIRED_UPDATE_STORE_URL,
        ).forEach(sharedPrefs::removeSharedPrefs)
    }

    private companion object {
        const val CHECK_INTERVAL_MS = 15 * 60 * 1000L

        // Process-wide, so rotating the screen does not re-ask or re-fetch.
        var lastCheckAt = 0L
        var snoozedLatestVersionCode: Int? = null
    }
}
