package com.link.social

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.IOException
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.Response
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class LinkUser(val id: String, val email: String, val displayName: String)
data class LinkProfile(
    val id: String, val username: String, val displayName: String, val bio: String,
    val website: String, val avatarUrl: String, val profileViewsEnabled: Boolean = true, val stalkerAlertsEnabled: Boolean = true
)
data class LinkComment(val id: String, val postId: String, val authorId: String, val body: String, val createdAt: String)
data class LinkCircle(val id: String, val name: String, val description: String, val isPrivate: Boolean, val ownerId: String, val memberStatus: String = "")
data class LinkCircleRequest(val circleId: String, val userId: String, val circleName: String, val username: String, val displayName: String)
data class LinkConversation(val id: String, val title: String, val isGroup: Boolean, val updatedAt: String)
data class LinkMessage(val id: String, val conversationId: String, val senderId: String, val body: String, val createdAt: String, val mediaUrl: String? = null, val seenByCount: Int = 0, val recipientCount: Int = 0)
data class LinkTyping(val userId: String, val displayName: String)
data class LinkNotification(val id: String, val actorId: String?, val type: String, val body: String, val entityId: String?, val isRead: Boolean, val createdAt: String)
data class LinkPerson(val id: String, val username: String, val displayName: String, val bio: String)
data class LinkVisitor(val visitorId: String, val username: String, val displayName: String, val avatarUrl: String, val visitedAt: String, val visitsToday: Int)
data class LinkReelComment(val id: String, val userId: String, val body: String, val createdAt: String)

class MessageSubscription internal constructor(private val stop: () -> Unit) : AutoCloseable {
    override fun close() = stop()
}
data class LinkPost(
    val id: String, val authorId: String, val body: String, val createdAt: String,
    val likeCount: Int = 0, val commentCount: Int = 0, val likedByMe: Boolean = false,
    val comments: List<LinkComment> = emptyList(), val mediaUrls: List<String> = emptyList()
)
data class LinkReel(val id: String, val userId: String, val caption: String, val mediaUrl: String, val createdAt: String, val likeCount: Int = 0, val likedByMe: Boolean = false, val commentCount: Int = 0)

