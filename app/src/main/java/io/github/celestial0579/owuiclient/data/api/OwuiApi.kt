// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import io.github.celestial0579.owuiclient.data.dto.AccessGrantDto
import io.github.celestial0579.owuiclient.data.dto.ApiKeyResponse
import io.github.celestial0579.owuiclient.data.dto.AuthTokenResponse
import io.github.celestial0579.owuiclient.data.dto.ChatInfo
import io.github.celestial0579.owuiclient.data.dto.ChatListItem
import io.github.celestial0579.owuiclient.data.dto.ChatResponse
import io.github.celestial0579.owuiclient.data.dto.ComposerConfig
import io.github.celestial0579.owuiclient.data.dto.CreateSessionRequest
import io.github.celestial0579.owuiclient.data.dto.CurrentUser
import io.github.celestial0579.owuiclient.data.dto.DeviceLoginExchangeRequest
import io.github.celestial0579.owuiclient.data.dto.DeviceLoginRequest
import io.github.celestial0579.owuiclient.data.dto.DeviceLoginRequestResponse
import io.github.celestial0579.owuiclient.data.dto.FolderChatsPage
import io.github.celestial0579.owuiclient.data.dto.FolderDetails
import io.github.celestial0579.owuiclient.data.dto.FolderDto
import io.github.celestial0579.owuiclient.data.dto.GroupDto
import io.github.celestial0579.owuiclient.data.dto.FileProcessStatus
import io.github.celestial0579.owuiclient.data.dto.KnowledgeListResponse
import io.github.celestial0579.owuiclient.data.dto.FeedbackForm
import io.github.celestial0579.owuiclient.data.dto.FeedbackResponse
import io.github.celestial0579.owuiclient.data.dto.LdapRequest
import io.github.celestial0579.owuiclient.data.dto.MfaVerifyRequest
import io.github.celestial0579.owuiclient.data.dto.NoteListResponse
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import io.github.celestial0579.owuiclient.data.dto.ModelsResponse
import io.github.celestial0579.owuiclient.data.dto.RefreshSessionRequest
import io.github.celestial0579.owuiclient.data.dto.ServerConfig
import io.github.celestial0579.owuiclient.data.dto.SharedChatDto
import io.github.celestial0579.owuiclient.data.dto.SigninRequest
import io.github.celestial0579.owuiclient.data.dto.TagDto
import io.github.celestial0579.owuiclient.data.dto.ToolDto
import io.github.celestial0579.owuiclient.data.dto.TranscriptionResponse
import io.github.celestial0579.owuiclient.data.dto.UserInfoDto
import io.github.celestial0579.owuiclient.data.dto.UserSearchPage
import io.github.celestial0579.owuiclient.data.dto.VoiceDto
import io.github.celestial0579.owuiclient.data.dto.VoicesResponse
import io.github.celestial0579.owuiclient.data.settings.AppSettings
import io.github.celestial0579.owuiclient.data.socket.EngineIo
import io.github.celestial0579.owuiclient.data.socket.SocketTransport
import io.github.celestial0579.owuiclient.data.sse.ChatStreamDecoder
import io.github.celestial0579.owuiclient.data.sse.ChatStreamEvent
import io.github.celestial0579.owuiclient.data.sse.SseParser
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

enum class ProbeResult { OK, PROXY, ERROR }

/**
 * Open WebUI HTTP API (v0.14.x, tolerant to older servers). Never logs credentials or content.
 * Redirects are not followed automatically so that forward-auth proxies stay visible.
 */
