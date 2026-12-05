package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.busyModeDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "busy_shield_prefs"
)

data class VipContact(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val phoneNumber: String
)

enum class ScreenedCallAction {
    DECLINED_AUTO_REPLIED,
    ALLOWED_VIP,
    AUTO_REPLY_FAILED
}

data class ScreenedCallLog(
    val id: String = UUID.randomUUID().toString(),
    val phoneNumber: String,
    val displayName: String? = null,
    val timestampMillis: Long = System.currentTimeMillis(),
    val action: ScreenedCallAction,
    val replyMessage: String? = null,
    val usedFallback: Boolean = false,
    val errorNote: String? = null
)

data class BusyModeState(
    val isBusyModeEnabled: Boolean = false,
    val busyReason: String = "In a focused meeting",
    val freeTime: String = "in 45 minutes",
    val vipContacts: List<VipContact> = emptyList(),
    val callLogs: List<ScreenedCallLog> = emptyList()
)

class BusyModeManager private constructor(private val appContext: Context) {

    val serviceScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val stateFlow: Flow<BusyModeState> = appContext.busyModeDataStore.data.map { prefs ->
        BusyModeState(
            isBusyModeEnabled = prefs[KEY_BUSY_ENABLED] ?: false,
            busyReason = prefs[KEY_BUSY_REASON] ?: DEFAULT_REASON,
            freeTime = prefs[KEY_FREE_TIME] ?: DEFAULT_FREE_TIME,
            vipContacts = decodeVipContacts(prefs[KEY_VIP_LIST]),
            callLogs = decodeCallLogs(prefs[KEY_CALL_LOGS])
        )
    }

    suspend fun getSnapshot(): BusyModeState = stateFlow.first()

    suspend fun setBusyModeEnabled(enabled: Boolean) {
        appContext.busyModeDataStore.edit { prefs ->
            prefs[KEY_BUSY_ENABLED] = enabled
        }
    }

    suspend fun updateBusyContext(reason: String, freeTime: String) {
        appContext.busyModeDataStore.edit { prefs ->
            prefs[KEY_BUSY_REASON] = reason
            prefs[KEY_FREE_TIME] = freeTime
        }
    }

    suspend fun updateBusyReason(reason: String) {
        appContext.busyModeDataStore.edit { prefs ->
            prefs[KEY_BUSY_REASON] = reason
        }
    }

    suspend fun updateFreeTime(freeTime: String) {
        appContext.busyModeDataStore.edit { prefs ->
            prefs[KEY_FREE_TIME] = freeTime
        }
    }

    suspend fun addVipContact(name: String, phoneNumber: String): Boolean {
        val cleanPhone = phoneNumber.trim()
        val normalized = normalizeDigits(cleanPhone)
        if (normalized.length < 3) return false

        val cleanName = name.trim().ifBlank { cleanPhone }
        appContext.busyModeDataStore.edit { prefs ->
            val current = decodeVipContacts(prefs[KEY_VIP_LIST]).toMutableList()
            val alreadyExists = current.any { numbersMatch(it.phoneNumber, cleanPhone) }
            if (!alreadyExists) {
                current.add(0, VipContact(name = cleanName, phoneNumber = cleanPhone))
                prefs[KEY_VIP_LIST] = encodeVipContacts(current)
            }
        }
        return true
    }

    suspend fun removeVipContact(id: String) {
        appContext.busyModeDataStore.edit { prefs ->
            val updated = decodeVipContacts(prefs[KEY_VIP_LIST]).filterNot { it.id == id }
            prefs[KEY_VIP_LIST] = encodeVipContacts(updated)
        }
    }

    suspend fun appendCallLog(entry: ScreenedCallLog) {
        appContext.busyModeDataStore.edit { prefs ->
            val current = decodeCallLogs(prefs[KEY_CALL_LOGS]).toMutableList()
            current.add(0, entry)
            val trimmed = current.take(MAX_LOG_ENTRIES)
            prefs[KEY_CALL_LOGS] = encodeCallLogs(trimmed)
        }
    }

    suspend fun clearCallLogs() {
        appContext.busyModeDataStore.edit { prefs ->
            prefs.remove(KEY_CALL_LOGS)
        }
    }

    suspend fun syncSettingsFromCloud(enabled: Boolean, reason: String, freeTime: String) {
        appContext.busyModeDataStore.edit { prefs ->
            prefs[KEY_BUSY_ENABLED] = enabled
            prefs[KEY_BUSY_REASON] = reason
            prefs[KEY_FREE_TIME] = freeTime
        }
    }

