package com.example.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import android.util.Log
import androidx.core.content.ContextCompat

object SmsSender {

    private const val TAG = "SmsSender"

    fun hasSmsPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun sendSms(context: Context, destinationAddress: String, message: String): Result<Unit> {
        val cleanDestination = destinationAddress.trim()
        if (cleanDestination.isBlank()) {
            return Result.failure(IllegalArgumentException("Caller phone number is unavailable."))
        }
        if (!hasSmsPermission(context)) {
            return Result.failure(SecurityException("SEND_SMS permission has not been granted."))
        }

        return try {
            val smsManager = resolveSmsManager(context)
                ?: return Result.failure(IllegalStateException("SmsManager service unavailable on this device."))

            val parts = smsManager.divideMessage(message)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(cleanDestination, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(cleanDestination, null, message, null, null)
            }
            Log.i(TAG, "Auto-reply SMS dispatched to $cleanDestination")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to dispatch SMS to $cleanDestination", e)
            Result.failure(e)
        }
    }

    private fun resolveSmsManager(context: Context): SmsManager? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        }
    }
}
