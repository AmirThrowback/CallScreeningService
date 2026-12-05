package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.GeminiAutoReplyClient
import com.example.data.BusyModeManager
import com.example.data.ScreenedCallAction
import com.example.data.ScreenedCallLog
import com.example.data.VipContact
import com.example.service.SmsSender
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name matches BusyShield`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("BusyShield", appName)
    }

    @Test
    fun `vip phone number matching normalizes country code and formatting`() {
        val vips = listOf(
            VipContact(id = "1", name = "Mom", phoneNumber = "+1 (555) 234-5678"),
            VipContact(id = "2", name = "Desk", phoneNumber = "411")
        )

        assertNotNull(BusyModeManager.findMatchingVip("5552345678", vips))
        assertNotNull(BusyModeManager.findMatchingVip("1-555-234-5678", vips))
        assertNotNull(BusyModeManager.findMatchingVip("411", vips))
        assertNull(BusyModeManager.findMatchingVip("5559990000", vips))
    }

    @Test
    fun `busy mode manager persists toggle reason freeTime vips and logs`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = BusyModeManager.getInstance(context)

        manager.setBusyModeEnabled(true)
        manager.updateBusyContext("In a dentist appointment", "at 3:30 PM")
        val added = manager.addVipContact("Alex", "+1 555 010 2233")
        assertTrue(added)

        manager.appendCallLog(
            ScreenedCallLog(
                phoneNumber = "+15559876543",
                action = ScreenedCallAction.DECLINED_AUTO_REPLIED,
                replyMessage = "Busy at dentist until 3:30 PM. What's this about?"
            )
        )

        val snapshot = manager.getSnapshot()
        assertTrue(snapshot.isBusyModeEnabled)
        assertEquals("In a dentist appointment", snapshot.busyReason)
        assertEquals("at 3:30 PM", snapshot.freeTime)
        assertTrue(snapshot.vipContacts.any { it.name == "Alex" })
        assertTrue(snapshot.callLogs.any { it.phoneNumber == "+15559876543" })
    }

    @Test
    fun `fallback reply includes reason freeTime and callback question`() {
        val msg = GeminiAutoReplyClient.buildFallbackReply("on a flight", "at 6:00 PM")
        assertTrue(msg.contains("on a flight"))
        assertTrue(msg.contains("at 6:00 PM"))
        assertTrue(msg.contains("?"))
    }

    @Test
    fun `sms sender fails gracefully without SEND_SMS permission`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertFalse(SmsSender.hasSmsPermission(context))
        val result = SmsSender.sendSms(context, "+15551234567", "Test")
        assertTrue(result.isFailure)
    }
}