class SupabaseApi(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("link_session", Context.MODE_PRIVATE)
    private val base = BuildConfig.SUPABASE_URL
    private val key = BuildConfig.SUPABASE_PUBLISHABLE_KEY
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS).build()
    private val refreshLock = Any()

    fun hasSession(): Boolean {
        val access = getSecret("access_token")
        if (!access.isNullOrBlank()) getSecret("refresh_token") // migrate the legacy refresh token too
        return !access.isNullOrBlank()
    }
    fun currentUser(): LinkUser? {
        val id = prefs.getString("user_id", null) ?: return null
        return LinkUser(id, prefs.getString("email", "") ?: "", prefs.getString("display_name", "") ?: "")
    }

    suspend fun signUp(email: String, password: String, username: String, displayName: String): String = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email).put("password", password)
            .put("data", JSONObject().put("username", username).put("display_name", displayName))
        val obj = JSONObject(request("POST", "/auth/v1/signup", body, auth = false))
        val session = obj.optJSONObject("session")
        if (session != null && session.has("access_token")) saveSession(session, obj.optJSONObject("user"), email, displayName)
        if (session == null || !session.has("access_token")) "Account created. Check your email and verify it, then log in."
        else "Account created successfully."
    }

    suspend fun signIn(email: String, password: String): LinkUser = withContext(Dispatchers.IO) {
        val obj = JSONObject(request("POST", "/auth/v1/token?grant_type=password", JSONObject().put("email", email).put("password", password), auth = false))
        saveSession(obj, obj.optJSONObject("user"), email, obj.optJSONObject("user")?.optJSONObject("user_metadata")?.optString("display_name") ?: "")
        currentUser() ?: error("Login succeeded but user details were not returned.")
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        try { request("POST", "/auth/v1/logout", JSONObject(), auth = true) } catch (_: Exception) {}
        prefs.edit().clear().apply()
    }

    suspend fun deleteAccount() = withContext(Dispatchers.IO) {
        val token = getSecret("access_token") ?: error("Please sign in again.")
        val call = Request.Builder().url("$base/functions/v1/delete-account")
            .header("apikey", key).header("Authorization", "Bearer $token")
            .post("{}".toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(call).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) error(if (body.isBlank()) "Account deletion could not be completed. Please try again later." else body)
        }
        prefs.edit().clear().apply()
    }

    suspend fun blockUser(blockedUserId: String) = withContext(Dispatchers.IO) {
        val me = prefs.getString("user_id", null) ?: error("Please sign in again.")
        require(me != blockedUserId) { "You cannot block your own account." }
        request("POST", "/rest/v1/user_blocks", JSONArray().put(JSONObject()
            .put("user_id", me).put("blocked_user_id", blockedUserId)), true,
            "resolution=ignore-duplicates,return=minimal")
    }

    suspend fun reportContent(targetType: String, targetId: String, reason: String) = withContext(Dispatchers.IO) {
        require(targetType == "post" || targetType == "user" || targetType == "reel") { "Invalid report type." }
        val me = prefs.getString("user_id", null) ?: error("Please sign in again.")
        val payload = JSONObject().put("reporter_id", me).put("target_type", targetType)
            .put("target_id", targetId).put("reason", reason.take(500))
        request("POST", "/rest/v1/content_reports", JSONArray().put(payload), true, "return=minimal")
    }

    private fun blockedUserIds(): Set<String> {
        val me = prefs.getString("user_id", null) ?: return emptySet()
        val rows = JSONArray(request("GET", "/rest/v1/user_blocks?select=blocked_user_id&user_id=eq.$me", null, true))
        return (0 until rows.length()).map { rows.getJSONObject(it).optString("blocked_user_id") }.toSet()
    }

    suspend fun fetchPosts(before: String? = null): List<LinkPost> = withContext(Dispatchers.IO) {
        val cursor = before?.let { "&created_at=lt.${java.net.URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        val raw = request("GET", "/rest/v1/posts?select=id,author_id,body,created_at,media_urls&visibility=eq.public&order=created_at.desc&limit=30$cursor", null, auth = true)
        val arr = JSONArray(raw)
        val basePosts = (0 until arr.length()).map { i ->
            val p = arr.getJSONObject(i)
            LinkPost(p.getString("id"), p.getString("author_id"), p.optString("body"), p.optString("created_at"), mediaUrls = p.optJSONArray("media_urls")?.let { a -> (0 until a.length()).map { idx -> a.optString(idx).let { path -> if (path.startsWith("http")) path else publicMediaUrl(path) } } } ?: emptyList())
        }
        val blockedIds = blockedUserIds()
        val visiblePosts = basePosts.filterNot { it.authorId in blockedIds }
        if (visiblePosts.isEmpty()) return@withContext emptyList()
        val ids = visiblePosts.joinToString(",") { it.id }
        val likes = JSONArray(request("GET", "/rest/v1/likes?select=post_id,user_id&post_id=in.(${ids})", null, auth = true))
        val comments = JSONArray(request("GET", "/rest/v1/comments?select=id,post_id,author_id,body,created_at&post_id=in.(${ids})&order=created_at.asc&limit=500", null, auth = true))
        val myId = prefs.getString("user_id", null)
        val likesByPost = mutableMapOf<String, MutableList<String>>()
        for (i in 0 until likes.length()) {
            val row = likes.getJSONObject(i)
            likesByPost.getOrPut(row.getString("post_id")) { mutableListOf() }.add(row.getString("user_id"))
        }
        val commentsByPost = mutableMapOf<String, MutableList<LinkComment>>()
        for (i in 0 until comments.length()) {
            val row = comments.getJSONObject(i)
            val c = LinkComment(row.getString("id"), row.getString("post_id"), row.getString("author_id"), row.optString("body"), row.optString("created_at"))
            commentsByPost.getOrPut(c.postId) { mutableListOf() }.add(c)
        }
        visiblePosts.map { p ->
            val postLikes = likesByPost[p.id].orEmpty()
            val postComments = commentsByPost[p.id].orEmpty()
            p.copy(likeCount = postLikes.size, commentCount = postComments.size, likedByMe = myId != null && postLikes.contains(myId), comments = postComments)
        }
    }

    suspend fun toggleLike(postId: String, liked: Boolean) = withContext(Dispatchers.IO) {
        val userId = prefs.getString("user_id", null) ?: error("Please log in again.")
        if (liked) request("DELETE", "/rest/v1/likes?post_id=eq.$postId&user_id=eq.$userId", null, auth = true)
        else request("POST", "/rest/v1/likes", JSONArray().put(JSONObject().put("post_id", postId).put("user_id", userId)), auth = true, prefer = "return=minimal")
    }

    suspend fun addComment(postId: String, body: String) = withContext(Dispatchers.IO) {
        val userId = prefs.getString("user_id", null) ?: error("Please log in again.")
        request("POST", "/rest/v1/comments", JSONArray().put(JSONObject().put("post_id", postId).put("author_id", userId).put("body", body)), auth = true, prefer = "return=minimal")
    }

    suspend fun createPost(body: String, mediaPaths: List<String> = emptyList()) = withContext(Dispatchers.IO) {
        val userId = prefs.getString("user_id", null) ?: error("Please log in again.")
        val media = JSONArray().apply { mediaPaths.forEach { put(it) } }
        val row = JSONObject().put("author_id", userId).put("body", body).put("visibility", "public").put("media_urls", media)
        request("POST", "/rest/v1/posts", JSONArray().put(row), auth = true, prefer = "return=minimal")
    }

    suspend fun updateAvatar(url: String) = withContext(Dispatchers.IO) {
        val userId = prefs.getString("user_id", null) ?: error("Please log in again.")
        request("PATCH", "/rest/v1/profiles?id=eq.$userId", JSONObject().put("avatar_url", url), true, "return=minimal")
    }

    suspend fun uploadPublicMedia(uri: Uri, folder: String, maxBytes: Int = 100 * 1024 * 1024): String = withContext(Dispatchers.IO) {
        val userId = prefs.getString("user_id", null) ?: error("Please log in again.")
        val mime = appContext.contentResolver.getType(uri) ?: error("Unsupported file type.")
        val allowed = setOf("image/jpeg", "image/png", "image/webp", "image/gif", "video/mp4", "video/webm")
        if (mime !in allowed) error("Choose JPG, PNG, WEBP, GIF, MP4 or WebM.")
        if (folder == "reels" && !mime.startsWith("video/")) error("Reels need an MP4 or WebM video.")
        if (folder == "avatars" && !mime.startsWith("image/")) error("Profile photos must be images.")
        val fileLength = appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        if (fileLength > maxBytes.toLong()) error("File is too large. Maximum is ${maxBytes / (1024 * 1024)} MB.")
        val ext = when (mime) { "image/jpeg" -> "jpg"; "image/png" -> "png"; "image/webp" -> "webp"; "image/gif" -> "gif"; "video/mp4" -> "mp4"; else -> "webm" }
        val path = "$userId/$folder/${java.util.UUID.randomUUID()}.$ext"
        val token = getSecret("access_token") ?: error("Please log in.")
        val body = object : RequestBody() {
            override fun contentType() = mime.toMediaType()
            override fun contentLength() = fileLength
            override fun writeTo(sink: BufferedSink) {
                val input = appContext.contentResolver.openInputStream(uri) ?: throw IOException("Could not read selected media.")
                input.use {
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val count = it.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > maxBytes.toLong()) throw IOException("File is too large. Maximum is ${maxBytes / (1024 * 1024)} MB.")
                        sink.write(buffer, 0, count)
                    }
                }
            }
        }
        val req = Request.Builder().url("$base/storage/v1/object/public-media/$path")
            .header("apikey", key).header("Authorization", "Bearer $token")
            .header("Content-Type", mime).header("x-upsert", "false")
            .post(body).build()
        http.newCall(req).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            if (!response.isSuccessful) error("Media upload failed (${response.code}): $responseText")
        }
        path
    }

    fun publicMediaUrl(path: String): String = "$base/storage/v1/object/public/public-media/$path"

    suspend fun createReel(caption: String, storagePath: String) = withContext(Dispatchers.IO) {
        val userId = prefs.getString("user_id", null) ?: error("Please log in again.")
        val row = JSONObject().put("user_id", userId).put("caption", caption.trim()).put("storage_path", storagePath)
        request("POST", "/rest/v1/reels", JSONArray().put(row), true, "return=minimal")
    }

    suspend fun fetchReels(): List<LinkReel> = withContext(Dispatchers.IO) {
        val arr = JSONArray(request("GET", "/rest/v1/reels?select=id,user_id,caption,storage_path,created_at&order=created_at.desc&limit=100", null, true))
        val baseReels = (0 until arr.length()).map { i ->
            val r = arr.getJSONObject(i)
            LinkReel(r.getString("id"), r.getString("user_id"), r.optString("caption"), publicMediaUrl(r.getString("storage_path")), r.optString("created_at"))
        }
        val blockedIds = blockedUserIds()
        val visibleReels = baseReels.filterNot { it.userId in blockedIds }
        if (visibleReels.isEmpty()) return@withContext emptyList()
        val ids = visibleReels.joinToString(",") { it.id }
        val likes = JSONArray(request("GET", "/rest/v1/reel_likes?select=reel_id,user_id&reel_id=in.($ids)", null, true))
        val comments = JSONArray(request("GET", "/rest/v1/reel_comments?select=reel_id&reel_id=in.($ids)", null, true))
        val me = prefs.getString("user_id", null)
        visibleReels.map { reel ->
            val reelLikes = (0 until likes.length()).map { likes.getJSONObject(it) }.filter { it.optString("reel_id") == reel.id }
            val commentCount = (0 until comments.length()).count { comments.getJSONObject(it).optString("reel_id") == reel.id }
            reel.copy(likeCount = reelLikes.size, likedByMe = reelLikes.any { it.optString("user_id") == me }, commentCount = commentCount)
        }
    }

    suspend fun toggleReelLike(reelId: String, liked: Boolean) = withContext(Dispatchers.IO) {
        val me = prefs.getString("user_id", null) ?: error("Please log in again.")
        if (liked) request("DELETE", "/rest/v1/reel_likes?reel_id=eq.$reelId&user_id=eq.$me", null, true)
        else request("POST", "/rest/v1/reel_likes", JSONArray().put(JSONObject().put("reel_id", reelId).put("user_id", me)), true, "return=minimal")
    }

    suspend fun addReelComment(reelId: String, body: String) = withContext(Dispatchers.IO) {
        val me = prefs.getString("user_id", null) ?: error("Please log in again.")
        require(body.isNotBlank()) { "Comment cannot be empty." }
        request("POST", "/rest/v1/reel_comments", JSONArray().put(JSONObject().put("reel_id", reelId).put("user_id", me).put("body", body.trim())), true, "return=minimal")
    }

    suspend fun fetchReelComments(reelId: String): List<LinkReelComment> = withContext(Dispatchers.IO) {
        val rows = JSONArray(request("GET", "/rest/v1/reel_comments?select=id,user_id,body,created_at&reel_id=eq.$reelId&order=created_at.desc&limit=100", null, true))
        (0 until rows.length()).map { i -> val c = rows.getJSONObject(i); LinkReelComment(c.getString("id"), c.getString("user_id"), c.optString("body"), c.optString("created_at")) }
    }

    suspend fun trackProfileVisit(profileId: String) = withContext(Dispatchers.IO) {
        val me = prefs.getString("user_id", null) ?: error("Please log in again.")
        if (profileId == me) return@withContext
        request("POST", "/rest/v1/profile_visits", JSONArray().put(JSONObject().put("profile_id", profileId).put("visitor_id", me)), true, "return=minimal")
    }

    suspend fun fetchProfileVisitors(): List<LinkVisitor> = withContext(Dispatchers.IO) {
        val me = prefs.getString("user_id", null) ?: error("Please log in again.")
        val rows = JSONArray(request("GET", "/rest/v1/profile_visits?select=visitor_id,visited_at,profiles!profile_visits_visitor_id_fkey(username,display_name,avatar_url)&profile_id=eq.$me&order=visited_at.desc&limit=200", null, true))
        val grouped = linkedMapOf<String, LinkVisitor>()
        val dayStart = java.time.LocalDate.now(java.time.ZoneOffset.UTC).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toString()
        for (i in 0 until rows.length()) {
            val v = rows.getJSONObject(i); val id = v.getString("visitor_id"); val p = v.optJSONObject("profiles") ?: JSONObject()
            val current = grouped[id]
            val count = if (v.optString("visited_at") >= dayStart) (current?.visitsToday ?: 0) + 1 else current?.visitsToday ?: 0
            if (current == null) grouped[id] = LinkVisitor(id, p.optString("username"), p.optString("display_name"), p.optString("avatar_url"), v.optString("visited_at"), count)
            else grouped[id] = current.copy(visitsToday = count)
        }
        grouped.values.toList()
    }

    suspend fun updateProfileActivitySettings(viewsEnabled: Boolean, alertsEnabled: Boolean) = withContext(Dispatchers.IO) {
        val me = prefs.getString("user_id", null) ?: error("Please log in again.")
        request("PATCH", "/rest/v1/profiles?id=eq.$me", JSONObject().put("profile_views_enabled", viewsEnabled).put("stalker_alerts_enabled", alertsEnabled), true, "return=minimal")
    }

    suspend fun registerPushToken(token: String) = withContext(Dispatchers.IO) {
        val me = prefs.getString("user_id", null) ?: error("Please log in again.")
        request("POST", "/rest/v1/device_push_tokens", JSONArray().put(JSONObject().put("user_id", me).put("fcm_token", token).put("platform", "android").put("updated_at", java.time.Instant.now().toString())), true, "resolution=merge-duplicates,return=minimal")
    }

    suspend fun fetchProfile(): LinkProfile = withContext(Dispatchers.IO) {
        val userId = prefs.getString("user_id", null) ?: error("Please log in again.")
        val arr = JSONArray(request("GET", "/rest/v1/profiles?select=id,username,display_name,bio,website,avatar_url,profile_views_enabled,stalker_alerts_enabled&id=eq.$userId&limit=1", null, auth = true))
        if (arr.length() == 0) error("Profile not found. Please sign in again.")
        val p = arr.getJSONObject(0)
        LinkProfile(p.getString("id"), p.optString("username"), p.optString("display_name"), p.optString("bio"), p.optString("website"), p.optString("avatar_url").takeIf { it != "null" }.orEmpty(), p.optBoolean("profile_views_enabled", true), p.optBoolean("stalker_alerts_enabled", true))
    }

    suspend fun fetchPublicProfile(userId: String): LinkProfile = withContext(Dispatchers.IO) {
        val arr = JSONArray(request("GET", "/rest/v1/profiles?select=id,username,display_name,bio,website,avatar_url,profile_views_enabled,stalker_alerts_enabled&id=eq.$userId&limit=1", null, true))
        if (arr.length() == 0) error("Profile not available.")
        val p = arr.getJSONObject(0)
        LinkProfile(p.getString("id"), p.optString("username"), p.optString("display_name"), p.optString("bio"), p.optString("website"), p.optString("avatar_url").takeIf { it != "null" }.orEmpty(), p.optBoolean("profile_views_enabled", true), p.optBoolean("stalker_alerts_enabled", true))
    }

    suspend fun updateProfile(username: String, displayName: String, bio: String, website: String) = withContext(Dispatchers.IO) {
        val userId = prefs.getString("user_id", null) ?: error("Please log in again.")
        val payload = JSONObject().put("username", username).put("display_name", displayName).put("bio", bio).put("website", if (website.isBlank()) JSONObject.NULL else website)
        request("PATCH", "/rest/v1/profiles?id=eq.$userId", payload, auth = true, prefer = "return=minimal")
        prefs.edit().putString("display_name", displayName).apply()
    }


    suspend fun searchPeople(query: String): List<LinkPerson> = withContext(Dispatchers.IO) {
        val term = java.net.URLEncoder.encode("%${query.trim().removePrefix("@").replace("%", "\\%").replace("_", "\\_")}%", "UTF-8")
        val arr = JSONArray(request("GET", "/rest/v1/profiles?select=id,username,display_name,bio&or=(username.ilike.$term,display_name.ilike.$term)&limit=30", null, true))
        val blockedIds = blockedUserIds()
        (0 until arr.length()).map { i -> val p = arr.getJSONObject(i); LinkPerson(p.getString("id"), p.optString("username"), p.optString("display_name"), p.optString("bio")) }
            .filterNot { it.id in blockedIds }
    }

    suspend fun fetchNotifications(): List<LinkNotification> = withContext(Dispatchers.IO) {
        val arr = JSONArray(request("GET", "/rest/v1/notifications?select=id,actor_id,type,body,entity_id,is_read,created_at&order=created_at.desc&limit=100", null, true))
        (0 until arr.length()).map { i -> val n = arr.getJSONObject(i); LinkNotification(n.getString("id"), n.optString("actor_id").takeIf { it.isNotBlank() && it != "null" }, n.optString("type"), n.optString("body"), n.optString("entity_id").takeIf { it.isNotBlank() && it != "null" }, n.optBoolean("is_read"), n.optString("created_at")) }
    }

    suspend fun markNotificationRead(id: String) = withContext(Dispatchers.IO) {
        request("PATCH", "/rest/v1/notifications?id=eq.$id", JSONObject().put("is_read", true), true, "return=minimal")
    }

    suspend fun createGroupChat(title: String, usernames: List<String>): String = withContext(Dispatchers.IO) {
        val me = prefs.getString("user_id", null) ?: error("Please log in again.")
        val ids = linkedSetOf(me)
        usernames.map { it.trim().removePrefix("@") }.filter { it.isNotBlank() }.forEach { username ->
            val encoded = java.net.URLEncoder.encode(username, "UTF-8")
            val found = JSONArray(request("GET", "/rest/v1/profiles?select=id&username=ilike.$encoded&limit=1", null, true))
            if (found.length() == 0) error("Username not found: @$username")
            val id = found.getJSONObject(0).getString("id")
            if (id == me) error("You are already included in this group.")
            ids.add(id)
        }
        if (ids.size < 3) error("A group chat needs at least two other people.")
        val created = JSONArray(request("POST", "/rest/v1/conversations?select=id", JSONArray().put(JSONObject().put("created_by", me).put("is_group", true).put("title", title.trim().ifBlank { "LINK Group" })), true, "return=representation"))
        val cid = created.getJSONObject(0).getString("id")
        val members = JSONArray()
        ids.forEach { members.put(JSONObject().put("conversation_id", cid).put("user_id", it)) }
        request("POST", "/rest/v1/conversation_members", members, true, "return=minimal")
        cid
    }

    suspend fun markConversationRead(conversationId: String) = withContext(Dispatchers.IO) {
        val userId = prefs.getString("user_id", null) ?: error("Please log in again.")
        request("PATCH", "/rest/v1/conversation_members?conversation_id=eq.$conversationId&user_id=eq.$userId", JSONObject().put("last_read_at", java.time.Instant.now().toString()), true, "return=minimal")
    }

    suspend fun fetchCircles(): List<LinkCircle> = withContext(Dispatchers.IO) {
        val arr = JSONArray(request("GET", "/rest/v1/circles?select=id,name,description,is_private,owner_id&order=created_at.desc&limit=100", null, true))
        val mine = prefs.getString("user_id", null) ?: ""
        val memberships = JSONArray(request("GET", "/rest/v1/circle_members?select=circle_id,status&user_id=eq.$mine", null, true))
        val statuses = mutableMapOf<String, String>()
        for (i in 0 until memberships.length()) { val m = memberships.getJSONObject(i); statuses[m.getString("circle_id")] = m.optString("status") }
        (0 until arr.length()).map { i -> val c = arr.getJSONObject(i); LinkCircle(c.getString("id"), c.optString("name"), c.optString("description"), c.optBoolean("is_private"), c.getString("owner_id"), statuses[c.getString("id")].orEmpty()) }
    }

    suspend fun fetchCircleRequests(): List<LinkCircleRequest> = withContext(Dispatchers.IO) {
        val arr = JSONArray(request("GET", "/rest/v1/circle_members?select=circle_id,user_id,circles!circle_members_circle_id_fkey(name),profiles!circle_members_user_id_fkey(username,display_name)&status=eq.pending&order=joined_at.desc&limit=100", null, true))
        (0 until arr.length()).mapNotNull { i ->
            val row = arr.getJSONObject(i)
            val circle = row.optJSONObject("circles") ?: return@mapNotNull null
            val person = row.optJSONObject("profiles") ?: return@mapNotNull null
            LinkCircleRequest(row.getString("circle_id"), row.getString("user_id"), circle.optString("name"), person.optString("username"), person.optString("display_name"))
        }
    }

    suspend fun reviewCircleRequest(requestItem: LinkCircleRequest, approve: Boolean) = withContext(Dispatchers.IO) {
        val status = if (approve) "active" else "left"
        request("PATCH", "/rest/v1/circle_members?circle_id=eq.${requestItem.circleId}&user_id=eq.${requestItem.userId}&status=eq.pending", JSONObject().put("status", status), true, "return=minimal")
    }

    suspend fun createCircle(name: String, description: String, isPrivate: Boolean) = withContext(Dispatchers.IO) {
        val userId = prefs.getString("user_id", null) ?: error("Please log in again.")
        val payload = JSONArray().put(JSONObject().put("owner_id", userId).put("name", name).put("description", description).put("is_private", isPrivate))
        val created = JSONArray(request("POST", "/rest/v1/circles?select=id", payload, true, "return=representation"))
        val id = created.getJSONObject(0).getString("id")
        request("POST", "/rest/v1/circle_members", JSONArray().put(JSONObject().put("circle_id", id).put("user_id", userId).put("role", "owner").put("status", "active")), true, "return=minimal")
    }

    suspend fun joinCircle(circle: LinkCircle) = withContext(Dispatchers.IO) {
        val userId = prefs.getString("user_id", null) ?: error("Please log in again.")
        val status = if (circle.isPrivate) "pending" else "active"
        request("POST", "/rest/v1/circle_members", JSONArray().put(JSONObject().put("circle_id", circle.id).put("user_id", userId).put("role", "member").put("status", status)), true, "return=minimal")
    }

    suspend fun fetchConversations(): List<LinkConversation> = withContext(Dispatchers.IO) {
        val rows = JSONArray(request("GET", "/rest/v1/conversation_members?select=conversation_id,conversations(id,title,is_group,updated_at)&order=joined_at.desc", null, true))
        (0 until rows.length()).mapNotNull { i ->
            val nested = rows.getJSONObject(i).optJSONObject("conversations") ?: return@mapNotNull null
            LinkConversation(nested.getString("id"), nested.optString("title").ifBlank { if (nested.optBoolean("is_group")) "Group chat" else "Direct chat" }, nested.optBoolean("is_group"), nested.optString("updated_at"))
        }
    }

    suspend fun startDirectChat(username: String) = withContext(Dispatchers.IO) {
        val me = prefs.getString("user_id", null) ?: error("Please log in again.")
        val found = JSONArray(request("GET", "/rest/v1/profiles?select=id,display_name&username=ilike.${java.net.URLEncoder.encode(username.trim().removePrefix("@"), "UTF-8")}&limit=1", null, true))
        if (found.length() == 0) error("Username not found.")
        val other = found.getJSONObject(0).getString("id")
        if (other == me) error("You cannot start a chat with yourself.")
        val existingMembers = JSONArray(request("GET", "/rest/v1/conversation_members?select=conversation_id,conversations(id,is_group)&user_id=eq.$me", null, true))
        for (i in 0 until existingMembers.length()) {
            val row = existingMembers.getJSONObject(i); val conv = row.optJSONObject("conversations") ?: continue
            if (conv.optBoolean("is_group")) continue
            val cid = conv.optString("id")
            val members = JSONArray(request("GET", "/rest/v1/conversation_members?select=user_id&conversation_id=eq.$cid", null, true))
            if (members.length() == 2 && (0 until members.length()).any { members.getJSONObject(it).optString("user_id") == other }) return@withContext cid
        }
        val created = JSONArray(request("POST", "/rest/v1/conversations?select=id", JSONArray().put(JSONObject().put("created_by", me).put("is_group", false)), true, "return=representation"))
        val cid = created.getJSONObject(0).getString("id")
        request("POST", "/rest/v1/conversation_members", JSONArray().put(JSONObject().put("conversation_id", cid).put("user_id", me)), true, "return=minimal")
        request("POST", "/rest/v1/conversation_members", JSONArray().put(JSONObject().put("conversation_id", cid).put("user_id", other)), true, "return=minimal")
        cid
    }

    suspend fun fetchMessages(conversationId: String): List<LinkMessage> = withContext(Dispatchers.IO) {
        val arr = JSONArray(request("GET", "/rest/v1/messages?select=id,conversation_id,sender_id,body,created_at,media_url&conversation_id=eq.$conversationId&order=created_at.asc&limit=300", null, true))
        val me = prefs.getString("user_id", null).orEmpty()
        val members = JSONArray(request("GET", "/rest/v1/conversation_members?select=user_id,last_read_at&conversation_id=eq.$conversationId&user_id=neq.$me", null, true))
        val readTimes = (0 until members.length()).map { members.getJSONObject(it).optString("last_read_at").takeIf { v -> v.isNotBlank() && v != "null" } }
        (0 until arr.length()).map { i ->
            val m = arr.getJSONObject(i)
            val path = m.optString("media_url").takeIf { it.isNotBlank() && it != "null" }
            val signed = path?.let { createChatMediaSignedUrl(it) }
            val created = m.optString("created_at")
            val seenCount = if (m.getString("sender_id") == me) readTimes.count { it != null && it >= created } else 0
            LinkMessage(m.getString("id"), m.getString("conversation_id"), m.getString("sender_id"), m.optString("body"), created, signed, seenCount, readTimes.size)
        }
    }

    suspend fun sendMessage(conversationId: String, body: String, mediaPath: String? = null) = withContext(Dispatchers.IO) {
        val sender = prefs.getString("user_id", null) ?: error("Please log in again.")
        if (body.isBlank() && mediaPath.isNullOrBlank()) error("Write a message or attach a file.")
        val payload = JSONObject().put("conversation_id", conversationId).put("sender_id", sender).put("body", body.trim())
        if (!mediaPath.isNullOrBlank()) payload.put("media_url", mediaPath)
        request("POST", "/rest/v1/messages", JSONArray().put(payload), true, "return=minimal")
        clearTyping(conversationId)
    }

    suspend fun editMessage(messageId: String, body: String) = withContext(Dispatchers.IO) {
        require(body.isNotBlank()) { "Message cannot be empty." }
        request("PATCH", "/rest/v1/messages?id=eq.$messageId", JSONObject().put("body", body.trim()).put("edited_at", java.time.Instant.now().toString()), true, "return=minimal")
    }

    suspend fun deleteMessage(messageId: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/rest/v1/messages?id=eq.$messageId", null, true, "return=minimal")
    }

    suspend fun uploadChatMedia(uri: Uri, conversationId: String): String = withContext(Dispatchers.IO) {
        val userId = prefs.getString("user_id", null) ?: error("Please log in again.")
        val mime = appContext.contentResolver.getType(uri) ?: error("Unsupported file type.")
        val allowed = setOf("image/jpeg", "image/png", "image/webp", "image/gif", "video/mp4", "video/webm")
        if (mime !in allowed) error("Choose an image or MP4/WebM video.")
        val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Could not read attachment.")
        if (bytes.size > 20 * 1024 * 1024) error("Attachment must be 20 MB or smaller.")
        val ext = when (mime) { "image/jpeg" -> "jpg"; "image/png" -> "png"; "image/webp" -> "webp"; "image/gif" -> "gif"; "video/mp4" -> "mp4"; else -> "webm" }
        val path = "$conversationId/$userId/${java.util.UUID.randomUUID()}.$ext"
        val token = getSecret("access_token") ?: error("Please log in.")
        val req = Request.Builder().url("$base/storage/v1/object/chat-media/$path")
            .header("apikey", key).header("Authorization", "Bearer $token")
            .header("Content-Type", mime).post(bytes.toRequestBody(mime.toMediaType())).build()
        http.newCall(req).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) error("Attachment upload failed (${response.code}): $text")
        }
        path
    }

    private fun createChatMediaSignedUrl(path: String): String = try {
        val encodedPath = path.split("/").joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8") }
        val response = JSONObject(request("POST", "/storage/v1/object/sign/chat-media/$encodedPath", JSONObject().put("expiresIn", 86400), true))
        val signed = response.optString("signedURL")
        if (signed.startsWith("http")) signed else base + "/storage/v1" + if (signed.startsWith("/")) signed else "/$signed"
    } catch (_: Exception) { "" }

    suspend fun publishTyping(conversationId: String) = withContext(Dispatchers.IO) {
        val userId = prefs.getString("user_id", null) ?: return@withContext
        val payload = JSONArray().put(JSONObject().put("conversation_id", conversationId).put("user_id", userId).put("updated_at", java.time.Instant.now().toString()))
        request("POST", "/rest/v1/conversation_typing?on_conflict=conversation_id,user_id", payload, true, "resolution=merge-duplicates,return=minimal")
    }

    suspend fun fetchTypingUsers(conversationId: String): List<LinkTyping> = withContext(Dispatchers.IO) {
        val me = prefs.getString("user_id", null) ?: return@withContext emptyList()
        val since = java.time.Instant.now().minusSeconds(6).toString()
        val arr = JSONArray(request("GET", "/rest/v1/conversation_typing?select=user_id,profiles(display_name,username)&conversation_id=eq.$conversationId&user_id=neq.$me&updated_at=gte.${java.net.URLEncoder.encode(since, "UTF-8")}", null, true))
        (0 until arr.length()).mapNotNull { i ->
            val row = arr.getJSONObject(i); val profile = row.optJSONObject("profiles") ?: return@mapNotNull null
            LinkTyping(row.getString("user_id"), profile.optString("display_name").ifBlank { profile.optString("username") })
        }
    }

    suspend fun clearTyping(conversationId: String) = withContext(Dispatchers.IO) {
        val userId = prefs.getString("user_id", null) ?: return@withContext
        request("DELETE", "/rest/v1/conversation_typing?conversation_id=eq.$conversationId&user_id=eq.$userId", null, true)
    }

    fun subscribeMessages(conversationId: String, onChange: () -> Unit): MessageSubscription {
        val stopped = AtomicBoolean(false)
        val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
        val currentSocket = AtomicReference<WebSocket?>(null)
        var retryDelaySeconds = 1L
        val heartbeatTask = AtomicReference<ScheduledFuture<*>?>(null)
        lateinit var connect: () -> Unit

        connect = {
            if (!stopped.get()) {
                val token = getSecret("access_token")
                if (token.isNullOrBlank()) {
                    if (!stopped.get()) scheduler.schedule({ connect() }, retryDelaySeconds, TimeUnit.SECONDS)
                } else {
                    val url = base.replace("https://", "wss://").replace("http://", "ws://") + "/realtime/v1/websocket?apikey=$key&vsn=1.0.0"
                    val joinPayload = JSONObject().put("access_token", token).put("config", JSONObject()
                        .put("broadcast", JSONObject().put("ack", false).put("self", false))
                        .put("presence", JSONObject().put("key", ""))
                        .put("postgres_changes", JSONArray()
                            .put(JSONObject().put("event", "INSERT").put("schema", "public").put("table", "messages").put("filter", "conversation_id=eq.$conversationId"))
                            .put(JSONObject().put("event", "UPDATE").put("schema", "public").put("table", "conversation_members").put("filter", "conversation_id=eq.$conversationId"))))
                    val newSocket = http.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            retryDelaySeconds = 1L
                            webSocket.send(JSONObject().put("topic", "realtime:public:messages").put("event", "phx_join").put("payload", joinPayload).put("ref", "1").toString())
                            heartbeatTask.getAndSet(scheduler.scheduleAtFixedRate({
                                if (!stopped.get()) webSocket.send(JSONObject().put("topic", "phoenix").put("event", "heartbeat").put("payload", JSONObject()).put("ref", System.nanoTime().toString()).toString())
                            }, 20, 20, TimeUnit.SECONDS))?.cancel(true)
                        }
                        override fun onMessage(webSocket: WebSocket, text: String) {
                            try { if (JSONObject(text).optString("event") == "postgres_changes") onChange() } catch (_: Exception) { }
                        }
                        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                            heartbeatTask.getAndSet(null)?.cancel(true)
                            if (!stopped.get()) {
                                val delay = retryDelaySeconds
                                retryDelaySeconds = (retryDelaySeconds * 2).coerceAtMost(30)
                                scheduler.schedule({ connect() }, delay, TimeUnit.SECONDS)
                            }
                        }
                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            heartbeatTask.getAndSet(null)?.cancel(true)
                            if (!stopped.get()) {
                                val delay = retryDelaySeconds
                                retryDelaySeconds = (retryDelaySeconds * 2).coerceAtMost(30)
                                scheduler.schedule({ connect() }, delay, TimeUnit.SECONDS)
                            }
                        }
                    })
                    currentSocket.set(newSocket)
                }
            }
        }
        connect()
        return MessageSubscription {
            stopped.set(true)
            heartbeatTask.getAndSet(null)?.cancel(true)
            currentSocket.getAndSet(null)?.close(1000, "Chat closed")
            scheduler.shutdownNow()
        }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "link.session.aes"
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    private fun putSecret(name: String, value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs.edit().putString("${name}_enc", Base64.encodeToString(encrypted, Base64.NO_WRAP)).remove(name).apply()
    }

    private fun getSecret(name: String): String? {
        val encrypted = prefs.getString("${name}_enc", null)
        if (encrypted != null) return try {
            val bytes = Base64.decode(encrypted, Base64.NO_WRAP)
            val iv = bytes.copyOfRange(0, 12)
            val payload = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(payload), Charsets.UTF_8)
        } catch (_: Exception) {
            prefs.edit().remove("${name}_enc").apply()
            null
        }
        // One-time migration from the earlier plaintext v0.4.0 session format.
        val legacy = prefs.getString(name, null) ?: return null
        return try { putSecret(name, legacy); legacy } catch (_: Exception) { null }
    }

    private fun saveSession(session: JSONObject, user: JSONObject?, email: String, displayName: String) {
        prefs.edit().putString("user_id", user?.optString("id").orEmpty()).putString("email", email)
            .putString("display_name", displayName).apply()
        putSecret("access_token", session.optString("access_token"))
        putSecret("refresh_token", session.optString("refresh_token"))
    }

    private fun refreshSession(expectedAccessToken: String?): Boolean = synchronized(refreshLock) {
        // Another request may already have rotated the token while this request was in flight.
        if (expectedAccessToken != null && getSecret("access_token") != expectedAccessToken) return@synchronized true
        val refreshToken = getSecret("refresh_token") ?: return@synchronized false
        try {
            val payload = JSONObject().put("refresh_token", refreshToken)
            val raw = executeRequest("POST", "/auth/v1/token?grant_type=refresh_token", payload, auth = false, prefer = null)
            val session = JSONObject(raw)
            saveSession(session, session.optJSONObject("user"), prefs.getString("email", "").orEmpty(), prefs.getString("display_name", "").orEmpty())
            true
        } catch (_: Exception) {
            prefs.edit().clear().apply()
            false
        }
    }

    private fun request(method: String, path: String, body: Any?, auth: Boolean, prefer: String? = null): String {
        val accessTokenUsed = if (auth) getSecret("access_token") else null
        return try {
            executeRequest(method, path, body, auth, prefer)
        } catch (e: ApiHttpException) {
            if (auth && e.statusCode == 401 && !path.startsWith("/auth/v1/token") && !path.startsWith("/auth/v1/logout") && refreshSession(accessTokenUsed)) {
                executeRequest(method, path, body, auth, prefer)
            } else throw e
        }
    }

    private fun executeRequest(method: String, path: String, body: Any?, auth: Boolean, prefer: String?): String {
        val builder = Request.Builder().url(base + path)
            .header("apikey", key).header("Accept", "application/json")
        if (auth) {
            val token = getSecret("access_token") ?: error("Please log in.")
            builder.header("Authorization", "Bearer $token")
        }
        if (prefer != null) builder.header("Prefer", prefer)
        val requestBody = body?.toString()?.toRequestBody("application/json; charset=utf-8".toMediaType())
        builder.method(method, when (method) {
            "GET", "HEAD" -> null
            "POST", "PUT", "PATCH", "DELETE" -> requestBody ?: ByteArray(0).toRequestBody(null)
            else -> requestBody
        })
        http.newCall(builder.build()).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = try { JSONObject(responseText).optString("message").ifBlank { JSONObject(responseText).optString("msg") } } catch (_: Exception) { responseText }
                throw ApiHttpException(response.code, message.ifBlank { "Request failed (${response.code})" })
            }
            return responseText
        }
    }

    private class ApiHttpException(val statusCode: Int, message: String) : IllegalStateException(message)

}
