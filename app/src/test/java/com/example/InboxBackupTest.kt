package com.example

import com.example.domain.BackupPayloadCodec
import com.example.domain.EmailMessage
import com.example.domain.EmailMessageBackupItem
import com.example.domain.EmailRecord
import com.example.domain.MessageDeliveryStatus
import com.example.domain.MessageDirection
import com.example.domain.PhoneMessage
import com.example.domain.PhoneMessageBackupItem
import com.example.domain.PhoneNormalizer
import com.example.domain.PhoneRecord
import com.example.domain.VaultSnapshot
import com.example.security.CryptoManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InboxBackupTest {

    @Test
    fun `EmailMessage and PhoneMessage create maps match Firestore rules keysets with no is-prefixed booleans`() {
        val emailMsg = EmailMessage(
            messageId = "em_msg_1",
            emailAccountAddress = "Main@Example.com",
            peerAddress = "Support@Game.com",
            subject = "Receipt",
            body = "Order confirmed.",
            direction = MessageDirection.INBOUND.name,
            deliveryStatus = MessageDeliveryStatus.RECEIVED.name,
            messageRead = false,
            starred = true,
            sentAtMillis = 1_700_000_000_000L
        )
        val emailMap = emailMsg.toCreateMap()
        assertEquals(
            setOf(
                "messageId",
                "emailAccountAddress",
                "peerAddress",
                "subject",
                "body",
                "direction",
                "deliveryStatus",
                "messageRead",
                "starred",
                "sentAtMillis",
                "createdAt",
                "updatedAt"
            ),
            emailMap.keys
        )
        assertEquals("main@example.com", emailMap["emailAccountAddress"])
        assertEquals("support@game.com", emailMap["peerAddress"])
        assertFalse(emailMap["messageRead"] as Boolean)
        assertTrue(emailMap["starred"] as Boolean)

        val phoneMsg = PhoneMessage(
            messageId = "ph_msg_1",
            ownerPhoneNumber = "+8801712345678",
            peerNumber = "+14155552671",
            body = "Tournament ready!",
            direction = MessageDirection.OUTBOUND.name,
            deliveryStatus = MessageDeliveryStatus.SENT.name,
            messageRead = true,
            starred = false,
            sentAtMillis = 1_700_000_500_000L
        )
        val phoneMap = phoneMsg.toCreateMap()
        assertEquals(
            setOf(
                "messageId",
                "ownerPhoneNumber",
                "peerNumber",
                "body",
                "direction",
                "deliveryStatus",
                "messageRead",
                "starred",
                "sentAtMillis",
                "createdAt",
                "updatedAt"
            ),
            phoneMap.keys
        )
    }

    @Test
    fun `encrypted vault backup roundtrip and CSV export preserve all email and phone inbox histories`() {
        val crypto = CryptoManager(useInMemoryFallbackForTests = true)
        val snapshot = VaultSnapshot(
            version = 2,
            userUid = "u_inbox_1",
            emails = listOf(EmailRecord(id = "em_1", emailAddress = "vault@example.com")),
            phones = listOf(
                PhoneRecord(
                    phoneId = "ph_1",
                    lockId = PhoneNormalizer.deterministicLockId("u_inbox_1", "+8801712345678"),
                    normalizedNumber = "+8801712345678",
                    maskedNumber = "+88017****678"
                )
            ),
            emailMessages = listOf(
                EmailMessageBackupItem(
                    emailId = "em_1",
                    message = EmailMessage(
                        messageId = "m_e1",
                        emailAccountAddress = "vault@example.com",
                        peerAddress = "team@studio.com",
                        subject = "Permanent Mail",
                        body = "Saved forever in encrypted backup",
                        direction = MessageDirection.INBOUND.name,
                        deliveryStatus = MessageDeliveryStatus.RECEIVED.name,
                        messageRead = false,
                        starred = true,
                        sentAtMillis = 1_700_100_000_000L
                    )
                )
            ),
            phoneMessages = listOf(
                PhoneMessageBackupItem(
                    phoneId = "ph_1",
                    message = PhoneMessage(
                        messageId = "m_p1",
                        ownerPhoneNumber = "+8801712345678",
                        peerNumber = "+14155550199",
                        body = "Permanent SMS",
                        direction = MessageDirection.OUTBOUND.name,
                        deliveryStatus = MessageDeliveryStatus.SENT.name,
                        messageRead = true,
                        starred = false,
                        sentAtMillis = 1_700_200_000_000L
                    )
                )
            )
        )

        val json = BackupPayloadCodec.toJsonString(snapshot)
        val encrypted = crypto.encryptBytes(json.toByteArray(Charsets.UTF_8))
        val restored = BackupPayloadCodec.fromJsonString(String(crypto.decryptBytes(encrypted), Charsets.UTF_8))

        assertEquals(1, restored.emailMessages.size)
        assertEquals("em_1", restored.emailMessages.single().emailId)
        assertEquals("Permanent Mail", restored.emailMessages.single().message.subject)
        assertTrue(restored.emailMessages.single().message.starred)
        assertFalse(restored.emailMessages.single().message.messageRead)

        assertEquals(1, restored.phoneMessages.size)
        assertEquals("ph_1", restored.phoneMessages.single().phoneId)
        assertEquals("Permanent SMS", restored.phoneMessages.single().message.body)

        val csv = BackupPayloadCodec.toCsvString(snapshot)
        assertTrue(csv.contains("EMAIL_INBOX"))
        assertTrue(csv.contains("PHONE_INBOX"))
        assertTrue(csv.contains("Permanent Mail"))
        assertTrue(csv.contains("Permanent SMS"))
    }
}
