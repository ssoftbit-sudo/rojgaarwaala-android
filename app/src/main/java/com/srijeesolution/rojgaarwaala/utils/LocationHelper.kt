package com.srijeesolution.rojgaarwaala.utils

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource

/**
 * Single-shot "give me a fresh, accurate fix" helper for the attendance punch flow.
 *
 * Must be constructed as an activity field (before `onStart`) because it registers
 * activity-result launchers for the permission prompt and the location-settings
 * resolution dialog.
 *
 * Foreground ("while using the app") is enough. Never request background location
 * from here; that prompt races this one and drops the punch callback.
 */
class LocationHelper(private val activity: ComponentActivity) {

    enum class Failure {
        PERMISSION_DENIED,
        PERMISSION_PERMANENTLY_DENIED,
        GPS_DISABLED,
        TIMEOUT,
        UNAVAILABLE,
    }

    private fun isMockLocation(location: Location): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            location.isMock
        } else {
            @Suppress("DEPRECATION")
            location.isFromMockProvider
        }

    sealed class Result {
        data class Success(
            val latitude: Double,
            val longitude: Double,
            val accuracy: Double,
            /** Android says this fix came from a mock-location app, not a real sensor. */
            val isMock: Boolean = false,
        ) : Result()

        data class Error(val failure: Failure, val message: String) : Result()
    }

    private var pendingCallback: ((Result) -> Unit)? = null
    private var cancellationTokenSource: CancellationTokenSource? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var timeoutRunnable: Runnable? = null

    private var locationCallback: LocationCallback? = null
    private var trackingCallback: ((Result) -> Unit)? = null
    private var waitingToTrack: ((Result) -> Unit)? = null
    private var permissionLaunchInFlight = false

    private val fusedLocationClient by lazy {
        LocationServices.getFusedLocationProviderClient(activity)
    }

    private val permissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        permissionLaunchInFlight = false
        // Samsung's "Allow only while using the app" grants foreground even when the
        // result map is empty because a second (background) request cancelled this one.
        val granted = hasLocationPermission() ||
            grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val error = when {
            granted -> null
            shouldShowRationale() ->
                Result.Error(Failure.PERMISSION_DENIED, MESSAGE_PERMISSION)
            else ->
                Result.Error(Failure.PERMISSION_PERMANENTLY_DENIED, MESSAGE_PERMISSION_SETTINGS)
        }

        val trackAfterGrant = waitingToTrack
        waitingToTrack = null
        if (granted) {
            trackAfterGrant?.let { startLocationUpdates(it) }
            if (pendingCallback != null) ensureLocationEnabled()
        } else if (error != null) {
            trackAfterGrant?.invoke(error)
            if (pendingCallback != null) deliver(error)
        }
    }

    private val locationSettingsLauncher = activity.registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            fetchFreshLocation()
        } else {
            deliver(Result.Error(Failure.GPS_DISABLED, MESSAGE_GPS))
        }
    }

    /**
     * Runs permission check -> location-services check -> fresh high accuracy fix.
     * [onResult] is always invoked exactly once, on the main thread.
     */
    fun requestCurrentLocation(onResult: (Result) -> Unit) {
        pendingCallback = onResult
        if (hasLocationPermission()) {
            ensureLocationEnabled()
        } else {
            launchForegroundPermission()
        }
    }

    /**
     * Streams fixes so the screen can show a live distance to the factory. Asks for the
     * permission first if it is missing, so the employee sees their position as soon as the
     * screen opens rather than only after tapping punch.
     *
     * [onUpdate] is called on the main thread for every fix, and once with an
     * [Result.Error] if tracking cannot start. Always pair with [stopLocationUpdates].
     */
    fun trackLocation(onUpdate: (Result) -> Unit) {
        if (hasLocationPermission()) {
            startLocationUpdates(onUpdate)
            return
        }
        waitingToTrack = onUpdate
        launchForegroundPermission()
    }

    private fun launchForegroundPermission() {
        if (permissionLaunchInFlight) return
        permissionLaunchInFlight = true
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ),
        )
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates(onUpdate: (Result) -> Unit) {
        stopLocationUpdates()

        if (!hasLocationPermission()) {
            onUpdate(Result.Error(Failure.PERMISSION_DENIED, MESSAGE_PERMISSION))
            return
        }
        if (!isLocationEnabled()) {
            onUpdate(Result.Error(Failure.GPS_DISABLED, MESSAGE_GPS))
            return
        }

        trackingCallback = onUpdate
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val location = result.lastLocation ?: return
                trackingCallback?.invoke(
                    Result.Success(
                        latitude = location.latitude,
                        longitude = location.longitude,
                        accuracy = location.accuracy.toDouble(),
                        isMock = isMockLocation(location),
                    ),
                )
            }
        }
        locationCallback = callback

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, TRACKING_INTERVAL_MS)
            .setMinUpdateIntervalMillis(TRACKING_FASTEST_INTERVAL_MS)
            .build()

        try {
            fusedLocationClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } catch (e: Exception) {
            Log.w(TAG, "requestLocationUpdates failed", e)
            locationCallback = null
            trackingCallback = null
            onUpdate(Result.Error(Failure.UNAVAILABLE, MESSAGE_UNAVAILABLE))
        }
    }

    /** Safe to call when tracking was never started. */
    fun stopLocationUpdates() {
        locationCallback?.let { fusedLocationClient.removeLocationUpdates(it) }
        locationCallback = null
        trackingCallback = null
    }

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun isLocationEnabled(): Boolean {
        val manager = activity.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return false
        return manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
            manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
    }

    fun openAppSettings() {
        try {
            activity.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", activity.packageName, null),
                ),
            )
        } catch (e: Exception) {
            Log.w(TAG, "Unable to open app settings", e)
        }
    }

    fun openLocationSettings() {
        try {
            activity.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        } catch (e: Exception) {
            Log.w(TAG, "Unable to open location settings", e)
        }
    }

    /** Cancels an in-flight request without invoking the callback (use from `onDestroy`). */
    fun cancel() {
        clearTimeout()
        cancellationTokenSource?.cancel()
        cancellationTokenSource = null
        pendingCallback = null
        waitingToTrack = null
        permissionLaunchInFlight = false
        stopLocationUpdates()
    }

    private fun shouldShowRationale(): Boolean =
        ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) || ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )

    private fun ensureLocationEnabled() {
        val settingsRequest = LocationSettingsRequest.Builder()
            .addLocationRequest(
                LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, LOCATION_TIMEOUT_MS).build(),
            )
            .setAlwaysShow(true)
            .build()

        LocationServices.getSettingsClient(activity)
            .checkLocationSettings(settingsRequest)
            .addOnSuccessListener { fetchFreshLocation() }
            .addOnFailureListener { exception ->
                if (exception is ResolvableApiException) {
                    try {
                        locationSettingsLauncher.launch(
                            IntentSenderRequest.Builder(exception.resolution).build(),
                        )
                        return@addOnFailureListener
                    } catch (e: Exception) {
                        Log.w(TAG, "Location settings resolution failed", e)
                    }
                }
                // No in-app resolution available: fall back to the raw provider state.
                if (isLocationEnabled()) {
                    fetchFreshLocation()
                } else {
                    deliver(Result.Error(Failure.GPS_DISABLED, MESSAGE_GPS))
                }
            }
    }

    @SuppressLint("MissingPermission")
    private fun fetchFreshLocation() {
        if (!hasLocationPermission()) {
            deliver(Result.Error(Failure.PERMISSION_DENIED, MESSAGE_PERMISSION))
            return
        }
        if (!isLocationEnabled()) {
            deliver(Result.Error(Failure.GPS_DISABLED, MESSAGE_GPS))
            return
        }

        val tokenSource = CancellationTokenSource()
        cancellationTokenSource = tokenSource
        startTimeout()

        // maxUpdateAge 0 forces a new fix instead of replaying a stale cached one,
        // which is what makes the punch location trustworthy.
        val request = CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .setMaxUpdateAgeMillis(0)
            .setDurationMillis(LOCATION_TIMEOUT_MS)
            .build()

        fusedLocationClient.getCurrentLocation(request, tokenSource.token)
            .addOnSuccessListener { location ->
                if (location == null) {
                    deliver(Result.Error(Failure.UNAVAILABLE, MESSAGE_UNAVAILABLE))
                } else {
                    deliver(
                        Result.Success(
                            latitude = location.latitude,
                            longitude = location.longitude,
                            accuracy = location.accuracy.toDouble(),
                            isMock = isMockLocation(location),
                        ),
                    )
                }
            }
            .addOnFailureListener { e ->
                Log.w(TAG, "getCurrentLocation failed", e)
                deliver(Result.Error(Failure.UNAVAILABLE, MESSAGE_UNAVAILABLE))
            }
    }

    private fun startTimeout() {
        clearTimeout()
        val runnable = Runnable {
            cancellationTokenSource?.cancel()
            cancellationTokenSource = null
            deliver(Result.Error(Failure.TIMEOUT, MESSAGE_TIMEOUT))
        }
        timeoutRunnable = runnable
        mainHandler.postDelayed(runnable, LOCATION_TIMEOUT_MS)
    }

    private fun clearTimeout() {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        timeoutRunnable = null
    }

    private fun deliver(result: Result) {
        clearTimeout()
        cancellationTokenSource = null
        val callback = pendingCallback ?: return
        pendingCallback = null
        callback(result)
    }

    companion object {
        private const val TAG = "LocationHelper"
        const val LOCATION_TIMEOUT_MS = 15_000L

        // Frequent enough that walking towards the gate updates the distance promptly,
        // slow enough not to drain a labourer's battery while the screen sits open.
        const val TRACKING_INTERVAL_MS = 3_000L
        const val TRACKING_FASTEST_INTERVAL_MS = 1_500L

        val MESSAGE_PERMISSION get() = Lang.t("लोकेशन की अनुमति चाहिए", "Location permission needed")
        val MESSAGE_PERMISSION_SETTINGS get() =
            Lang.t("लोकेशन की अनुमति चाहिए। हाज़िरी लगाने के लिए सेटिंग में चालू करें।", "Location permission needed. Turn it on in Settings to mark attendance.")
        val MESSAGE_GPS get() = Lang.t("GPS चालू करें", "Turn on GPS")
        val MESSAGE_TIMEOUT get() =
            Lang.t("सही लोकेशन नहीं मिल रही। खुली जगह पर जाकर फिर कोशिश करें।", "Cannot get an accurate location. Move to an open place and try again.")
        val MESSAGE_UNAVAILABLE get() = Lang.t("सही लोकेशन नहीं मिल रही", "Location not available")
    }
}
