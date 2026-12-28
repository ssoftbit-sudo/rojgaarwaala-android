package com.srijeesolution.rojgaarwaala.utils

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefs
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefsConstant

class FirebaseMessagingService : FirebaseMessagingService() {

    companion object {
        private const val TAG = "FirebaseMsgService"
        private const val CHANNEL_ID = NotificationUtils.CHANNEL_ID
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        
        // Save FCM token to SharedPreferences
        val sharedPrefs = SharedPrefs(this)
        sharedPrefs.setPrefsData(Pair(SharedPrefsConstant.FCM_TOKEN, token))
        
        // Here you can send the token to your server
        sendRegistrationToServer(token)
    }

    override fun onCreate() {
        super.onCreate()
        NotificationUtils.ensureNotificationChannels(this)
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        
        Log.d(TAG, "=== FIREBASE MESSAGE RECEIVED ===")
        Log.d(TAG, "From: ${remoteMessage.from}")
        Log.d(TAG, "Full remote message: $remoteMessage")
        Log.d(TAG, "Message ID: ${remoteMessage.messageId}")
        Log.d(TAG, "Message Type: ${remoteMessage.messageType}")
        Log.d(TAG, "Collapse Key: ${remoteMessage.collapseKey}")
        Log.d(TAG, "Priority: ${remoteMessage.priority}")
        Log.d(TAG, "Original Priority: ${remoteMessage.originalPriority}")
        Log.d(TAG, "Sent Time: ${remoteMessage.sentTime}")
        Log.d(TAG, "TTL: ${remoteMessage.ttl}")
        
        // Log all data keys
        Log.d(TAG, "Data keys: ${remoteMessage.data.keys}")
        
        // Log the notification data
        if (remoteMessage.data.isNotEmpty()) {
            Log.d(TAG, "Message data payload: ${remoteMessage.data}")
            val type = remoteMessage.data["type"]
            val id = remoteMessage.data["id"]
            val title = remoteMessage.notification?.title
            val body = remoteMessage.notification?.body
            val image = remoteMessage.notification?.imageUrl
            Log.d(TAG, "Extracted - Type: $type, ID: $id, Title: $title, Body: $body")
        } else {
            Log.d(TAG, "No data payload found")
        }

        // Log the notification body
        remoteMessage.notification?.let {
            Log.d(TAG, "Message Notification Body: ${it.body}")
            Log.d(TAG, "Message Notification Title: ${it.title}")
            Log.d(TAG, "Message Notification Image: ${it.imageUrl}")
            Log.d(TAG, "Message Notification Icon: ${it.icon}")
            Log.d(TAG, "Message Notification Color: ${it.color}")
            Log.d(TAG, "Message Notification Tag: ${it.tag}")
            Log.d(TAG, "Message Notification Click Action: ${it.clickAction}")
        }

        // Always create and show notification (even for background)
        val type = remoteMessage.data["type"] ?: remoteMessage.data["notification_type"]
        val id = InAppNotificationInbox.resolveTargetId(
            id = remoteMessage.data["id"],
            scheduledImageId = remoteMessage.data["scheduled_image_id"],
            videoId = remoteMessage.data["video_id"],
            applicationId = remoteMessage.data["application_id"],
            categoryId = remoteMessage.data["category_id"],
        ).ifBlank { null }
        val applicationId = remoteMessage.data["application_id"]
        val title = remoteMessage.notification?.title ?: remoteMessage.data["title"] ?: "Rojgaarwaala"
        val body = remoteMessage.notification?.body ?: remoteMessage.data["body"] ?: "New notification"
        
        Log.d(TAG, "Final Notification Type: $type, ID: $id, Application ID: $applicationId")
        Log.d(TAG, "Creating notification with title: $title, body: $body")
        val shownId = sendNotification(title, body, type, id, applicationId, remoteMessage.data["booking_id"]?.toIntOrNull())
        // New work, a team booking or the team's turn: read aloud when the server sends words for it.
        if (type?.startsWith("day_job_") == true) {
            val words = remoteMessage.data["speak"]
            val ring = type in RING_TYPES
            if (!DayJobRingService.start(this, shownId, words, ring)) {
                // No service allowed: the phone itself plays the notification sound, and the
                // app rings for as long as Android lets it run.
                sendNotification(title, body, type, id, applicationId, remoteMessage.data["booking_id"]?.toIntOrNull(), againAs = shownId)
                if (ring) DayJobChime.ringUntilAnswered(this, shownId, words)
                else DayJobChime.playThen(this) { DayJobSpeaker.speak(this, words) }
            }
            sendBroadcast(android.content.Intent(com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob.DayJobFlash.ACTION_CHANGED).setPackage(packageName))
            if (type in RING_TYPES) {
                sendBroadcast(android.content.Intent(com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob.DayJobFlash.ACTION_NEW_WORK).setPackage(packageName))
            }
        }
    }

