package com.bendourthe.milestone.sync.offers

import android.content.SharedPreferences
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Read progress only. A drained queue never proves inventory completeness or issuer enrollment. */
internal class OfferReadBatch(ids: List<String>, val remaining: Int) {
    val ids = ids.toList()
    override fun toString() = "OfferReadBatch(count=${ids.size}, remaining=$remaining)"
}

/** Frozen cycles keep newly inserted early entries from starving existing later work. */
internal class OfferReadContinuation(private val preferences: SharedPreferences) {
    suspend fun takeConnections(programId: String, currentHashes: Set<String>, limit: Int = 1): OfferReadBatch? {
        require(programId == "chase") { "Unsupported read cursor program" }
        return take("v1:program:$programId:connections", currentHashes, true, limit)
    }

    suspend fun takeAccounts(connection: Connection, currentHashes: Set<String>, manifestComplete: Boolean,
                             limit: Int = 1): OfferReadBatch? = take(prefix(connection.connectionId) + "accounts",
        currentHashes, manifestComplete, limit)

    suspend fun takeOffers(source: OfferSourceKey, card: CardKey, currentHashes: Set<String>, manifestComplete: Boolean,
                           limit: Int = 64, restart: Boolean = false): OfferReadBatch? {
        require(card.programId == source.programId && Regex("c_[0-9a-f]{16}").matches(card.cardId)) { "Invalid read cursor card" }
        return take(prefix(source.connectionId) + "offers:${card.programId}:${card.cardId}:${source.kind.name}:${source.accountHash}",
            currentHashes, manifestComplete, limit, restart)
    }

    private suspend fun take(key: String, currentHashes: Set<String>, complete: Boolean, limit: Int, restart: Boolean = false): OfferReadBatch? {
        require(limit in 1..250 && currentHashes.size <= 5000 && currentHashes.all { hash.matches(it) }) { "Invalid bounded read cursor" }
        val current = currentHashes.toSet()
        return withContext(Dispatchers.IO) {
            lock.withLock {
                val stored = try { if (restart) null else preferences.getString(key, null) } catch (_: ClassCastException) { return@withLock null }
                val pending = if (stored == null) current.sorted() else decode(stored) ?: return@withLock null
                val retained = if (complete) pending.filter { it in current } else pending
                val cycle = when {
                    retained.isEmpty() -> current.sorted()
                    !complete && retained.none { it in current } -> {
                        // This is read progress, not stored offer presence. Keep unseen pending work where the
                        // bounded queue permits, while allowing every currently readable row to make progress.
                        retained.take((5000 - current.size).coerceAtLeast(0)) + current.sorted()
                    }
                    else -> retained
                }
                val selected = cycle.filter { it in current }.take(limit)
                val selectedSet = selected.toSet()
                val remaining = cycle.filterNot { it in selectedSet }
                val encoded = JSONObject().put("version", 1).put("pending", JSONArray(remaining)).toString()
                if (!preferences.edit().putString(key, encoded).commit()) return@withLock null
                OfferReadBatch(selected, remaining.size)
            }
        }
    }

    suspend fun forgetConnection(connectionId: String): Boolean {
        require(Connection.isValidConnectionId(connectionId)) { "Invalid read cursor connection" }
        return withContext(Dispatchers.IO) {
            lock.withLock {
                val editor = preferences.edit()
                preferences.all.keys.filter { it.startsWith(prefix(connectionId)) }.forEach(editor::remove)
                editor.commit()
            }
        }
    }

    private fun decode(value: String): List<String>? {
        if (value.length > 400_000) return null
        return runCatching {
            val data = JSONObject(value)
            if (data.keys().asSequence().toSet() != setOf("version", "pending") || data.get("version") != 1) return null
            val array = data.getJSONArray("pending")
            if (array.length() > 5000) return null
            val values = (0 until array.length()).map { index ->
                (array.get(index) as? String)?.takeIf { hash.matches(it) } ?: return null
            }
            values.takeIf { it.distinct().size == it.size }
        }.getOrNull()
    }

    companion object {
        private val hash = Regex("[0-9a-f]{64}")
        private val lock = Mutex()
        private fun prefix(connection: String) = "v1:${connection.length}:$connection:"
    }
}