    suspend fun replaceVipContacts(vips: List<VipContact>) {
        appContext.busyModeDataStore.edit { prefs ->
            prefs[KEY_VIP_LIST] = encodeVipContacts(vips)
        }
    }

    suspend fun replaceCallLogs(logs: List<ScreenedCallLog>) {
        appContext.busyModeDataStore.edit { prefs ->
            prefs[KEY_CALL_LOGS] = encodeCallLogs(logs.take(MAX_LOG_ENTRIES))
        }
    }

    companion object {
        private const val DEFAULT_REASON = "In a focused meeting"
        private const val DEFAULT_FREE_TIME = "in 45 minutes"
        private const val MAX_LOG_ENTRIES = 25

        private val KEY_BUSY_ENABLED = booleanPreferencesKey("busy_enabled")
        private val KEY_BUSY_REASON = stringPreferencesKey("busy_reason")
        private val KEY_FREE_TIME = stringPreferencesKey("free_time")
        private val KEY_VIP_LIST = stringPreferencesKey("vip_contacts_json")
        private val KEY_CALL_LOGS = stringPreferencesKey("call_logs_json")

        @Volatile
        private var instance: BusyModeManager? = null

        fun getInstance(context: Context): BusyModeManager {
            return instance ?: synchronized(this) {
                instance ?: BusyModeManager(context.applicationContext).also { instance = it }
            }
        }

        fun normalizeDigits(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            return raw.filter { it.isDigit() }
        }

        fun numbersMatch(first: String?, second: String?): Boolean {
            val d1 = normalizeDigits(first)
            val d2 = normalizeDigits(second)
            if (d1.isEmpty() || d2.isEmpty()) return false
            if (d1 == d2) return true
            if (d1.length >= 7 && d2.length >= 7) {
                val tailLen = minOf(10, d1.length, d2.length)
                return d1.takeLast(tailLen) == d2.takeLast(tailLen)
            }
            return false
        }

        fun findMatchingVip(callerNumber: String?, vips: List<VipContact>): VipContact? {
            if (callerNumber.isNullOrBlank()) return null
            return vips.firstOrNull { numbersMatch(it.phoneNumber, callerNumber) }
        }

        private fun encodeVipContacts(list: List<VipContact>): String {
            val array = JSONArray()
            list.forEach { vip ->
                array.put(
                    JSONObject().apply {
                        put("id", vip.id)
                        put("name", vip.name)
                        put("phoneNumber", vip.phoneNumber)
                    }
                )
            }
            return array.toString()
        }

        private fun decodeVipContacts(json: String?): List<VipContact> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                val array = JSONArray(json)
                buildList(array.length()) {
                    for (i in 0 until array.length()) {
                        val obj = array.getJSONObject(i)
                        add(
                            VipContact(
                                id = obj.optString("id", UUID.randomUUID().toString()),
                                name = obj.optString("name", ""),
                                phoneNumber = obj.optString("phoneNumber", "")
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        private fun encodeCallLogs(list: List<ScreenedCallLog>): String {
            val array = JSONArray()
            list.forEach { log ->
                array.put(
                    JSONObject().apply {
                        put("id", log.id)
                        put("phoneNumber", log.phoneNumber)
                        put("displayName", log.displayName ?: JSONObject.NULL)
                        put("timestampMillis", log.timestampMillis)
                        put("action", log.action.name)
                        put("replyMessage", log.replyMessage ?: JSONObject.NULL)
                        put("usedFallback", log.usedFallback)
                        put("errorNote", log.errorNote ?: JSONObject.NULL)
                    }
                )
            }
            return array.toString()
        }

        private fun decodeCallLogs(json: String?): List<ScreenedCallLog> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                val array = JSONArray(json)
                buildList(array.length()) {
                    for (i in 0 until array.length()) {
                        val obj = array.getJSONObject(i)
                        val actionName = obj.optString("action", ScreenedCallAction.DECLINED_AUTO_REPLIED.name)
                        val action = runCatching { ScreenedCallAction.valueOf(actionName) }
                            .getOrDefault(ScreenedCallAction.DECLINED_AUTO_REPLIED)
                        add(
                            ScreenedCallLog(
                                id = obj.optString("id", UUID.randomUUID().toString()),
                                phoneNumber = obj.optString("phoneNumber", ""),
                                displayName = obj.optString("displayName").takeIf {
                                    it.isNotBlank() && it != "null"
                                },
                                timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis()),
                                action = action,
                                replyMessage = obj.optString("replyMessage").takeIf {
                                    it.isNotBlank() && it != "null"
                                },
                                usedFallback = obj.optBoolean("usedFallback", false),
                                errorNote = obj.optString("errorNote").takeIf {
                                    it.isNotBlank() && it != "null"
                                }
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