    /** New work that waits for an answer: these ring again and again until answered. */
    private val RING_TYPES = setOf("day_job_new", "day_job_team_ask", "day_job_rebook", "day_job_invite")

    private fun sendRegistrationToServer(token: String) {
        // TODO: Implement this method to send token to your app server.
    }

    private fun sendNotification(
        title: String?,
        messageBody: String?,
        type: String?,
        id: String?,
        applicationId: String? = null,
        bookingId: Int? = null,
        /** Post the same alert again, now on the channel that has a sound. */
        againAs: Int? = null,
    ): Int {
        Log.d(TAG, "=== SENDING NOTIFICATION ===")
        Log.d(TAG, "Title: $title")
        Log.d(TAG, "Body: $messageBody")
        Log.d(TAG, "Type: $type")
        Log.d(TAG, "ID: $id")
        Log.d(TAG, "Application ID: $applicationId")

        val resolvedApplicationId = applicationId ?: id
        val deepLinkUrl = if (type == "job_application_status") {
            "rojgaarwaala://notification?type=$type&application_id=$resolvedApplicationId"
        } else {
            "rojgaarwaala://notification?type=$type&id=$id"
        }
        Log.d(TAG, "Deep link URL: $deepLinkUrl")
        
        val intent = Intent(Intent.ACTION_VIEW).apply {
            data = android.net.Uri.parse(deepLinkUrl)
            setPackage(packageName)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            
            putExtra("notification_type", type)
            putExtra("notification_id", id)
            putExtra("type", type)
            putExtra("id", id)
            putExtra("scheduled_image_id", id)
            putExtra("application_id", resolvedApplicationId)
            putExtra("video_id", id)
            putExtra("title", title)
            putExtra("body", messageBody)
            putExtra("from_notification", true)
            
            Log.d(TAG, "Intent created with data: $data")
            Log.d(TAG, "Intent package: $packageName")
        }
        
        val requestCode = ((type ?: "") + (id ?: "") + (resolvedApplicationId ?: "")).hashCode()
        val pendingIntent = PendingIntent.getActivity(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        
        Log.d(TAG, "PendingIntent created: $pendingIntent")

        // 1 Day Job alerts ring their own "टिंग-टिंग" (DayJobChime), so their channel is silent.
        val dayJob = type?.startsWith("day_job_") == true && againAs == null
        val channelId = if (dayJob) NotificationUtils.DAY_JOB_CHANNEL_ID else CHANNEL_ID
        val defaultSoundUri = android.provider.Settings.System.DEFAULT_NOTIFICATION_URI
        
        val notificationTitle = title ?: "Rojgaarwaala"
        val notificationBuilder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(notificationTitle)
            .setContentText(messageBody)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(notificationTitle)
                    .bigText(messageBody),
            )
            .setAutoCancel(true)
            .setSound(if (dayJob) null else defaultSoundUri)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)

        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        NotificationUtils.ensureNotificationChannels(this)

        // Show in-app bell on MainActivity when user opens the app
        val sharedPrefs = SharedPrefs(this)
        if (againAs == null) InAppNotificationStore.add(
            sharedPrefs,
            InAppNotification(
                type = type.orEmpty(),
                title = title ?: "Rojgaarwaala",
                body = messageBody.orEmpty(),
                targetId = (id ?: resolvedApplicationId).orEmpty(),
                receivedAt = System.currentTimeMillis(),
                read = false,
            ),
        )
        if (type == "job_application_status") {
            sharedPrefs.setPrefsData(Pair(SharedPrefsConstant.JOB_STATUS_UPDATE_PENDING, true))
        }

        // Use a unique notification ID to ensure proper handling
        val notificationId = againAs ?: System.currentTimeMillis().toInt()
        // A leader picked this team member: answer right here, no need to open the app.
        if (type == "day_job_team_ask" && bookingId != null) {
            fun answer(action: String) = PendingIntent.getBroadcast(
                this, (action + bookingId).hashCode(),
                Intent(this, DayJobTeamAnswerReceiver::class.java).setAction(action)
                    .putExtra(DayJobTeamAnswerReceiver.EXTRA_BOOKING, bookingId)
                    .putExtra(DayJobTeamAnswerReceiver.EXTRA_NOTIFICATION, notificationId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            notificationBuilder.addAction(0, "✅ जाऊँगा", answer(DayJobTeamAnswerReceiver.ACTION_YES))
            notificationBuilder.addAction(0, "❌ नहीं जाऊँगा", answer(DayJobTeamAnswerReceiver.ACTION_NO))
        }
        notificationManager.notify(notificationId, notificationBuilder.build())
        
        Log.d(TAG, "Notification sent with ID: $notificationId")
        Log.d(TAG, "=== NOTIFICATION SENT SUCCESSFULLY ===")
        return notificationId
    }
} 