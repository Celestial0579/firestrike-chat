// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.repository

import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.api.OwuiApi
import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.auth.ProxyHandler
import io.github.celestial0579.owuiclient.data.dto.AccessGrantDto
import io.github.celestial0579.owuiclient.data.dto.FolderDetails
import io.github.celestial0579.owuiclient.data.dto.FolderDto
import io.github.celestial0579.owuiclient.data.dto.GroupDto
import io.github.celestial0579.owuiclient.data.dto.UserInfoDto
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Who can see and write in an access list entry: users, groups and teams. */
enum class PrincipalType(val wire: String) {
    USER("user"),
    GROUP("group"),
    TEAM("team"),
    ;

    companion object {
        fun fromWire(value: String): PrincipalType? = entries.firstOrNull { it.wire == value }
    }
}

/** One named user, group or team of an access list; [write] includes read. */
data class NamedAccess(val type: PrincipalType, val id: String, val write: Boolean) {
    val key: String get() = type.wire + ":" + id
}

/** Display name of a user, group or team; [detail] is the e-mail address of a user. */
data class PrincipalName(val name: String, val detail: String? = null)

/**
 * What people who open a shared chat or a chat in a shared folder may do, like the web app's
 * "Sharing mode": a copy only, or replies in the original chat.
 */
enum class ShareMode(val wire: String?) {
    CLONE_ONLY(null),
    ALLOW_REPLIES("continue"),
    ;

    companion object {
        fun fromWire(value: String?): ShareMode = if (value == ALLOW_REPLIES.wire) ALLOW_REPLIES else CLONE_ONLY
    }
}

/**
 * Named grants (users, groups, teams) with the web app's AccessControl rules: write access is
 * stored as a read plus a write grant; wildcard grants (`user:*`, `anyone:*`) are left alone.
 */
object NamedGrants {
    private const val WILDCARD = "*"
    private const val READ = "read"
    private const val WRITE = "write"

    /** Named entries in the order they first appear. */
    fun entries(grants: List<AccessGrantDto>): List<NamedAccess> {
        val out = LinkedHashMap<String, NamedAccess>()
        for (g in grants) {
            if (g.principalId == WILDCARD || g.principalId.isBlank()) continue
            val type = PrincipalType.fromWire(g.principalType) ?: continue
            val key = type.wire + ":" + g.principalId
            val write = g.permission == WRITE
            val before = out[key]
            out[key] = NamedAccess(type, g.principalId, write || before?.write == true)
        }
        return out.values.toList()
    }

    fun has(grants: List<AccessGrantDto>, type: PrincipalType, id: String): Boolean =
        grants.any { it.principalType == type.wire && it.principalId == id }

    /** Adds [type]/[id] (no-op when present); [write] adds read and write like the web app. */
    fun add(grants: List<AccessGrantDto>, type: PrincipalType, id: String, write: Boolean): List<AccessGrantDto> {
        if (id.isBlank() || id == WILDCARD || has(grants, type, id)) return grants
        val added = if (write) {
            listOf(AccessGrantDto(type.wire, id, READ), AccessGrantDto(type.wire, id, WRITE))
        } else {
            listOf(AccessGrantDto(type.wire, id, READ))
        }
        return grants + added
    }

    /** Removes every grant of [type]/[id]. */
    fun remove(grants: List<AccessGrantDto>, type: PrincipalType, id: String): List<AccessGrantDto> =
        grants.filterNot { it.principalType == type.wire && it.principalId == id }

    /** Switches [type]/[id] between read and read+write. */
    fun setWrite(grants: List<AccessGrantDto>, type: PrincipalType, id: String, write: Boolean): List<AccessGrantDto> {
        val withoutWrite = grants.filterNot { it.principalType == type.wire && it.principalId == id && it.permission == WRITE }
        if (!write) return withoutWrite
        val hasRead = withoutWrite.any { it.principalType == type.wire && it.principalId == id && it.permission == READ }
        val read = if (hasRead) emptyList() else listOf(AccessGrantDto(type.wire, id, READ))
        return withoutWrite + read + AccessGrantDto(type.wire, id, WRITE)
    }
}

/**
 * The parts of a folder's `data` the app edits, as in the web app's folder modal: description,
 * system prompt (applied by the server to every chat in the folder) and knowledge (`files`,
 * kept as the raw entries the web app stores).
 */
