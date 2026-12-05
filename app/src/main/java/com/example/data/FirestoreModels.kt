package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserSettingsDoc(
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    val busyEnabled: Boolean = false,
    val busyReason: String = "In a focused meeting",
    val freeTime: String = "in 45 minutes",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VipContactDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val phoneNumber: String = "",
    val normalizedDigits: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toDomain(): VipContact = VipContact(
        id = id,
        name = name,
        phoneNumber = phoneNumber
    )
}

@Keep
@IgnoreExtraProperties
data class CallLogDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val phoneNumber: String = "",
    val displayName: String? = null,
    val action: String = ScreenedCallAction.DECLINED_AUTO_REPLIED.name,
    val replyMessage: String? = null,
    val usedFallback: Boolean = false,
    val errorNote: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun toDomain(): ScreenedCallLog {
        val parsedAction = enumValues<ScreenedCallAction>()
            .firstOrNull { it.name == action }
            ?: ScreenedCallAction.DECLINED_AUTO_REPLIED
        return ScreenedCallLog(
            id = id,
            phoneNumber = phoneNumber,
            displayName = displayName,
            timestampMillis = createdAt?.toDate()?.time ?: System.currentTimeMillis(),
            action = parsedAction,
            replyMessage = replyMessage,
            usedFallback = usedFallback,
            errorNote = errorNote
        )
    }
}
