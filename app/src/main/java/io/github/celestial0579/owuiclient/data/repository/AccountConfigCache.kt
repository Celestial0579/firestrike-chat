// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.repository

/**
 * One cached server answer that depends on the sign-in (Open WebUI's `/api/config` shows its
 * feature switches only to signed-in sessions). The entry counts only for the same server AND
 * the same account ([io.github.celestial0579.owuiclient.data.auth.accountKey]) and for [ttlMs];
 * [fresh] skips it. A failed load (null) is never cached.
 */
class AccountConfigCache<T : Any>(
    private val ttlMs: Long,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Entry<T>(val server: String, val account: String?, val loadedAt: Long, val value: T)

    @Volatile
    private var entry: Entry<T>? = null

    suspend fun get(server: String, account: String?, fresh: Boolean = false, load: suspend () -> T?): T? {
        val now = clock()
        val e = entry
        if (!fresh && e != null && e.server == server && e.account == account && now - e.loadedAt < ttlMs) return e.value
        val value = load() ?: return null
        entry = Entry(server, account, now, value)
        return value
    }

    fun clear() {
        entry = null
    }
}