data class FolderSettings(
    val description: String = "",
    val systemPrompt: String = "",
    val files: List<JsonObject> = emptyList(),
) {
    /** `data` for `POST /api/v1/folders/{id}/update`; the description is trimmed like the web app does. */
    fun dataJson(): JsonObject = buildJsonObject {
        put("description", description.trim())
        put("system_prompt", systemPrompt)
        put("files", JsonArray(files))
    }

    companion object {
        fun of(details: FolderDetails): FolderSettings {
            val data = details.data
            return FolderSettings(
                description = data?.str("description").orEmpty(),
                systemPrompt = data?.str("system_prompt").orEmpty(),
                files = (data?.get("files") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty(),
            )
        }

        /** Shown name of a knowledge entry (knowledge base, file, note). */
        fun label(entry: JsonObject): String =
            entry.str("name")?.takeIf { it.isNotBlank() }
                ?: entry.obj("meta")?.str("name")?.takeIf { it.isNotBlank() }
                ?: entry.obj("file")?.str("filename")?.takeIf { it.isNotBlank() }
                ?: entry.str("id").orEmpty()

        /** Same entry: same `type` and `id`, like the web app's knowledge picker checks. */
        fun sameEntry(a: JsonObject, b: JsonObject): Boolean = a.str("type") == b.str("type") && a.str("id") == b.str("id")
    }
}

/**
 * Which folders belong to the signed-in user. The folder list carries `user_id` but the app does
 * not always know its own id (API keys cannot read `/api/v1/auths/`): own folders that are not
 * shared have no `owner_name`, so their `user_id` is the user's id. If every own folder is shared,
 * the owner name is compared with the signed-in user's name instead.
 */
object FolderOwnership {
    fun ownerId(folders: List<FolderDto>, myName: String?): String? =
        folders.firstOrNull { it.ownerName == null && !it.userId.isNullOrBlank() }?.userId
            ?: myName?.takeIf { it.isNotBlank() }?.let { name -> folders.firstOrNull { it.ownerName == name }?.userId }

    fun ownedIds(folders: List<FolderDto>, myName: String?): Set<String> {
        val me = ownerId(folders, myName)
        return folders.filter { it.ownerName == null || (me != null && it.userId == me) }.map { it.id }.toSet()
    }
}

/**
 * People and groups to share chats and folders with, as the web app's access picker offers them.
 * Names of users and groups in access lists are looked up once and kept in memory.
 */
class SharingRepository(
    private val api: OwuiApi,
    private val proxy: ProxyHandler,
) {
    private val names = ConcurrentHashMap<String, PrincipalName>()

    /** First page (30) of users matching [query] by name or e-mail. */
    suspend fun searchUsers(query: String): List<UserInfoDto> = proxy.run { api.searchUsers(query, 1) }.users

    /** Groups the user may share with. */
    suspend fun shareGroups(): List<GroupDto> {
        val groups = proxy.run { api.shareGroups() }
        for (g in groups) names[PrincipalType.GROUP.wire + ":" + g.id] = PrincipalName(g.name.ifBlank { g.id })
        return groups
    }

    /** Remembers names the picker already knows (users found by the search). */
    fun remember(user: UserInfoDto) {
        names[PrincipalType.USER.wire + ":" + user.id] = PrincipalName(user.name.ifBlank { user.id }, user.email)
    }

    /**
     * Names of the named entries, by [NamedAccess.key]. Users and groups the server does not
     * resolve (deleted, or not visible) are left out; teams are never looked up.
     */
    suspend fun names(entries: List<NamedAccess>): Map<String, PrincipalName> {
        for (e in entries) {
            if (names.containsKey(e.key)) continue
            val name: PrincipalName? = try {
                when (e.type) {
                    PrincipalType.USER -> proxy.run { api.userInfo(e.id) }.let { PrincipalName(it.name.ifBlank { it.id }, it.email) }
                    PrincipalType.GROUP -> proxy.run { api.groupInfo(e.id) }.let { PrincipalName(it.name.ifBlank { it.id }) }
                    PrincipalType.TEAM -> null
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: ApiException.Http) {
                null
            } catch (ex: ApiException.Unauthorized) {
                null
            }
            if (name != null) names[e.key] = name
        }
        return entries.mapNotNull { e -> names[e.key]?.let { e.key to it } }.toMap()
    }

    /** Forget the names (other server or account). */
    fun reset() {
        names.clear()
    }
}
