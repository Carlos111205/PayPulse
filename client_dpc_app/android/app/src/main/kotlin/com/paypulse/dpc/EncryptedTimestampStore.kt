package com.paypulse.dpc

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Offline tamper-resilient timestamp storage backed by [EncryptedSharedPreferences].
 *
 * <p>Persists the last server-synchronized UTC epoch, monotonic [SystemClock.elapsedRealtime],
 * and the highest observed trusted timestamp so turning back the device's system clock
 * manually cannot postpone or bypass an overdue lock deadline.
 */
class EncryptedTimestampStore(private val context: Context) {

    companion object {
        private const val TAG = "PayPulseEncClock"
        private const val ENCRYPTED_PREFS_NAME = "paypulse_encrypted_clock"
        private const val KEY_SERVER_EPOCH_MS = "server_epoch_ms"
        private const val KEY_ELAPSED_REALTIME_MS = "elapsed_realtime_ms"
        private const val KEY_MAX_TRUSTED_EPOCH_MS = "max_trusted_epoch_ms"
        private const val KEY_NEXT_DUE_EPOCH_MS = "next_due_epoch_ms"
    }

    private val prefs: SharedPreferences by lazy { createPrefs() }

    private fun createPrefs(): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                ENCRYPTED_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (e: Exception) {
            Log.w(TAG, "EncryptedSharedPreferences unavailable; falling back to private prefs: ${e.message}")
            context.getSharedPreferences(ENCRYPTED_PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    @Synchronized
    fun sync(serverEpochMillis: Long, nextDueEpochMillis: Long? = null): Map<String, Any?> {
        val elapsedNow = SystemClock.elapsedRealtime()
        val prevMax = prefs.getLong(KEY_MAX_TRUSTED_EPOCH_MS, 0L)
        val trustedNow = maxOf(prevMax, serverEpochMillis)

        prefs.edit().apply {
            putLong(KEY_SERVER_EPOCH_MS, serverEpochMillis)
            putLong(KEY_ELAPSED_REALTIME_MS, elapsedNow)
            putLong(KEY_MAX_TRUSTED_EPOCH_MS, trustedNow)
            if (nextDueEpochMillis != null && nextDueEpochMillis > 0L) {
                putLong(KEY_NEXT_DUE_EPOCH_MS, nextDueEpochMillis)
            } else if (nextDueEpochMillis != null && nextDueEpochMillis <= 0L) {
                remove(KEY_NEXT_DUE_EPOCH_MS)
            }
        }.apply()

        return getStateInternal(trustedNow)
    }

    @Synchronized
    fun currentTrustedEpochMillis(): Long {
        val wall = System.currentTimeMillis()
        val maxTrusted = prefs.getLong(KEY_MAX_TRUSTED_EPOCH_MS, 0L)
        val serverEpoch = prefs.getLong(KEY_SERVER_EPOCH_MS, 0L)
        val recordedElapsed = prefs.getLong(KEY_ELAPSED_REALTIME_MS, 0L)
        val elapsedNow = SystemClock.elapsedRealtime()

        val monoDerived = if (serverEpoch > 0L && elapsedNow >= recordedElapsed) {
            serverEpoch + (elapsedNow - recordedElapsed)
        } else {
            0L
        }

        val trusted = maxOf(wall, maxTrusted, monoDerived)
        if (trusted > maxTrusted) {
            prefs.edit().putLong(KEY_MAX_TRUSTED_EPOCH_MS, trusted).apply()
        }
        return trusted
    }

    @Synchronized
    fun getState(): Map<String, Any?> {
        val trusted = currentTrustedEpochMillis()
        return getStateInternal(trusted)
    }

    private fun getStateInternal(trustedEpochMillis: Long): Map<String, Any?> {
        val serverEpoch = prefs.getLong(KEY_SERVER_EPOCH_MS, 0L)
        val nextDue = prefs.getLong(KEY_NEXT_DUE_EPOCH_MS, 0L)
        val wall = System.currentTimeMillis()
        val clockTampered = wall + 60_000L < trustedEpochMillis
        val isOverdue = nextDue > 0L && trustedEpochMillis > nextDue
        return mapOf(
            "serverEpochMillis" to if (serverEpoch > 0L) serverEpoch else null,
            "trustedEpochMillis" to trustedEpochMillis,
            "nextDueEpochMillis" to if (nextDue > 0L) nextDue else null,
            "isOverdue" to isOverdue,
            "clockTampered" to clockTampered,
        )
    }
}
