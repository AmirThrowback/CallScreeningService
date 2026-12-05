package com.example.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ai.GeminiAutoReplyClient
import com.example.ai.configureAppCheck
import com.example.data.BusyFirestoreRepository
import com.example.data.BusyModeManager
import com.example.data.BusyModeState
import com.example.data.ScreenedCallAction
import com.example.data.ScreenedCallLog
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

class BusyCallScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            callDetails.callDirection != Call.Details.DIRECTION_INCOMING
        ) {
            respondToCall(callDetails, CallResponse.Builder().build())
            return
        }

        val callerNumber = callDetails.handle?.schemeSpecificPart?.trim().orEmpty()
        val manager = BusyModeManager.getInstance(applicationContext)

        val state = runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(1_500L) { manager.getSnapshot() }
        } ?: BusyModeState()

        if (!state.isBusyModeEnabled) {
            respondToCall(callDetails, CallResponse.Builder().build())
            return
        }

        val matchedVip = BusyModeManager.findMatchingVip(callerNumber, state.vipContacts)
        if (matchedVip != null) {
            Log.i(TAG, "Allowing VIP call from ${matchedVip.name}")
            respondToCall(callDetails, CallResponse.Builder().build())
            val vipEntry = ScreenedCallLog(
                phoneNumber = callerNumber.ifBlank { matchedVip.phoneNumber },
                displayName = matchedVip.name,
                action = ScreenedCallAction.ALLOWED_VIP
            )
            manager.serviceScope.launch {
                manager.appendCallLog(vipEntry)
                syncCallLogToFirestore(applicationContext, vipEntry)
            }
            return
        }

        // Busy Mode active & caller is not a VIP: decline immediately
        val declineResponse = CallResponse.Builder()
            .setDisallowCall(true)
            .setRejectCall(true)
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()
        respondToCall(callDetails, declineResponse)
        Log.i(TAG, "Declined non-VIP incoming call from $callerNumber")

        manager.serviceScope.launch {
            handleDeclinedCallAutoReply(
                context = applicationContext,
                manager = manager,
                callerNumber = callerNumber,
                state = state
            )
        }
    }

    private suspend fun handleDeclinedCallAutoReply(
        context: Context,
        manager: BusyModeManager,
        callerNumber: String,
        state: BusyModeState
    ) {
        if (callerNumber.isBlank()) {
            val failedEntry = ScreenedCallLog(
                phoneNumber = "Private / Unknown",
                action = ScreenedCallAction.AUTO_REPLY_FAILED,
                errorNote = "Caller number hidden; SMS auto-reply skipped."
            )
            manager.appendCallLog(failedEntry)
            syncCallLogToFirestore(context, failedEntry)
            return
        }

        // Ensure Firebase App Check is initialized if service started in a fresh background process
        configureAppCheck(context, null)

        val aiResult = GeminiAutoReplyClient.generateAutoReply(
            reason = state.busyReason,
            freeTime = state.freeTime
        )

        val usedFallback = aiResult.isFailure
        val replyText = aiResult.getOrElse {
            Log.w(TAG, "Using fallback SMS auto-reply after Gemini error: ${it.message}")
            GeminiAutoReplyClient.buildFallbackReply(state.busyReason, state.freeTime)
        }

        val smsResult = SmsSender.sendSms(context, callerNumber, replyText)
        if (smsResult.isSuccess) {
            val entry = ScreenedCallLog(
                phoneNumber = callerNumber,
                action = ScreenedCallAction.DECLINED_AUTO_REPLIED,
                replyMessage = replyText,
                usedFallback = usedFallback
            )
            manager.appendCallLog(entry)
            syncCallLogToFirestore(context, entry)
            postCallScreenedNotification(context, callerNumber, replyText)
        } else {
            val errorMsg = smsResult.exceptionOrNull()?.localizedMessage ?: "Failed to send SMS"
            val entry = ScreenedCallLog(
                phoneNumber = callerNumber,
                action = ScreenedCallAction.AUTO_REPLY_FAILED,
                replyMessage = replyText,
                usedFallback = usedFallback,
                errorNote = errorMsg
            )
            manager.appendCallLog(entry)
            syncCallLogToFirestore(context, entry)
        }
    }

    private suspend fun syncCallLogToFirestore(context: Context, entry: ScreenedCallLog) {
        val uid = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
        if (!uid.isNullOrBlank()) {
            runCatching {
                BusyFirestoreRepository(context).appendCallLog(uid, entry)
            }.onFailure {
                Log.w(TAG, "Background Firestore log sync skipped: ${it.localizedMessage}")
            }
        }
    }

    private fun postCallScreenedNotification(
        context: Context,
        callerNumber: String,
        replyText: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notification_channel_desc)
            }
            notificationManager.createNotificationChannel(channel)
        }

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield_notification)
            .setContentTitle("Declined call from $callerNumber")
            .setContentText("Auto-replied: $replyText")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Auto-replied: $replyText"))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(
            (System.currentTimeMillis() and 0xFFFF).toInt(),
            notification
        )
    }

    companion object {
        private const val TAG = "BusyCallScreeningSvc"
        private const val CHANNEL_ID = "busy_shield_alerts"
    }
}