class OwuiApi(
    private val settings: () -> AppSettings,
    cookieJar: CookieJar,
    tokenProvider: TokenProvider,
    userAgent: String,
) {
    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val defaultHeaders = DefaultHeadersInterceptor(userAgent)
    private val proxyDetect = ProxyDetectInterceptor()
    private val redirects = SameHostRedirectInterceptor()

    /** Without stored credentials (config, sign-in, session refresh, probes). */
    private val plainClient: OkHttpClient = baseClient.newBuilder()
        .addInterceptor(defaultHeaders)
        .addInterceptor(proxyDetect)
        .addInterceptor(redirects)
        .build()

    private val authClient: OkHttpClient = baseClient.newBuilder()
        .addInterceptor(defaultHeaders)
        .addInterceptor(AuthInterceptor(tokenProvider) { settings().server })
        .addInterceptor(proxyDetect)
        .addInterceptor(redirects)
        .build()

    private val streamClient: OkHttpClient = authClient.newBuilder()
        .readTimeout(5, TimeUnit.MINUTES)
        .build()

    /** Transcription and speech synthesis can take a while on small servers. */
    private val audioClient: OkHttpClient = authClient.newBuilder()
        .readTimeout(2, TimeUnit.MINUTES)
        .writeTimeout(2, TimeUnit.MINUTES)
        .build()

    fun requireServer(): ServerUrl {
        val s = settings()
        val server = s.server ?: throw ApiException.NoServer()
        if (!server.isHttps && !s.httpAccepted) throw ApiException.InsecureHttpNotAccepted()
        return server
    }

    // ---------------------------------------------------------------- config / probe

    suspend fun getConfig(authenticated: Boolean = false): ServerConfig =
        call(
            ServerConfig.serializer(),
            request("/api/config", noAuth = !authenticated),
            if (authenticated) authClient else plainClient,
        )

    /** Is the configured server reachable as Open WebUI, or does a proxy still demand a login? */
    suspend fun probe(): ProbeResult = withContext(Dispatchers.IO) {
        val req = try {
            request("/api/config", noAuth = true).build()
        } catch (e: ApiException) {
            return@withContext ProbeResult.ERROR
        }
        try {
            plainClient.newCall(req).execute().use { r ->
                val ct = r.header("Content-Type").orEmpty()
                if (r.isSuccessful && ct.contains("json", ignoreCase = true)) ProbeResult.OK else ProbeResult.ERROR
            }
        } catch (e: ProxyLoginRequiredException) {
            ProbeResult.PROXY
        } catch (e: IOException) {
            ProbeResult.ERROR
        }
    }

    // ---------------------------------------------------------------- authentication

    suspend fun signin(email: String, password: String): AuthTokenResponse =
        call(AuthTokenResponse.serializer(), post("/api/v1/auths/signin", encode(SigninRequest.serializer(), SigninRequest(email, password))), plainClient)

    suspend fun ldapSignin(user: String, password: String): AuthTokenResponse =
        call(AuthTokenResponse.serializer(), post("/api/v1/auths/ldap", encode(LdapRequest.serializer(), LdapRequest(user, password))), plainClient)

    suspend fun verifyMfa(challengeToken: String, code: String, recovery: Boolean): AuthTokenResponse =
        call(
            AuthTokenResponse.serializer(),
            post("/api/v1/auths/mfa/verify", encode(MfaVerifyRequest.serializer(), MfaVerifyRequest(challengeToken, code, recovery))),
            plainClient,
        )

    /** Upgrade a fresh sign-in token to a renewable native session (`POST /api/v1/auths/sessions`). */
    suspend fun createNativeSession(token: String, name: String): AuthTokenResponse =
        call(
            AuthTokenResponse.serializer(),
            post("/api/v1/auths/sessions", encode(CreateSessionRequest.serializer(), CreateSessionRequest(name)), bearer = token),
            plainClient,
        )

    /** Blocking; used by the session manager from OkHttp threads. */
    fun refreshSessionBlocking(refreshToken: String, requestId: String): AuthTokenResponse {
        val req = post(
            "/api/v1/auths/sessions/refresh",
            encode(RefreshSessionRequest.serializer(), RefreshSessionRequest(refreshToken, requestId)),
        ).build()
        return decode(AuthTokenResponse.serializer(), executeBlocking(plainClient, req))
    }

    suspend fun createDeviceLogin(body: DeviceLoginRequest): DeviceLoginRequestResponse =
        call(
            DeviceLoginRequestResponse.serializer(),
            post("/api/v1/auths/sessions/requests", encode(DeviceLoginRequest.serializer(), body)),
            plainClient,
        )

    suspend fun exchangeDeviceLogin(body: DeviceLoginExchangeRequest): AuthTokenResponse =
        call(
            AuthTokenResponse.serializer(),
            post("/api/v1/auths/sessions/exchange", encode(DeviceLoginExchangeRequest.serializer(), body)),
            plainClient,
        )

    /** `GET /api/v1/auths/` (JWT only; API keys get 403). */
    suspend fun currentUser(bearer: String? = null): CurrentUser =
        call(CurrentUser.serializer(), request("/api/v1/auths/", bearer = bearer), authClient)

    suspend fun createApiKey(bearer: String? = null): ApiKeyResponse =
        call(ApiKeyResponse.serializer(), post("/api/v1/auths/api_key", "{}", bearer = bearer), authClient)

    suspend fun signout() {
        execute(authClient, post("/api/v1/auths/signout", "{}").build())
    }

    // ---------------------------------------------------------------- models

    suspend fun models(bearer: String? = null): List<ModelDto> =
        call(ModelsResponse.serializer(), request("/api/models", bearer = bearer), authClient).data

    /**
     * Model avatar bytes. Returns null when the model definitely has no usable image (404, a
     * non-image or SVG answer, or an image over [MAX_IMAGE_BYTES]). Throws for temporary
     * failures (network, TLS, proxy login, 401/403/5xx) so that callers do not remember them.
     */
    suspend fun modelImage(modelId: String): ByteArray? = withContext(Dispatchers.IO) {
        val req = request("/api/v1/models/model/profile/image?id=${q(modelId)}")
            .header("Accept", "image/*")
            .build()
        try {
            authClient.newCall(req).execute().use { r ->
                if (r.code == 404) return@use null
                if (!r.isSuccessful) throw httpError(r.code, "", r.sentApiKey())
                val ct = r.header("Content-Type").orEmpty()
                if (!ct.startsWith("image/") || ct.contains("svg")) return@use null
                val body = r.body ?: return@use null
                if (body.contentLength() > MAX_IMAGE_BYTES) return@use null
                val source = body.source()
                // request() buffers up to the limit; more data than that means "too large".
                if (source.request(MAX_IMAGE_BYTES + 1)) return@use null
                source.buffer.readByteArray()
            }
        } catch (e: ProxyLoginRequiredException) {
            throw e
        } catch (e: SSLException) {
            throw ApiException.Tls(e)
        } catch (e: IOException) {
            throw ApiException.Network(e)
        }
    }

    // ---------------------------------------------------------------- chats

    /**
     * One page of the chat list. `include_folders=true`: the server otherwise hides every chat
     * that sits in a folder, and the app has no folder view. Pinned chats come from [pinnedChats].
     */
    suspend fun listChats(page: Int): List<ChatListItem> =
        call(
            ListSerializer(ChatListItem.serializer()),
            request("/api/v1/chats/?page=$page&include_folders=true"),
            authClient,
        )

    suspend fun pinnedChats(): List<ChatListItem> =
        call(ListSerializer(ChatListItem.serializer()), request("/api/v1/chats/pinned"), authClient)

    suspend fun getChat(id: String): ChatResponse =
        call(ChatResponse.serializer(), request("/api/v1/chats/${p(id)}"), authClient)

    suspend fun createChat(body: JsonObject): ChatResponse =
        call(ChatResponse.serializer(), post("/api/v1/chats/new", body.toString()), authClient)

    suspend fun updateChat(id: String, body: JsonObject): ChatResponse =
        call(ChatResponse.serializer(), post("/api/v1/chats/${p(id)}", body.toString()), authClient)

    suspend fun deleteChat(id: String) {
        execute(authClient, request("/api/v1/chats/${p(id)}").delete().build())
    }

    suspend fun togglePin(id: String) {
        execute(authClient, post("/api/v1/chats/${p(id)}/pin", "{}").build())
    }

    suspend fun toggleArchive(id: String) {
        execute(authClient, post("/api/v1/chats/${p(id)}/archive", "{}").build())
    }

    // --- folders, tags, sharing ---
    // All of these accept API keys (get_verified_user); with endpoint restrictions the key needs
    // the prefixes /api/v1/chats and /api/v1/folders. Folders can be disabled by the admin
    // (folders.enable, features.folders): the server then answers 403.

    /** Own folders plus folders shared with the user (`GET /api/v1/folders/`). */
    suspend fun folders(): List<FolderDto> =
        call(ListSerializer(FolderDto.serializer()), request("/api/v1/folders/"), authClient)

    /** `POST /api/v1/folders/` (FolderForm forbids extra keys). The server may answer `null`. */
    suspend fun createFolder(name: String, parentId: String?): FolderDto? {
        val body = buildJsonObject {
            put("name", name)
            put("parent_id", parentId?.let { JsonPrimitive(it) } ?: JsonNull)
        }
        return call(FolderDto.serializer().nullable, post("/api/v1/folders/", body.toString()), authClient)
    }

    /** Rename (`POST /api/v1/folders/{id}/update`, FolderUpdateForm). */
    suspend fun renameFolder(id: String, name: String) {
        val body = buildJsonObject { put("name", name) }
        execute(authClient, post("/api/v1/folders/${p(id)}/update", body.toString()).build())
    }

    /** One folder with its settings and access grants (`GET /api/v1/folders/{id}`, also shared folders). */
    suspend fun folderDetails(id: String): FolderDetails =
        call(FolderDetails.serializer(), request("/api/v1/folders/${p(id)}"), authClient)

    /**
     * Name and settings like the web app's folder modal (`POST /api/v1/folders/{id}/update`). The
     * server merges the top-level keys of [data] into the stored ones, so keys that are not sent
     * (models, machine, share mode) stay as they are.
     */
    suspend fun updateFolder(id: String, name: String?, data: JsonObject) {
        val body = buildJsonObject {
            if (name != null) put("name", name)
            put("data", data)
        }
        execute(authClient, post("/api/v1/folders/${p(id)}/update", body.toString()).build())
    }

    /**
     * Replaces who may open a folder and sets its share mode (`POST /api/v1/folders/{id}/access/update`,
     * owner only). [shareMode] null is "clone only", "continue" is "allow replies".
     */
    suspend fun updateFolderAccess(id: String, grants: List<AccessGrantDto>, shareMode: String?): FolderDetails {
        val body = buildJsonObject {
            put("access_grants", grantsJson(grants))
            put("share_mode", shareMode?.let { JsonPrimitive(it) } ?: JsonNull)
        }
        return call(FolderDetails.serializer(), post("/api/v1/folders/${p(id)}/access/update", body.toString()), authClient)
    }

    /** Move a folder below [parentId] or to the top level (null). */
    suspend fun moveFolder(id: String, parentId: String?) {
        val body = buildJsonObject { put("parent_id", parentId?.let { JsonPrimitive(it) } ?: JsonNull) }
        execute(authClient, post("/api/v1/folders/${p(id)}/update/parent", body.toString()).build())
    }

    /**
     * `DELETE /api/v1/folders/{id}?delete_contents=...`. Subfolders are always deleted. With
     * [deleteContents] false the chats move to the top level; the server default is true.
     */
    suspend fun deleteFolder(id: String, deleteContents: Boolean) {
        execute(authClient, request("/api/v1/folders/${p(id)}?delete_contents=$deleteContents").delete().build())
    }

    /** One page (10 chats) of a folder, also for folders shared with the user (0.14+). */
    suspend fun folderChats(folderId: String, page: Int): FolderChatsPage =
        call(FolderChatsPage.serializer(), request("/api/v1/folders/${p(folderId)}/shared/chats?page=$page"), authClient)

    /** Older servers: own chats of a folder, 10 per page (`GET /api/v1/chats/folder/{id}/list`). */
    suspend fun folderChatsLegacy(folderId: String, page: Int): List<ChatListItem> =
        call(
            ListSerializer(ChatListItem.serializer()),
            request("/api/v1/chats/folder/${p(folderId)}/list?page=$page"),
            authClient,
        )

    /** Chat list without chats that sit in a folder (like the web sidebar's "Chats" section). */
    suspend fun listChatsOutsideFolders(page: Int): List<ChatListItem> =
        call(ListSerializer(ChatListItem.serializer()), request("/api/v1/chats/?page=$page"), authClient)

    /** Move a chat into a folder, or out of any folder with null (`POST /api/v1/chats/{id}/folder`). */
    suspend fun moveChatToFolder(chatId: String, folderId: String?) {
        val body = buildJsonObject { put("folder_id", folderId?.let { JsonPrimitive(it) } ?: JsonNull) }
        execute(authClient, post("/api/v1/chats/${p(chatId)}/folder", body.toString()).build())
    }

    /** All tags of the user (`GET /api/v1/chats/all/tags`). */
    suspend fun allTags(): List<TagDto> =
        call(ListSerializer(TagDto.serializer()), request("/api/v1/chats/all/tags"), authClient)

    suspend fun chatTags(chatId: String): List<TagDto> =
        call(ListSerializer(TagDto.serializer()), request("/api/v1/chats/${p(chatId)}/tags"), authClient)

    /** Adds a tag; returns the chat's tags afterwards. */
    suspend fun addChatTag(chatId: String, name: String): List<TagDto> {
        val body = buildJsonObject { put("name", name) }
        return call(ListSerializer(TagDto.serializer()), post("/api/v1/chats/${p(chatId)}/tags", body.toString()), authClient)
    }

    /** Removes a tag (DELETE with a JSON body, as the web app does); returns the remaining tags. */
    suspend fun removeChatTag(chatId: String, name: String): List<TagDto> {
        val body = buildJsonObject { put("name", name) }
        val req = request("/api/v1/chats/${p(chatId)}/tags").delete(body.toString().toRequestBody(JSON_MEDIA_TYPE))
        return call(ListSerializer(TagDto.serializer()), req, authClient)
    }

    /**
     * Server search (`GET /api/v1/chats/search?text=...&page=N`, 60 per page): titles and message
     * text, plus the filters `tag:<id>`, `folder:<name>`, `pinned:`, `archived:`, `shared:`
     * (`true`/`false`). Archived chats are left out unless `archived:true` is given.
     */
    suspend fun searchChats(text: String, page: Int): List<ChatListItem> =
        call(
            ListSerializer(ChatListItem.serializer()),
            request("/api/v1/chats/search?text=${q(text)}&page=$page"),
            authClient,
        )

    /** The message text around a search match (`GET /api/v1/chats/{id}/search/snippet?text=...`), or null. */
    suspend fun searchSnippet(chatId: String, text: String): String? =
        call(String.serializer().nullable, request("/api/v1/chats/${p(chatId)}/search/snippet?text=${q(text)}"), authClient)

    /**
     * Copy of an own chat in the same folder (`POST /api/v1/chats/{id}/clone`). Needs the
     * "import chats" permission; [title] null lets the server name it "Clone of ...".
     */
    suspend fun cloneChat(chatId: String, title: String?): ChatResponse {
        val body = buildJsonObject { if (title != null) put("title", title) }
        return call(ChatResponse.serializer(), post("/api/v1/chats/${p(chatId)}/clone", body.toString()), authClient)
    }

    /** Marks an own chat as unread (`POST /api/v1/chats/{id}/unread`, sets `last_read_at` to 0). */
    suspend fun markChatUnread(chatId: String) {
        execute(authClient, post("/api/v1/chats/${p(chatId)}/unread", "{}").build())
    }

    /** Archived chats, 60 per page; [query] filters titles (`GET /api/v1/chats/archived`). */
    suspend fun archivedChats(page: Int, query: String?): List<ChatListItem> {
        val filter = if (query.isNullOrBlank()) "" else "&query=" + q(query.trim())
        return call(
            ListSerializer(ChatListItem.serializer()),
            request("/api/v1/chats/archived?page=$page$filter"),
            authClient,
        )
    }

    /** Share and folder state of one chat (`GET /api/v1/chats/{id}`). */
    suspend fun chatInfo(chatId: String): ChatInfo =
        call(ChatInfo.serializer(), request("/api/v1/chats/${p(chatId)}"), authClient)

    /**
     * Creates the share link or, if one exists, refreshes its snapshot (`POST /api/v1/chats/{id}/share`).
     * The body is empty on purpose: an existing share keeps its share mode.
     */
    suspend fun shareChat(chatId: String): ChatInfo =
        call(ChatInfo.serializer(), post("/api/v1/chats/${p(chatId)}/share", "{}"), authClient)

    /** Deletes the share link; the server also removes its access grants. */
    suspend fun deleteShareLink(chatId: String) {
        execute(authClient, request("/api/v1/chats/${p(chatId)}/share").delete().build())
    }

    /** Who may open the share link (`GET /api/v1/chats/shared/{chatId}/access`, 0.14+). */
    suspend fun shareAccess(chatId: String): List<AccessGrantDto> =
        call(ListSerializer(AccessGrantDto.serializer()), request("/api/v1/chats/shared/${p(chatId)}/access"), authClient)

    /**
     * Replaces the access grants of the share (`POST /api/v1/chats/shared/{chatId}/access/update`).
     * Without [setShareMode] `share_mode` is not sent and the server keeps the current mode;
     * otherwise [shareMode] null is "clone only" and "continue" is "allow replies".
     */
    suspend fun updateShareAccess(
        chatId: String,
        grants: List<AccessGrantDto>,
        setShareMode: Boolean = false,
        shareMode: String? = null,
    ) {
        val body = buildJsonObject {
            put("access_grants", grantsJson(grants))
            if (setShareMode) put("share_mode", shareMode?.let { JsonPrimitive(it) } ?: JsonNull)
        }
        execute(authClient, post("/api/v1/chats/shared/${p(chatId)}/access/update", body.toString()).build())
    }

    /** The share mode of a share link (`chat.share_mode` of `GET /api/v1/chats/share/{shareId}`): null or "continue". */
    suspend fun sharedChatMode(shareId: String): String? =
        call(SharedChatDto.serializer(), request("/api/v1/chats/share/${p(shareId)}"), authClient).chat?.str("share_mode")

    // --- people to share with ---

    /** Users of the server, 30 per page, by name or e-mail (`GET /api/v1/users/search`, any verified user). */
    suspend fun searchUsers(query: String, page: Int): UserSearchPage {
        val search = query.trim()
        val filter = if (search.isEmpty()) "" else "&query=" + q(search)
        return call(UserSearchPage.serializer(), request("/api/v1/users/search?page=$page$filter"), authClient)
    }

    /** Name of one user (`GET /api/v1/users/{id}/info`). */
    suspend fun userInfo(id: String): UserInfoDto =
        call(UserInfoDto.serializer(), request("/api/v1/users/${p(id)}/info"), authClient)

    /** Groups the user may share with (`GET /api/v1/groups/?share=true`: own memberships; admins: all). */
    suspend fun shareGroups(): List<GroupDto> =
        call(ListSerializer(GroupDto.serializer()), request("/api/v1/groups/?share=true"), authClient)

    /** Name of one group (`GET /api/v1/groups/id/{id}/info`). */
    suspend fun groupInfo(id: String): GroupDto =
        call(GroupDto.serializer(), request("/api/v1/groups/id/${p(id)}/info"), authClient)

    /** Web address of a share link, as the web app builds it (`<web root>/s/<share id>`). */
    fun shareUrl(shareId: String): String = requireServer().resolve("/s/" + p(shareId)).toString()

    /**
     * Title generation (`/api/v1/system_model/title/completions`, older servers:
     * `/api/v1/tasks/title/completions`). Returns the raw assistant text or null.
     */
    suspend fun generateTitleRaw(body: JsonObject): String? =
        taskCompletion("/api/v1/system_model/title/completions", "/api/v1/tasks/title/completions", body)

    /**
     * Tags for a rated answer, like the web app's generateTags
     * (`/api/v1/system_model/tags/completions`, older servers: `/api/v1/tasks/tags/completions`).
     * Returns the raw assistant text or null.
     */
    suspend fun generateTagsRaw(body: JsonObject): String? =
        taskCompletion("/api/v1/system_model/tags/completions", "/api/v1/tasks/tags/completions", body)

    /** Background task completion: [path] first, [legacyPath] when the server does not know it. */
    private suspend fun taskCompletion(path: String, legacyPath: String, body: JsonObject): String? {
        val text = try {
            execute(authClient, post(path, body.toString()).build())
        } catch (e: ApiException.Http) {
            if (e.code != 404 && e.code != 405) throw e
            execute(authClient, post(legacyPath, body.toString()).build())
        }
        val obj = try {
            OwuiJson.parseToJsonElement(text) as? JsonObject
        } catch (e: IllegalArgumentException) {
            null
        } ?: return null
        val choice = obj.arr("choices")?.firstOrNull() as? JsonObject ?: return null
        return choice.obj("message")?.str("content")
    }

    // --- feedback ---

    /** Rating of a message (`POST /api/v1/evaluations/feedback`, any verified user). */
    suspend fun createFeedback(form: FeedbackForm): FeedbackResponse =
        call(
            FeedbackResponse.serializer(),
            post("/api/v1/evaluations/feedback", encode(FeedbackForm.serializer(), form)),
            authClient,
        )

    /** Changes an own feedback entry (`POST /api/v1/evaluations/feedback/{id}`, the web app uses POST too). */
    suspend fun updateFeedback(id: String, form: FeedbackForm): FeedbackResponse =
        call(
            FeedbackResponse.serializer(),
            post("/api/v1/evaluations/feedback/${p(id)}", encode(FeedbackForm.serializer(), form)),
            authClient,
        )

    /** The chat exactly as the server returns it (feedback snapshot, like the web app's getChatById). */
    suspend fun getChatJson(id: String): JsonObject =
        call(JsonObject.serializer(), request("/api/v1/chats/${p(id)}"), authClient)

    /** For images on other hosts: no credentials, no cookies, https only (also after redirects). */
    private val externalImageClient: OkHttpClient by lazy {
        baseClient.newBuilder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(true)
            .followSslRedirects(false)
            .addInterceptor(defaultHeaders)
            .build()
    }

    /**
     * Image of an answer (generated images: `/api/v1/files/{id}/content`, or Markdown image
     * URLs). Paths and same-origin URLs are loaded with the user's credential; other hosts only
     * via https and without credentials. Returns null for anything that is not a usable image
     * (not found, not an image, SVG, larger than [maxBytes], network or proxy problems).
     */
    suspend fun answerImage(url: String, maxBytes: Long): ByteArray? = withContext(Dispatchers.IO) {
        val server = try {
            requireServer()
        } catch (e: ApiException) {
            return@withContext null
        }
        val trimmed = url.trim()
        val target: HttpUrl = when {
            trimmed.startsWith("//") -> return@withContext null
            trimmed.startsWith("/") -> try {
                server.resolve(trimmed)
            } catch (e: IllegalArgumentException) {
                return@withContext null
            }
            else -> trimmed.toHttpUrlOrNull() ?: return@withContext null
        }
        val sameOrigin = server.isSameOrigin(target)
        if (!sameOrigin && !target.isHttps) return@withContext null
        val client = if (sameOrigin) authClient else externalImageClient
        val req = Request.Builder().url(target).header("Accept", "image/*").build()
        try {
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val ct = r.header("Content-Type").orEmpty()
                if (!ct.startsWith("image/") || ct.contains("svg")) return@use null
                val body = r.body ?: return@use null
                if (body.contentLength() > maxBytes) return@use null
                val source = body.source()
                if (source.request(maxBytes + 1)) return@use null
                source.buffer.readByteArray()
            }
        } catch (e: ProxyLoginRequiredException) {
            null
        } catch (e: IOException) {
            null
        }
    }

    // ---------------------------------------------------------------- completions

    /**
     * `POST /api/chat/completions` in direct (OpenAI-compatible) mode: no chat_id, parent_id or
     * session_id, so the server streams SSE and does not persist anything. Cancelling the
     * collector closes the HTTP connection, which stops generation.
     */
    fun streamCompletion(body: JsonObject): Flow<ChatStreamEvent> = callbackFlow {
        val request = post("/api/chat/completions", body.toString())
            .header("Accept", "text/event-stream, application/json")
            .build()
        val call = streamClient.newCall(request)
        val reader = launch(Dispatchers.IO) {
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) throw httpError(resp.code, resp.body?.string().orEmpty(), resp.sentApiKey())
                    val source = resp.body?.source() ?: throw ApiException.NotOpenWebUi()
                    val ct = resp.header("Content-Type").orEmpty()
                    if (ct.contains("application/json", ignoreCase = true)) {
                        ChatStreamDecoder.decodeNonStreaming(source.readUtf8()).forEach { send(it) }
                        send(ChatStreamEvent.Done)
                    } else {
                        val parser = SseParser()
                        var finished = false
                        while (!finished) {
                            val line = source.readUtf8Line() ?: break
                            for (event in parser.feed(line + "\n")) {
                                for (decoded in ChatStreamDecoder.decode(event)) {
                                    send(decoded)
                                    if (decoded is ChatStreamEvent.Done) finished = true
                                }
                            }
                        }
                        if (!finished) {
                            parser.finish().flatMap { ChatStreamDecoder.decode(it) }.forEach { send(it) }
                        }
                    }
                }
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProxyLoginRequiredException) {
                close(e)
            } catch (e: ApiException) {
                close(e)
            } catch (e: SSLException) {
                close(ApiException.Tls(e))
            } catch (e: IOException) {
                close(if (call.isCanceled()) null else ApiException.Network(e))
            }
        }
        awaitClose {
            call.cancel()
            reader.cancel()
        }
    }

    // ---------------------------------------------------------------- server-managed chats

    /**
     * `POST /api/chat/completions` in server-managed mode (body with `session_id`, see
     * LivePayload): the server answers right away with `{status, run_ids, chat_id}` and sends the
     * answer as socket events. Returns the JSON answer as is.
     */
    suspend fun startLiveCompletion(body: JsonObject): JsonObject =
        call(JsonObject.serializer(), post("/api/chat/completions", body.toString()), authClient)

    /** Stops the running answers of a chat on the server (`POST /api/v1/chats/{id}/runs/cancel`). */
    suspend fun cancelChatRuns(chatId: String) {
        execute(authClient, post("/api/v1/chats/${p(chatId)}/runs/cancel", "{}").build())
    }

    /** WebSockets stay open for a long time; the server's pings keep them alive. */
    private val socketClient: OkHttpClient by lazy {
        authClient.newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

    /**
     * Socket.IO over a WebSocket at `/ws/socket.io/?EIO=4&transport=websocket` (the web app's
     * socket path), with the app's credential and cookies like every other request.
     */
    fun socketTransport(): SocketTransport = object : SocketTransport {
        override fun open(listener: SocketTransport.Listener): SocketTransport.Connection {
            val req = request("/ws/socket.io/?EIO=${EngineIo.PROTOCOL}&transport=websocket").build()
            val socket = socketClient.newWebSocket(
                req,
                object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) = listener.onText(text)

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(NORMAL_CLOSURE, null)
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = listener.onClosed(null)

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = listener.onClosed(t)
                },
            )
            return object : SocketTransport.Connection {
                override fun send(text: String): Boolean = socket.send(text)

                override fun close() {
                    if (!socket.close(NORMAL_CLOSURE, null)) socket.cancel()
                }
            }
        }
    }

    // ---------------------------------------------------------------- audio

    /**
     * Speech to text (`POST /api/v1/audio/transcriptions`). The server checks the file name
     * extension (m4a is allowed) and wants an explicit `audio/...` content type.
     */
    suspend fun transcribe(file: File, mimeType: String, language: String?): String {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", file.name, file.asRequestBody(mimeType.toMediaType()))
            .apply { if (!language.isNullOrBlank()) addFormDataPart("language", language) }
            .build()
        val req = request("/api/v1/audio/transcriptions").post(body)
        return call(TranscriptionResponse.serializer(), req, audioClient).text.orEmpty().trim()
    }

    /**
     * Text to speech (`POST /api/v1/audio/speech`). Returns the audio bytes and their content
     * type (normally audio/mpeg). A server without TTS answers 404 ([ApiException.Http]).
     */
    suspend fun speech(text: String, voice: String?): Pair<ByteArray, String> = withContext(Dispatchers.IO) {
        // Stable field order: the server caches the audio by the exact request bytes.
        val json = buildString {
            append("{\"input\":")
            append(OwuiJson.encodeToString(String.serializer(), text))
            if (!voice.isNullOrBlank()) {
                append(",\"voice\":")
                append(OwuiJson.encodeToString(String.serializer(), voice))
            }
            append('}')
        }
        val req = post("/api/v1/audio/speech", json).header("Accept", "audio/*").build()
        try {
            audioClient.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw httpError(r.code, r.body?.string().orEmpty(), r.sentApiKey())
                val ct = r.header("Content-Type").orEmpty()
                if (!ct.startsWith("audio/")) throw ApiException.NotOpenWebUi()
                val body = r.body ?: throw ApiException.NotOpenWebUi()
                if (body.contentLength() > MAX_SPEECH_BYTES) throw ApiException.NotOpenWebUi()
                val source = body.source()
                if (source.request(MAX_SPEECH_BYTES + 1)) throw ApiException.NotOpenWebUi()
                source.buffer.readByteArray() to ct.substringBefore(';').trim()
            }
        } catch (e: ProxyLoginRequiredException) {
            throw e
        } catch (e: SSLException) {
            throw ApiException.Tls(e)
        } catch (e: IOException) {
            throw ApiException.Network(e)
        }
    }

    /** Voices of the server's TTS engine (`GET /api/v1/audio/voices`, any signed-in user). */
    suspend fun voices(): List<VoiceDto> =
        call(VoicesResponse.serializer(), request("/api/v1/audio/voices"), authClient).voices

    // --- files, knowledge, tools ---

    /** Uploads can be large and slow on mobile networks. */
    private val uploadClient: OkHttpClient by lazy {
        authClient.newBuilder()
            .readTimeout(5, TimeUnit.MINUTES)
            .writeTimeout(5, TimeUnit.MINUTES)
            .build()
    }

    /**
     * Upload like the web UI (`POST /api/v1/files/?process=...`, multipart field `file`).
     * [process] false only stores the file (images for vision models, media the model takes as
     * is); true also extracts and indexes the text in the background (poll [fileProcessStatus]).
     * [metadata] goes into the form field `metadata` (audio: `{"language": "de"}` for the transcript).
     * Returns the file object as the server sent it; the web UI keeps it in `files[].file`.
     */
    suspend fun uploadFile(
        file: File,
        fileName: String,
        mimeType: String,
        process: Boolean,
        metadata: JsonObject? = null,
    ): JsonObject {
        val mediaType = mimeType.toMediaTypeOrNull() ?: "application/octet-stream".toMediaType()
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, file.asRequestBody(mediaType))
            // The web UI sends `metadata` as a JSON string (for audio: the speech-to-text language).
            .apply { if (metadata != null) addFormDataPart("metadata", metadata.toString()) }
            .build()
        val req = request("/api/v1/files/?process=$process").post(body)
        return call(JsonObject.serializer(), req, uploadClient)
    }

    /** Processing state of an upload (`GET /api/v1/files/{id}/process/status`, non-streaming form). */
    suspend fun fileProcessStatus(id: String): FileProcessStatus =
        call(FileProcessStatus.serializer(), request("/api/v1/files/${p(id)}/process/status"), authClient)

    /**
     * Image bytes of an uploaded file (`GET /api/v1/files/{id}/content`) for thumbnails. Returns
     * null for 404, non-images and files over [maxBytes]; throws for temporary failures.
     */
    suspend fun fileImage(id: String, maxBytes: Long): ByteArray? = withContext(Dispatchers.IO) {
        val req = request("/api/v1/files/${p(id)}/content")
            .header("Accept", "image/*")
            .build()
        try {
            authClient.newCall(req).execute().use { r ->
                if (r.code == 404) return@use null
                if (!r.isSuccessful) throw httpError(r.code, "", r.sentApiKey())
                val ct = r.header("Content-Type").orEmpty()
                if (!ct.startsWith("image/") || ct.contains("svg")) return@use null
                val body = r.body ?: return@use null
                if (body.contentLength() > maxBytes) return@use null
                val source = body.source()
                if (source.request(maxBytes + 1)) return@use null
                source.buffer.readByteArray()
            }
        } catch (e: ProxyLoginRequiredException) {
            throw e
        } catch (e: SSLException) {
            throw ApiException.Tls(e)
        } catch (e: IOException) {
            throw ApiException.Network(e)
        }
    }

    /** Tools the user may select (`GET /api/v1/tools/`), the list behind the web UI's tools menu. */
    suspend fun tools(): List<ToolDto> =
        call(ListSerializer(ToolDto.serializer()), request("/api/v1/tools/"), authClient)

    /** Knowledge bases the user can read (`GET /api/v1/knowledge/search`), as the web UI's "#" picker. */
    suspend fun searchKnowledge(query: String?, page: Int): KnowledgeListResponse {
        val search = query?.trim().orEmpty()
        val path = if (search.isEmpty()) {
            "/api/v1/knowledge/search?page=$page"
        } else {
            "/api/v1/knowledge/search?query=${q(search)}&page=$page"
        }
        return call(KnowledgeListResponse.serializer(), request(path), authClient)
    }

    /**
     * Notes the user can read (`GET /api/v1/notes/search`, 60 per page), as the web UI's library
     * picker asks for them (`query` is always sent, empty for "all"). The server answers 403 when
     * notes are disabled and 401 without the notes permission.
     */
    /**
     * New note (`POST /api/v1/notes/create`, voice mode "Notiz: ..."). 403 when notes are off
     * or not allowed for the user.
     */
    suspend fun createNote(body: JsonObject): JsonObject =
        call(JsonObject.serializer(), post("/api/v1/notes/create", body.toString()), authClient)

    suspend fun searchNotes(query: String, page: Int): NoteListResponse =
        call(
            NoteListResponse.serializer(),
            request("/api/v1/notes/search?query=${q(query.trim())}&permission=read&page=$page"),
            authClient,
        )

    /**
     * Chats for the "attach chat" picker, kept raw because the web UI attaches the list item
     * itself: without [query] the chat list including chats in folders and pinned chats
     * (`GET /api/v1/chats/?page=N&include_folders=true&include_pinned=true`), otherwise the server
     * search (`GET /api/v1/chats/search`).
     */
    suspend fun attachableChats(query: String?, page: Int): List<JsonObject> {
        val search = query?.trim().orEmpty()
        val path = if (search.isEmpty()) {
            "/api/v1/chats/?page=$page&include_folders=true&include_pinned=true"
        } else {
            "/api/v1/chats/search?text=${q(search)}&page=$page"
        }
        return call(ListSerializer(JsonObject.serializer()), request(path), authClient)
    }

    /**
     * Lets the server fetch a web page (or a file or image behind a URL) and index it
     * (`POST /api/v1/retrieval/process/url`, body `{url, collection_name: null}` like the web UI).
     * Answer: `{status, type: "web"|"youtube"|"file"|"image", name, url, collection_name, content, file}`.
     * Fetching and embedding run inside the request, so the long upload timeouts apply.
     */
    suspend fun processUrl(url: String): JsonObject {
        val body = buildJsonObject {
            put("url", url)
            put("collection_name", JsonNull)
        }
        return call(JsonObject.serializer(), post("/api/v1/retrieval/process/url", body.toString()), uploadClient)
    }

    /**
     * Composer settings from `GET /api/config` with the stored credential. Sessions get the
     * feature switches and file limits; API keys get the public config (no switches).
     */
    suspend fun composerConfig(): ComposerConfig =
        call(ComposerConfig.serializer(), request("/api/config"), authClient)

    // ---------------------------------------------------------------- plumbing

    private fun request(path: String, noAuth: Boolean = false, bearer: String? = null): Request.Builder {
        val builder = Request.Builder().url(requireServer().resolve(path))
        if (noAuth) builder.tag(NoAuth::class.java, NoAuth)
        if (bearer != null) builder.header("Authorization", "Bearer $bearer")
        return builder
    }

    private fun post(path: String, json: String, bearer: String? = null): Request.Builder =
        request(path, bearer = bearer).post(json.toRequestBody(JSON_MEDIA_TYPE))

    private fun <T> encode(serializer: KSerializer<T>, value: T): String = OwuiJson.encodeToString(serializer, value)

    private suspend fun <T> call(serializer: KSerializer<T>, builder: Request.Builder, client: OkHttpClient): T {
        val text = execute(client, builder.build())
        return decode(serializer, text)
    }

    private fun <T> decode(serializer: KSerializer<T>, text: String): T = try {
        OwuiJson.decodeFromString(serializer, text)
    } catch (e: IllegalArgumentException) {
        throw ApiException.NotOpenWebUi()
    }

    private suspend fun execute(client: OkHttpClient, request: Request): String =
        withContext(Dispatchers.IO) { executeBlocking(client, request) }

    private fun executeBlocking(client: OkHttpClient, request: Request): String {
        return try {
            client.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw httpError(resp.code, text, resp.sentApiKey())
                if (resp.header("Content-Type").orEmpty().contains("text/html", ignoreCase = true)) {
                    throw ApiException.NotOpenWebUi()
                }
                text
            }
        } catch (e: ProxyLoginRequiredException) {
            throw e
        } catch (e: SSLException) {
            throw ApiException.Tls(e)
        } catch (e: IOException) {
            throw ApiException.Network(e)
        }
    }

    private fun grantsJson(grants: List<AccessGrantDto>): JsonArray = JsonArray(
        grants.map { g ->
            buildJsonObject {
                put("principal_type", g.principalType)
                put("principal_id", g.principalId)
                put("permission", g.permission)
            }
        },
    )

    private fun p(segment: String): String = URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    private fun q(value: String): String = URLEncoder.encode(value, "UTF-8")

    companion object {
        /** Largest model avatar the app accepts (avatars are shown at 24-36 dp). */
        const val MAX_IMAGE_BYTES = 1024L * 1024L

        /** Largest speech clip the app accepts for one sentence or paragraph. */
        const val MAX_SPEECH_BYTES = 16L * 1024L * 1024L

        private const val NORMAL_CLOSURE = 1000
    }
}
