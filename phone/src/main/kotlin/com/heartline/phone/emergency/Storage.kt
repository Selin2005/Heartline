// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.emergency

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Entity(tableName = "emergency_contacts")
data class Directory(@PrimaryKey val id: Int = 1, val payload: ByteArray)

@Entity(tableName = "emergency_events")
data class Episode(
    @PrimaryKey val id: String,
    val at: Long,
    val signals: String,
    val phase: String,
    val revision: String,
    val due: Long,
    val boot: Int,
    val origin: String,
) {
    fun items(): List<Signal> = try {
        storedJson.decodeFromString<List<Signal>>(signals)
    } catch (_: kotlinx.serialization.SerializationException) {
        emptyList()
    }

    fun isTest() = items().singleOrNull()?.kind == Trigger.TEST
    fun canPrepare() = origin != "Location update" && (isTest() || items().let { signals ->
        signals.isNotEmpty() && signals.none { it.kind == Trigger.SAFE || it.kind == Trigger.TEST }
    })
}

@Entity(tableName = "emergency_delivery", primaryKeys = ["event", "person", "part"])
data class Receipt(val event: String, val person: String, val part: Int, val status: String)

@Dao
interface EmergencyDao {
    @Query("SELECT * FROM emergency_contacts LIMIT 1") suspend fun directory(): Directory?

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(directory: Directory)

    @Query("DELETE FROM emergency_contacts") suspend fun reset()

    @Query("SELECT * FROM emergency_events ORDER BY `at` DESC") fun history(): Flow<List<Episode>>

    @Query("SELECT * FROM emergency_delivery") fun receipts(): Flow<List<Receipt>>

    @Query("SELECT * FROM emergency_events WHERE id=:id") suspend fun event(id: String): Episode?

    @Query("SELECT * FROM emergency_events WHERE phase='Countdown' LIMIT 1")
    suspend fun pending(): Episode?

    @Query("SELECT * FROM emergency_events WHERE `at` >= :since")
    suspend fun recent(since: Long): List<Episode>

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(e: Episode): Long

    @Update suspend fun update(e: Episode)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun claim(parts: List<Receipt>): List<Long>

    @Query(
        "UPDATE emergency_delivery SET status=:status WHERE event=:id AND person=:person AND part=:part AND (status IN ('Unknown','Submitted') OR (status='Sent' AND :status='Delivered'))"
    )
    suspend fun result(id: String, person: String, part: Int, status: String): Int

    /** Only a final carrier delivery report can supersede Sent, never a delayed send callback. */
    @Query("UPDATE emergency_delivery SET status='Failed' WHERE event=:id AND person=:person AND part=:part AND status IN ('Unknown','Submitted','Sent')")
    suspend fun undeliverable(id: String, person: String, part: Int): Int

    @Query("UPDATE emergency_delivery SET status=:state WHERE event=:id AND person=:person AND status='Unknown'")
    suspend fun updateParts(id: String, person: String, state: String)

    @Query("DELETE FROM emergency_delivery WHERE event=:id AND person=:person AND part=-1")
    suspend fun removePlaceholder(id: String, person: String)

    @Query(
        "DELETE FROM emergency_delivery WHERE event IN (SELECT id FROM emergency_events WHERE `at` < :before)"
    )
    suspend fun prune(before: Long)

    @Query("SELECT * FROM emergency_delivery WHERE event=:id")
    suspend fun parts(id: String): List<Receipt>

    @Query("SELECT * FROM emergency_events WHERE phase IN ('Detected','Checking','Submitting','Waiting for settings') ORDER BY `at`")
    suspend fun unfinished(): List<Episode>

    @Query("DELETE FROM emergency_events WHERE id=:id AND phase='Detected'")
    suspend fun discard(id: String)

    @Query("SELECT * FROM emergency_events WHERE `at` >= :start AND `at` < :end ORDER BY `at` DESC")
    fun between(start: Long, end: Long): Flow<List<Episode>>

    @Query("DELETE FROM emergency_events") suspend fun clear()
}

private val storedJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

internal class MissingContactKey : java.security.GeneralSecurityException()
internal class InvalidContactData : java.security.GeneralSecurityException()

internal fun contactFailure(error: Throwable): String {
    if (error is kotlinx.coroutines.CancellationException) throw error
    return when (error) {
        is android.security.keystore.UserNotAuthenticatedException -> "Unlock your phone, then try again."
        is MissingContactKey, is android.security.keystore.KeyPermanentlyInvalidatedException ->
            "Android cannot access the original key for these contacts. Automatic SMS is unavailable."
        is InvalidContactData, is javax.crypto.AEADBadTagException, is kotlinx.serialization.SerializationException ->
            "The saved emergency settings could not be verified. No changes were made."
        is android.database.sqlite.SQLiteException -> "Cannot read emergency storage. Check free space and retry."
        is java.security.GeneralSecurityException, is java.security.ProviderException ->
            "Android secure storage is unavailable. Retry after restarting the phone."
        else -> "Could not load emergency settings. Retry or export diagnostic logs."
    }
}

object Vault {
    private const val ALIAS = "heartline.contacts.v1"

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun erase() = store().deleteEntry(ALIAS)

    private fun key(create: Boolean): SecretKey {
        (store().getKey(ALIAS, null) as? SecretKey)?.let {
            return it
        }
        if (!create) throw MissingContactKey()
        val spec =
            KeyGenParameterSpec.Builder(
                    ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    fun seal(p: Protection): Directory {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        val iv = cipher.iv
        if (iv.size != 12) throw InvalidContactData()
        val sealed = Directory(payload = iv + cipher.doFinal(storedJson.encodeToString(p).encodeToByteArray()))
        if (open(sealed) != p) throw InvalidContactData()
        return sealed
    }

    fun open(d: Directory?): Protection {
        val b = d?.payload ?: return Protection()
        if (b.size < 28) throw InvalidContactData()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, b, 0, 12))
        return storedJson.decodeFromString(cipher.doFinal(b, 12, b.size - 12).decodeToString())
    }
}
