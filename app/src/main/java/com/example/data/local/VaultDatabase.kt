package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "encrypted_accounts")
data class EncryptedAccountEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val serialNumber: String,
    val referenceNumber: Long,
    val encryptedPayload: String,
    val status: String,
    val updatedAtMillis: Long
)

@Entity(tableName = "encrypted_emails")
data class EncryptedEmailEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val category: String,
    val status: String,
    val encryptedPayload: String,
    val updatedAtMillis: Long
)

@Entity(tableName = "encrypted_phones")
data class EncryptedPhoneEntity(
    @PrimaryKey val phoneId: String,
    val userId: String,
    val lockId: String,
    val countryCode: String,
    val category: String,
    val status: String,
    val encryptedPayload: String,
    val verifiedAtMillis: Long?,
    val updatedAtMillis: Long
)

@Entity(tableName = "encrypted_transactions")
data class EncryptedTransactionEntity(
    @PrimaryKey val transactionId: String,
    val userId: String,
    val type: String,
    val dateMillis: Long,
    val verifiedProfit: Boolean,
    val encryptedPayload: String,
    val updatedAtMillis: Long
)

@Entity(tableName = "local_backups")
data class LocalBackupEntity(
    @PrimaryKey val backupId: String,
    val userId: String,
    val version: Long,
    val filePath: String,
    val checksumSha256: String,
    val recordCount: Long,
    val encryptedSizeBytes: Long,
    val status: String,
    val createdAtMillis: Long
)

@Entity(tableName = "encrypted_email_messages")
data class EncryptedEmailMessageEntity(
    @PrimaryKey val messageId: String,
    val userId: String,
    val emailId: String,
    val direction: String,
    val deliveryStatus: String,
    val messageRead: Boolean,
    val starred: Boolean,
    val sentAtMillis: Long,
    val encryptedPayload: String
)

@Entity(tableName = "encrypted_phone_messages")
data class EncryptedPhoneMessageEntity(
    @PrimaryKey val messageId: String,
    val userId: String,
    val phoneId: String,
    val direction: String,
    val deliveryStatus: String,
    val messageRead: Boolean,
    val starred: Boolean,
    val sentAtMillis: Long,
    val encryptedPayload: String
)

@Dao
interface VaultLocalDao {
    @Query("SELECT * FROM encrypted_accounts WHERE userId = :userId ORDER BY referenceNumber DESC")
    fun observeAccounts(userId: String): Flow<List<EncryptedAccountEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAccounts(items: List<EncryptedAccountEntity>)

    @Query("DELETE FROM encrypted_accounts WHERE userId = :userId")
    suspend fun clearAccounts(userId: String)

    @Query("SELECT * FROM encrypted_emails WHERE userId = :userId ORDER BY updatedAtMillis DESC")
    fun observeEmails(userId: String): Flow<List<EncryptedEmailEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEmails(items: List<EncryptedEmailEntity>)

    @Query("DELETE FROM encrypted_emails WHERE userId = :userId")
    suspend fun clearEmails(userId: String)

    @Query("SELECT * FROM encrypted_phones WHERE userId = :userId ORDER BY updatedAtMillis DESC LIMIT :limit")
    fun observeRecentPhones(userId: String, limit: Int = 50): Flow<List<EncryptedPhoneEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPhone(item: EncryptedPhoneEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPhones(items: List<EncryptedPhoneEntity>)

    @Query("DELETE FROM encrypted_phones WHERE userId = :userId AND phoneId = :phoneId")
    suspend fun deletePhone(userId: String, phoneId: String)

    @Query("SELECT * FROM encrypted_transactions WHERE userId = :userId ORDER BY dateMillis DESC")
    fun observeTransactions(userId: String): Flow<List<EncryptedTransactionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTransactions(items: List<EncryptedTransactionEntity>)

    @Query("DELETE FROM encrypted_transactions WHERE userId = :userId")
    suspend fun clearTransactions(userId: String)

    @Query("SELECT * FROM local_backups WHERE userId = :userId ORDER BY createdAtMillis DESC")
    fun observeLocalBackups(userId: String): Flow<List<LocalBackupEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBackup(backup: LocalBackupEntity)

    @Query("SELECT * FROM encrypted_email_messages WHERE userId = :userId AND emailId = :emailId ORDER BY sentAtMillis DESC")
    fun observeEmailMessages(userId: String, emailId: String): Flow<List<EncryptedEmailMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEmailMessages(items: List<EncryptedEmailMessageEntity>)

    @Query("DELETE FROM encrypted_email_messages WHERE userId = :userId AND emailId = :emailId")
    suspend fun clearEmailInbox(userId: String, emailId: String)

    @Query("SELECT * FROM encrypted_phone_messages WHERE userId = :userId AND phoneId = :phoneId ORDER BY sentAtMillis DESC")
    fun observePhoneMessages(userId: String, phoneId: String): Flow<List<EncryptedPhoneMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPhoneMessages(items: List<EncryptedPhoneMessageEntity>)

    @Query("DELETE FROM encrypted_phone_messages WHERE userId = :userId AND phoneId = :phoneId")
    suspend fun clearPhoneInbox(userId: String, phoneId: String)

    @Query("DELETE FROM encrypted_accounts WHERE userId = :userId")
    suspend fun purgeAccounts(userId: String)

    @Query("DELETE FROM encrypted_emails WHERE userId = :userId")
    suspend fun purgeEmails(userId: String)

    @Query("DELETE FROM encrypted_phones WHERE userId = :userId")
    suspend fun purgePhones(userId: String)

    @Query("DELETE FROM encrypted_transactions WHERE userId = :userId")
    suspend fun purgeTransactions(userId: String)

    @Query("DELETE FROM local_backups WHERE userId = :userId")
    suspend fun purgeBackups(userId: String)

    @Query("DELETE FROM encrypted_email_messages WHERE userId = :userId")
    suspend fun purgeEmailMessages(userId: String)

    @Query("DELETE FROM encrypted_phone_messages WHERE userId = :userId")
    suspend fun purgePhoneMessages(userId: String)
}

@Database(
    entities = [
        EncryptedAccountEntity::class,
        EncryptedEmailEntity::class,
        EncryptedPhoneEntity::class,
        EncryptedTransactionEntity::class,
        LocalBackupEntity::class,
        EncryptedEmailMessageEntity::class,
        EncryptedPhoneMessageEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun vaultDao(): VaultLocalDao

    companion object {
        @Volatile
        private var INSTANCE: VaultDatabase? = null

        fun getInstance(context: Context): VaultDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VaultDatabase::class.java,
                    "neon_vault_encrypted_cache.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
