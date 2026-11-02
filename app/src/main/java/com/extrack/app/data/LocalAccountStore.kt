package com.extrack.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class UserProfile(val id: String, val name: String, val email: String)

/** Stores local sign-in credentials. Passwords are salted PBKDF2 hashes, never plaintext. */
class LocalAccountStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE users (
                user_id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                email TEXT NOT NULL COLLATE NOCASE UNIQUE,
                password_salt BLOB NOT NULL,
                password_hash BLOB NOT NULL,
                created_at INTEGER NOT NULL
            )""".trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun register(name: String, email: String, password: CharArray): UserProfile? {
        val normalizedEmail = email.trim().lowercase()
        val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
        val hash = derivePasswordHash(password, salt)
        val db = writableDatabase
        val userId = if (db.rawQuery("SELECT 1 FROM users LIMIT 1", null).use { !it.moveToFirst() }) {
            // The first account adopts the existing local database so an app update keeps its data.
            LEGACY_USER_ID
        } else {
            UUID.randomUUID().toString()
        }
        val values = ContentValues().apply {
            put("user_id", userId)
            put("name", name.trim())
            put("email", normalizedEmail)
            put("password_salt", salt)
            put("password_hash", hash)
            put("created_at", System.currentTimeMillis())
        }
        val result = db.insertWithOnConflict("users", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        password.fill('\u0000')
        if (result == -1L) return null
        return UserProfile(userId, name.trim(), normalizedEmail)
    }

    fun authenticate(email: String, password: CharArray): UserProfile? {
        val normalizedEmail = email.trim().lowercase()
        val profile = readableDatabase.rawQuery(
            "SELECT user_id, name, email, password_salt, password_hash FROM users WHERE email = ? COLLATE NOCASE",
            arrayOf(normalizedEmail)
        ).use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val salt = cursor.getBlob(3)
            val expectedHash = cursor.getBlob(4)
            val actualHash = derivePasswordHash(password, salt)
            if (!MessageDigest.isEqual(expectedHash, actualHash)) return@use null
            UserProfile(cursor.getString(0), cursor.getString(1), cursor.getString(2))
        }
        password.fill('\u0000')
        return profile
    }

    fun getProfile(userId: String): UserProfile? = readableDatabase.rawQuery(
        "SELECT user_id, name, email FROM users WHERE user_id = ?",
        arrayOf(userId)
    ).use { cursor ->
        if (!cursor.moveToFirst()) null
        else UserProfile(cursor.getString(0), cursor.getString(1), cursor.getString(2))
    }

    fun getProfileByEmail(email: String): UserProfile? = readableDatabase.rawQuery(
        "SELECT user_id, name, email FROM users WHERE email = ? COLLATE NOCASE",
        arrayOf(email.trim())
    ).use { cursor ->
        if (!cursor.moveToFirst()) null
        else UserProfile(cursor.getString(0), cursor.getString(1), cursor.getString(2))
    }

    private fun derivePasswordHash(password: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, PBKDF2_ITERATIONS, HASH_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec)
                .encoded
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        private const val DATABASE_NAME = "extrack_accounts.db"
        private const val DATABASE_VERSION = 1
        private const val LEGACY_USER_ID = "legacy"
        private const val SALT_BYTES = 16
        private const val HASH_BITS = 256
        private const val PBKDF2_ITERATIONS = 120_000
    }
}
