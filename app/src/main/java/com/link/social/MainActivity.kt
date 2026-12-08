package com.link.social

import android.os.Bundle
import android.os.Build
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.VideoView
import android.widget.MediaController
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import coil.compose.AsyncImage
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessaging
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

private val Ink = Color(0xFF111118)
private val Accent = Color(0xFF9B78FF)
private val Panel = Color(0xFF20202B)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val api = SupabaseApi(applicationContext)
        setContent { LinkApp(api) }
    }
}

@Composable
fun LinkApp(api: SupabaseApi) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var loggedIn by remember { mutableStateOf(api.hasSession()) }
    var user by remember { mutableStateOf(api.currentUser()) }
    var selected by remember { mutableStateOf("Home") }
    var isSignup by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var postText by remember { mutableStateOf("") }
    var postMediaUri by remember { mutableStateOf<Uri?>(null) }
    var reels by remember { mutableStateOf<List<LinkReel>>(emptyList()) }
    var reelCaption by remember { mutableStateOf("") }
    var reelMediaUri by remember { mutableStateOf<Uri?>(null) }
    var posts by remember { mutableStateOf<List<LinkPost>>(emptyList()) }
    var hasMorePosts by remember { mutableStateOf(true) }
    var circles by remember { mutableStateOf<List<LinkCircle>>(emptyList()) }
    var circleRequests by remember { mutableStateOf<List<LinkCircleRequest>>(emptyList()) }
    var conversations by remember { mutableStateOf<List<LinkConversation>>(emptyList()) }
    var activeConversation by remember { mutableStateOf<LinkConversation?>(null) }
    var chatMessages by remember { mutableStateOf<List<LinkMessage>>(emptyList()) }
    var typingUsers by remember { mutableStateOf<List<LinkTyping>>(emptyList()) }
    var chatDraft by remember { mutableStateOf("") }
    var chatUsername by remember { mutableStateOf("") }
    var circleName by remember { mutableStateOf("") }
    var circleDescription by remember { mutableStateOf("") }
    var circlePrivate by remember { mutableStateOf(true) }
    var profile by remember { mutableStateOf<LinkProfile?>(null) }
    var notifications by remember { mutableStateOf<List<LinkNotification>>(emptyList()) }
    var people by remember { mutableStateOf<List<LinkPerson>>(emptyList()) }
    var visitors by remember { mutableStateOf<List<LinkVisitor>>(emptyList()) }
    var publicProfile by remember { mutableStateOf<LinkProfile?>(null) }
    var exploreQuery by remember { mutableStateOf("") }
    var groupTitle by remember { mutableStateOf("") }
    var groupUsernames by remember { mutableStateOf("") }
    var editUsername by remember { mutableStateOf("") }
    var editDisplayName by remember { mutableStateOf("") }
    var editBio by remember { mutableStateOf("") }
    var editWebsite by remember { mutableStateOf("") }
    var editingProfile by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var confirmDeleteAccount by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }

    suspend fun loadProfile() {
        try {
            val p = api.fetchProfile(); profile = p
            editUsername = p.username; editDisplayName = p.displayName; editBio = p.bio; editWebsite = p.website
            message = ""; error = false
        } catch (e: Exception) { message = e.message ?: "Could not load profile"; error = true }
    }

    val postMediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> postMediaUri = uri }
    val profileMediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try { val path = api.uploadPublicMedia(uri, "avatars", 10 * 1024 * 1024); api.updateAvatar(api.publicMediaUrl(path)); loadProfile(); message = "Profile photo updated"; error = false }
            catch (e: Exception) { message = e.message ?: "Profile photo upload failed"; error = true }
            finally { busy = false }
        }
    }
    val reelMediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> reelMediaUri = uri }

    suspend fun loadFeed() {
        try { posts = api.fetchPosts(); hasMorePosts = posts.size == 30; message = ""; error = false }
        catch (e: Exception) { message = e.message ?: "Could not load feed"; error = true }
    }
    suspend fun loadMoreFeed() {
        if (!hasMorePosts || posts.isEmpty()) return
        try {
            val next = api.fetchPosts(posts.last().createdAt)
            posts = posts + next.filterNot { item -> posts.any { it.id == item.id } }
            hasMorePosts = next.size == 30
        } catch (e: Exception) { message = e.message ?: "Could not load more posts"; error = true }
    }

    LaunchedEffect(loggedIn) {
        if (loggedIn) {
            loadFeed()
            try { notifications = api.fetchNotifications() } catch (_: Exception) { }
            val firebaseAvailable = runCatching {
                FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                    scope.launch { runCatching { api.registerPushToken(token) } }
                }
            }.isSuccess
            if (firebaseAvailable && Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    LaunchedEffect(loggedIn, selected) { if (loggedIn && selected == "Reels") try { reels = api.fetchReels() } catch (e: Exception) { message = e.message ?: "Could not load Reels"; error = true } }
    LaunchedEffect(loggedIn, selected) {
        if (loggedIn && selected == "Profile") loadProfile()
        if (loggedIn && selected == "Circles") try { circles = api.fetchCircles(); circleRequests = api.fetchCircleRequests() } catch (e: Exception) { message = e.message ?: "Could not load circles"; error = true }
        if (loggedIn && selected == "Chats") try { conversations = api.fetchConversations() } catch (e: Exception) { message = e.message ?: "Could not load chats"; error = true }
        if (loggedIn && selected == "Notifications") try { notifications = api.fetchNotifications() } catch (e: Exception) { message = e.message ?: "Could not load notifications"; error = true }
        if (loggedIn && selected == "ProfileVisitors") try { visitors = api.fetchProfileVisitors() } catch (e: Exception) { message = e.message ?: "Could not load visitors"; error = true }
    }
    LaunchedEffect(activeConversation?.id) {
        val cid = activeConversation?.id ?: return@LaunchedEffect
        try { chatMessages = api.fetchMessages(cid); api.markConversationRead(cid) } catch (e: Exception) { message = e.message ?: "Could not load messages"; error = true }
    }
    LaunchedEffect(activeConversation?.id, chatDraft) {
        val cid = activeConversation?.id ?: return@LaunchedEffect
        if (chatDraft.isBlank()) { try { api.clearTyping(cid) } catch (_: Exception) { } }
        else { delay(700); try { api.publishTyping(cid) } catch (_: Exception) { } }
    }
    LaunchedEffect(activeConversation?.id) {
        val cid = activeConversation?.id ?: return@LaunchedEffect
        while (true) {
            try { typingUsers = api.fetchTypingUsers(cid) } catch (_: Exception) { }
            delay(1800)
        }
    }
    DisposableEffect(activeConversation?.id) {
        val cid = activeConversation?.id
        val socket = if (cid == null) null else try { api.subscribeMessages(cid) {
            scope.launch { try { chatMessages = api.fetchMessages(cid); api.markConversationRead(cid) } catch (_: Exception) {} }
        } } catch (_: Exception) { null }
        onDispose { socket?.close() }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Ink, surface = Panel)) {
        if (!loggedIn) {
            AuthScreen(isSignup, { isSignup = it }, email, { email = it }, password, { password = it },
                username, { username = it }, displayName, { displayName = it }, busy, message, error,
                onSubmit = {
                    scope.launch {
                        busy = true; message = ""; error = false
                        try {
                            if (isSignup) {
                                message = api.signUp(email.trim(), password, username.trim(), displayName.trim())
                                if (api.hasSession()) { user = api.currentUser(); loggedIn = true }
                            } else { user = api.signIn(email.trim(), password); loggedIn = true }
                        } catch (e: Exception) { message = e.message ?: "Something went wrong"; error = true }
                        finally { busy = false }
                    }
                })
        } else {
            val tabs = listOf("Home", "Explore", "Reels", "Circles", "Chats", "Profile")
            Scaffold(containerColor = Ink,
                topBar = {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("LINK", fontSize = 27.sp, fontWeight = FontWeight.Black, color = Color.White)
                        IconButton(onClick = { selected = "Notifications" }) {
                            BadgedBox(badge = { if (notifications.any { !it.isRead }) Badge { Text(notifications.count { !it.isRead }.toString()) } }) {
                                Icon(Icons.Default.NotificationsNone, "Notifications", tint = Color.White)
                            }
                        }
                    }
                },
                bottomBar = {
                    NavigationBar(containerColor = Panel) {
                        tabs.forEach { tab ->
                            NavigationBarItem(selected = selected == tab, onClick = { selected = tab },
                                icon = { Icon(when(tab) {
                                    "Home" -> Icons.Default.Home; "Explore" -> Icons.Default.Explore
                                    "Reels" -> Icons.Default.PlayCircle; "Circles" -> Icons.Default.Groups
                                    "Chats" -> Icons.Default.ChatBubble; else -> Icons.Default.Person
                                }, tab) }, label = { Text(tab, fontSize = 10.sp) })
                        }
                    }
                }) { padding ->
                Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
                    when (selected) {
                        "Home" -> {
                            Text("Your world. Your people.", color = Color.White, fontSize = 22.sp,
                                fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 12.dp))
                            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                                Column(Modifier.padding(14.dp)) {
                                    OutlinedTextField(value = postText, onValueChange = { postText = it },
                                        modifier = Modifier.fillMaxWidth(), placeholder = { Text("What's happening?") },
                                        minLines = 2, enabled = !busy)
                                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { postMediaPicker.launch("*/*") }, enabled = !busy) { Icon(Icons.Default.AttachFile, null); Text("Add photo/video") }
                                        if (postMediaUri != null) Text("Media selected", color = Accent, fontSize = 11.sp)
                                        Spacer(Modifier.weight(1f))
                                        Button(onClick = {
                                            if (postText.isNotBlank() || postMediaUri != null) scope.launch {
                                                busy = true
                                                try {
                                                    val paths = postMediaUri?.let { listOf(api.uploadPublicMedia(it, "posts")) } ?: emptyList()
                                                    api.createPost(postText.trim(), paths); postText = ""; postMediaUri = null; loadFeed()
                                                } catch (e: Exception) { message = e.message ?: "Post failed"; error = true }
                                                finally { busy = false }
                                            }
                                        }, enabled = (postText.isNotBlank() || postMediaUri != null) && !busy) { Text(if (busy) "Publishing…" else "Publish") }
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Your feed", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                TextButton(onClick = { scope.launch { loadFeed() } }) { Text("Refresh") }
                            }
                            if (message.isNotBlank()) Text(message, color = if (error) Color(0xFFFF8585) else Color(0xFF9BE7B0))
                            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                                items(posts, key = { it.id }) { post ->
                                    PostCard(post = post, onReport = { item ->
                                        scope.launch {
                                            try { api.reportContent("post", item.id, "Inappropriate or abusive post"); message = "Report submitted for review"; error = false }
                                            catch (e: Exception) { message = e.message ?: "Could not submit report"; error = true }
                                        }
                                    }, onLike = {
                                        val old = post
                                        posts = posts.map { if (it.id == old.id) it.copy(likedByMe = !it.likedByMe,
                                            likeCount = (it.likeCount + if (it.likedByMe) -1 else 1).coerceAtLeast(0)) else it }
                                        scope.launch {
                                            try { api.toggleLike(old.id, old.likedByMe) }
                                            catch (e: Exception) { message = e.message ?: "Like failed"; error = true; loadFeed() }
                                        }
                                    }, onComment = { body ->
                                        scope.launch {
                                            try { api.addComment(post.id, body); loadFeed() }
                                            catch (e: Exception) { message = e.message ?: "Comment failed"; error = true }
                                        }
                                    })
                                }
                            }
                            if (hasMorePosts && posts.isNotEmpty()) {
                                TextButton(onClick = { scope.launch { loadMoreFeed() } }, modifier = Modifier.fillMaxWidth()) { Text("Load more posts") }
                            }
                        }
                        "Explore" -> ExploreScreen(exploreQuery, { exploreQuery = it }, people, busy, message, error,
                            onSearch = { scope.launch { busy = true; try { people = api.searchPeople(exploreQuery); message = ""; error = false } catch (e: Exception) { message = e.message ?: "Search failed"; error = true } finally { busy = false } } },
                            onOpen = { person -> scope.launch { busy = true; try { publicProfile = api.fetchPublicProfile(person.id); api.trackProfileVisit(person.id); selected = "PublicProfile" } catch (e: Exception) { message = e.message ?: "Could not open profile"; error = true } finally { busy = false } } })
                        "Reels" -> ReelsScreen(reels, reelCaption, { reelCaption = it }, reelMediaUri != null, busy, message, error,
                            onPick = { reelMediaPicker.launch("video/*") },
                            onPublish = { val uri = reelMediaUri; if (uri != null) scope.launch { busy = true; try { val path = api.uploadPublicMedia(uri, "reels"); api.createReel(reelCaption, path); reelCaption = ""; reelMediaUri = null; reels = api.fetchReels(); message = "Reel published"; error = false } catch (e: Exception) { message = e.message ?: "Reel upload failed"; error = true } finally { busy = false } } },
                            onRefresh = { scope.launch { try { reels = api.fetchReels() } catch (e: Exception) { message = e.message ?: "Could not refresh Reels"; error = true } } },
                            onLike = { reel -> scope.launch { try { api.toggleReelLike(reel.id, reel.likedByMe); reels = api.fetchReels() } catch (e: Exception) { message = e.message ?: "Could not like reel"; error = true } } },
                            onComment = { reel, body -> scope.launch { try { api.addReelComment(reel.id, body); reels = api.fetchReels(); message = "Comment added"; error = false } catch (e: Exception) { message = e.message ?: "Could not comment"; error = true } } },
                            onReport = { reel -> scope.launch { try { api.reportContent("reel", reel.id, "Inappropriate or abusive Reel"); message = "Report submitted for review"; error = false } catch (e: Exception) { message = e.message ?: "Could not report Reel"; error = true } } })
                        "Notifications" -> NotificationScreen(notifications, onRead = { item -> scope.launch { try { api.markNotificationRead(item.id); notifications = api.fetchNotifications() } catch (e: Exception) { message = e.message ?: "Could not update notification"; error = true } } })
                        "Profile" -> {
                            Text("Your profile", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 24.dp, bottom = 12.dp))
                            if (message.isNotBlank()) Text(message, color = if (error) Color(0xFFFF8585) else Color(0xFF9BE7B0))
                            if (profile != null) {
                                if (editingProfile) {
                                    OutlinedTextField(editDisplayName, { editDisplayName = it }, label = { Text("Display name") }, modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(editUsername, { editUsername = it }, label = { Text("Username") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                                    OutlinedTextField(editBio, { editBio = it }, label = { Text("Bio") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), minLines = 3)
                                    OutlinedTextField(editWebsite, { editWebsite = it }, label = { Text("Website (optional)") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                                        Button(enabled = !busy && editUsername.length >= 3 && editDisplayName.isNotBlank(), onClick = {
                                            scope.launch {
                                                busy = true
                                                try { api.updateProfile(editUsername.trim(), editDisplayName.trim(), editBio.trim(), editWebsite.trim()); editingProfile = false; loadProfile(); user = api.currentUser() }
                                                catch (e: Exception) { message = e.message ?: "Profile update failed"; error = true }
                                                finally { busy = false }
                                            }
                                        }) { Text(if (busy) "Saving..." else "Save changes") }
                                        OutlinedButton(onClick = { editingProfile = false; profile?.let { editUsername = it.username; editDisplayName = it.displayName; editBio = it.bio; editWebsite = it.website } }) { Text("Cancel") }
                                    }
                                } else {
                                    if (profile!!.avatarUrl.isNotBlank()) AsyncImage(model = profile!!.avatarUrl, contentDescription = "Profile photo", modifier = Modifier.size(112.dp).padding(bottom = 12.dp))
                                    else Icon(Icons.Default.AccountCircle, contentDescription = "Profile photo", tint = Color.LightGray, modifier = Modifier.size(92.dp).padding(bottom = 12.dp))
                                    OutlinedButton(onClick = { profileMediaPicker.launch("image/*") }, enabled = !busy, modifier = Modifier.padding(bottom = 12.dp)) { Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.width(6.dp)); Text("Change profile photo") }
                                    Text(profile!!.displayName, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                                    Text("@${profile!!.username}", color = Accent, modifier = Modifier.padding(top = 4.dp))
                                    Text(user?.email.orEmpty(), color = Color.LightGray, modifier = Modifier.padding(top = 4.dp))
                                    if (profile!!.bio.isNotBlank()) Text(profile!!.bio, color = Color.White, modifier = Modifier.padding(top = 14.dp))
                                    if (profile!!.website.isNotBlank()) Text(profile!!.website, color = Accent, modifier = Modifier.padding(top = 6.dp))
                                    Button(onClick = { editingProfile = true }, modifier = Modifier.padding(top = 18.dp)) {
                                        Icon(Icons.Default.Edit, null); Spacer(Modifier.width(8.dp)); Text("Edit profile")
                                    }
                                    OutlinedButton(onClick = { selected = "ProfileVisitors" }, modifier = Modifier.padding(top = 8.dp)) { Icon(Icons.Default.Visibility, null); Spacer(Modifier.width(6.dp)); Text("Profile visitors (${visitors.size})") }
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                                        Column(Modifier.weight(1f)) { Text("Profile view tracking", color = Color.White); Text("Allow visits to appear in visitors list", color = Color.LightGray, fontSize = 11.sp) }
                                        Switch(checked = profile!!.profileViewsEnabled, onCheckedChange = { enabled -> scope.launch { try { api.updateProfileActivitySettings(enabled, profile!!.stalkerAlertsEnabled); profile = profile!!.copy(profileViewsEnabled = enabled) } catch (e: Exception) { message = e.message ?: "Setting update failed"; error = true } } })
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.weight(1f)) { Text("Stalker alerts", color = Color.White); Text("Alert after repeated profile visits", color = Color.LightGray, fontSize = 11.sp) }
                                        Switch(checked = profile!!.stalkerAlertsEnabled, onCheckedChange = { enabled -> scope.launch { try { api.updateProfileActivitySettings(profile!!.profileViewsEnabled, enabled); profile = profile!!.copy(stalkerAlertsEnabled = enabled) } catch (e: Exception) { message = e.message ?: "Setting update failed"; error = true } } })
                                    }
                                }
                            } else if (busy) CircularProgressIndicator()
                            Button(onClick = { scope.launch { api.signOut(); user = null; loggedIn = false; selected = "Home" } },
                                modifier = Modifier.padding(top = 24.dp)) { Text("Log out") }
                            OutlinedButton(onClick = { confirmDeleteAccount = true }, enabled = !busy,
                                modifier = Modifier.padding(top = 10.dp)) { Text("Delete account", color = Color(0xFFFF8585)) }
                            if (confirmDeleteAccount) {
                                AlertDialog(
                                    onDismissRequest = { confirmDeleteAccount = false },
                                    title = { Text("Delete your LINK account?") },
                                    text = { Text("This permanently deletes your account and associated LINK data. This action cannot be undone.") },
                                    confirmButton = {
                                        TextButton(enabled = !busy, onClick = {
                                            confirmDeleteAccount = false
                                            scope.launch {
                                                busy = true
                                                try {
                                                    api.deleteAccount()
                                                    user = null
                                                    loggedIn = false
                                                    selected = "Home"
                                                    message = "Your account has been deleted."
                                                    error = false
                                                } catch (e: Exception) {
                                                    message = e.message ?: "Account deletion failed"
                                                    error = true
                                                } finally { busy = false }
                                            }
                                        }) { Text("Delete permanently", color = Color(0xFFFF8585)) }
                                    },
                                    dismissButton = { TextButton(onClick = { confirmDeleteAccount = false }) { Text("Cancel") }
                                    }
                                )
                            }
                        }
                        "ProfileVisitors" -> ProfileVisitorsScreen(visitors, onBack = { selected = "Profile" })
                        "PublicProfile" -> PublicProfileScreen(
                            publicProfile,
                            onBack = { selected = "Explore" },
                            onReport = { target -> scope.launch {
                                try { api.reportContent("user", target.id, "Reported user profile"); message = "Report submitted for review"; error = false }
                                catch (e: Exception) { message = e.message ?: "Could not submit report"; error = true }
                            } },
                            onBlock = { target -> scope.launch {
                                try { api.blockUser(target.id); publicProfile = null; selected = "Explore"; message = "Account blocked. Their posts and Reels will be hidden."; error = false }
                                catch (e: Exception) { message = e.message ?: "Could not block account"; error = true }
                            } }
                        )
                        "Circles" -> CircleScreen(circles, circleRequests, circleName, { circleName = it }, circleDescription, { circleDescription = it }, circlePrivate, { circlePrivate = it }, busy, message, error,
                            onReviewRequest = { requestItem, approve -> scope.launch { try { api.reviewCircleRequest(requestItem, approve); circleRequests = api.fetchCircleRequests(); message = if (approve) "Member approved" else "Request declined"; error = false } catch (e: Exception) { message = e.message ?: "Could not update request"; error = true } } },
                            onCreate = { scope.launch { busy = true; try { api.createCircle(circleName.trim(), circleDescription.trim(), circlePrivate); circleName = ""; circleDescription = ""; circles = api.fetchCircles(); circleRequests = api.fetchCircleRequests(); message = "Circle created"; error = false } catch (e: Exception) { message = e.message ?: "Create failed"; error = true } finally { busy = false } } },
                            onJoin = { circle -> scope.launch { try { api.joinCircle(circle); circles = api.fetchCircles(); circleRequests = api.fetchCircleRequests(); message = if (circle.isPrivate) "Join request sent" else "Joined circle"; error = false } catch (e: Exception) { message = e.message ?: "Join failed"; error = true } } })
                        "Chats" -> ChatScreen(conversations, activeConversation, chatMessages, chatDraft, { chatDraft = it }, typingUsers, chatUsername, { chatUsername = it }, groupTitle, { groupTitle = it }, groupUsernames, { groupUsernames = it }, user?.id.orEmpty(), busy, message, error,
                            onStart = { scope.launch { busy = true; try { val id = api.startDirectChat(chatUsername); conversations = api.fetchConversations(); activeConversation = conversations.firstOrNull { it.id == id } ?: LinkConversation(id, "Direct chat", false, ""); chatUsername = ""; message = "" } catch (e: Exception) { message = e.message ?: "Could not start chat"; error = true } finally { busy = false } } },
                            onCreateGroup = { scope.launch { busy = true; try { val id = api.createGroupChat(groupTitle, groupUsernames.split(",")); conversations = api.fetchConversations(); activeConversation = conversations.firstOrNull { it.id == id } ?: LinkConversation(id, groupTitle.ifBlank { "LINK Group" }, true, ""); groupTitle = ""; groupUsernames = ""; message = "" } catch (e: Exception) { message = e.message ?: "Group creation failed"; error = true } finally { busy = false } } },
                            onOpen = { activeConversation = it }, onBack = { activeConversation?.id?.let { cid -> scope.launch { try { api.clearTyping(cid) } catch (_: Exception) { } } }; activeConversation = null; chatDraft = ""; typingUsers = emptyList() },
                            onAttach = { uri -> val cid = activeConversation?.id; if (cid != null) scope.launch { busy = true; try { val path = api.uploadChatMedia(uri, cid); api.sendMessage(cid, "", path); chatMessages = api.fetchMessages(cid); message = "Attachment sent"; error = false } catch (e: Exception) { message = e.message ?: "Attachment failed"; error = true } finally { busy = false } } },
                            onSend = { body -> val cid = activeConversation?.id; if (cid != null) scope.launch { try { api.sendMessage(cid, body); chatDraft = ""; chatMessages = api.fetchMessages(cid); api.markConversationRead(cid) } catch (e: Exception) { message = e.message ?: "Message failed"; error = true } } },
                            onEdit = { item, body -> scope.launch { try { api.editMessage(item.id, body); val cid = activeConversation?.id; if (cid != null) chatMessages = api.fetchMessages(cid) } catch (e: Exception) { message = e.message ?: "Edit failed"; error = true } } },
                            onDelete = { item -> scope.launch { try { api.deleteMessage(item.id); val cid = activeConversation?.id; if (cid != null) chatMessages = api.fetchMessages(cid) } catch (e: Exception) { message = e.message ?: "Delete failed"; error = true } } })
                        else -> PlaceholderPage(selected, "Discover people, interests and short videos.")
                    }
                }
            }
        }
    }
}

@Composable
private fun PostCard(post: LinkPost, onReport: (LinkPost) -> Unit, onLike: () -> Unit, onComment: (String) -> Unit) {
    var showComments by remember(post.id) { mutableStateOf(false) }
    var draft by remember(post.id) { mutableStateOf("") }
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text("LINK member", color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            if (post.body.isNotBlank()) Text(post.body, color = Color.White, modifier = Modifier.padding(top = 7.dp))
            post.mediaUrls.forEach { MediaPreview(it, Modifier.fillMaxWidth().padding(top = 8.dp)) }
            Text(post.createdAt.replace("T", " ").take(16), color = Color.Gray, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onLike) {
                    Icon(if (post.likedByMe) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Like", tint = if (post.likedByMe) Color(0xFFFF6B8A) else Color.LightGray)
                    Spacer(Modifier.width(5.dp)); Text("${post.likeCount}", color = Color.White)
                }
                TextButton(onClick = { showComments = !showComments }) {
                    Icon(Icons.Default.ModeComment, contentDescription = "Comments", tint = Color.LightGray)
                    Spacer(Modifier.width(5.dp)); Text("${post.commentCount}", color = Color.White)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { onReport(post) }) { Text("Report", color = Color(0xFFFFA0A0), fontSize = 11.sp) }
            }
            if (showComments) {
                Divider(color = Color.DarkGray)
                post.comments.forEach { c ->
                    Text("LINK member", color = Accent, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                    Text(c.body, color = Color.White, fontSize = 13.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.weight(1f),
                        placeholder = { Text("Write a comment...") }, singleLine = true)
                    IconButton(enabled = draft.isNotBlank(), onClick = { onComment(draft.trim()); draft = "" }) {
                        Icon(Icons.Default.Send, contentDescription = "Send comment", tint = Accent)
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaPreview(url: String, modifier: Modifier = Modifier) {
    if (url.contains(".mp4", true) || url.contains(".webm", true)) {
        AndroidView(factory = { context -> VideoView(context).apply {
            setMediaController(MediaController(context).also { it.setAnchorView(this) })
            setVideoPath(url)
            setOnPreparedListener { it.isLooping = false; start() }
        } }, modifier = modifier.height(260.dp))
    } else AsyncImage(model = url, contentDescription = "Post media", modifier = modifier.heightIn(max = 360.dp))
}

@Composable
private fun ReelsScreen(reels: List<LinkReel>, caption: String, onCaption: (String) -> Unit, mediaSelected: Boolean,
                        busy: Boolean, message: String, isError: Boolean, onPick: () -> Unit, onPublish: () -> Unit, onRefresh: () -> Unit,
                        onLike: (LinkReel) -> Unit, onComment: (LinkReel, String) -> Unit, onReport: (LinkReel) -> Unit) {
    var commentDraft by remember { mutableStateOf("") }
    val pagerState = rememberPagerState(pageCount = { reels.size.coerceAtLeast(1) })
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Reels · Swipe up", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh) { Text("Refresh") }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp)) {
                OutlinedTextField(caption, onCaption, modifier = Modifier.fillMaxWidth(), label = { Text("Reel caption") }, enabled = !busy, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onPick, enabled = !busy) { Icon(Icons.Default.VideoLibrary, null); Text("Choose video") }
                    if (mediaSelected) Text("Video selected", color = Accent, fontSize = 11.sp)
                    Spacer(Modifier.weight(1f))
                    Button(onClick = onPublish, enabled = mediaSelected && !busy) { Text(if (busy) "Uploading…" else "Publish") }
                }
            }
        }
        if (message.isNotBlank()) Text(message, color = if (isError) Color(0xFFFF8585) else Color(0xFF9BE7B0), modifier = Modifier.padding(vertical = 4.dp))
        if (reels.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Text("No Reels yet. Upload the first one!", color = Color.LightGray) }
        } else {
            VerticalPager(state = pagerState, modifier = Modifier.weight(1f).fillMaxWidth(), pageSpacing = 10.dp) { page ->
                val reel = reels[page]
                Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.Center) {
                        MediaPreview(reel.mediaUrl, Modifier.fillMaxWidth())
                        if (reel.caption.isNotBlank()) Text(reel.caption, color = Color.White, modifier = Modifier.padding(top = 8.dp))
                        Text(reel.createdAt.replace("T", " ").take(16), color = Color.LightGray, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { onLike(reel) }) { Icon(if (reel.likedByMe) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, tint = if (reel.likedByMe) Color(0xFFFF6B8A) else Color.White); Text(" ${reel.likeCount}", color = Color.White) }
                            Text("${reel.commentCount} comments", color = Color.LightGray, fontSize = 12.sp)
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { onReport(reel) }) { Text("Report", color = Color(0xFFFFA0A0), fontSize = 11.sp) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(commentDraft, { commentDraft = it }, modifier = Modifier.weight(1f), placeholder = { Text("Add a comment") }, singleLine = true)
                            IconButton(onClick = { if (commentDraft.isNotBlank()) { onComment(reel, commentDraft); commentDraft = "" } }, enabled = commentDraft.isNotBlank()) { Icon(Icons.Default.Send, null, tint = Accent) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CircleScreen(circles: List<LinkCircle>, requests: List<LinkCircleRequest>, name: String, onName: (String) -> Unit, description: String, onDescription: (String) -> Unit,
                         isPrivate: Boolean, onPrivate: (Boolean) -> Unit, busy: Boolean, message: String, isError: Boolean,
                         onCreate: () -> Unit, onJoin: (LinkCircle) -> Unit, onReviewRequest: (LinkCircleRequest, Boolean) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Text("Your Circles", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 12.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(12.dp)) {
                Text("Create a circle", color = Color.White, fontWeight = FontWeight.Bold)
                OutlinedTextField(name, onName, modifier = Modifier.fillMaxWidth(), label = { Text("Circle name") }, singleLine = true)
                OutlinedTextField(description, onDescription, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), label = { Text("Description") }, minLines = 2)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(isPrivate, onPrivate); Text("Private circle (approval required)", color = Color.LightGray, fontSize = 12.sp)
                }
                Button(onClick = onCreate, enabled = name.isNotBlank() && !busy) { Text("Create circle") }
            }
        }
        if (message.isNotBlank()) Text(message, color = if (isError) Color(0xFFFF8585) else Color(0xFF9BE7B0), modifier = Modifier.padding(vertical = 6.dp))
        if (requests.isNotEmpty()) {
            Text("Pending join requests", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
            requests.forEach { requestItem ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(requestItem.circleName, color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text("${requestItem.displayName} (@${requestItem.username})", color = Color.LightGray, fontSize = 11.sp)
                        }
                        TextButton(onClick = { onReviewRequest(requestItem, false) }) { Text("Decline") }
                        Button(onClick = { onReviewRequest(requestItem, true) }) { Text("Approve") }
                    }
                }
            }
        }
        Text("Explore circles", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 10.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(circles, key = { it.id }) { c ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text(c.description, color = Color.LightGray, fontSize = 12.sp)
                            Text(if (c.isPrivate) "Private" else "Public", color = Accent, fontSize = 11.sp)
                        }
                        when {
                            c.memberStatus == "active" -> Text("Joined", color = Color(0xFF9BE7B0))
                            c.memberStatus == "pending" -> Text("Pending", color = Color.LightGray)
                            else -> Button(onClick = { onJoin(c) }) { Text(if (c.isPrivate) "Request" else "Join") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatScreen(conversations: List<LinkConversation>, active: LinkConversation?, messages: List<LinkMessage>, draft: String, onDraft: (String) -> Unit, typingUsers: List<LinkTyping>,
                       username: String, onUsername: (String) -> Unit, groupTitle: String, onGroupTitle: (String) -> Unit, groupUsernames: String, onGroupUsernames: (String) -> Unit, myId: String, busy: Boolean, message: String, isError: Boolean,
                       onStart: () -> Unit, onCreateGroup: () -> Unit, onOpen: (LinkConversation) -> Unit, onBack: () -> Unit, onAttach: (Uri) -> Unit, onSend: (String) -> Unit, onEdit: (LinkMessage, String) -> Unit, onDelete: (LinkMessage) -> Unit) {
    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) onAttach(uri) }
    var editingMessage by remember { mutableStateOf<LinkMessage?>(null) }
    var editDraft by remember { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<LinkMessage?>(null) }
    Column(Modifier.fillMaxSize()) {
        if (active == null) {
            Text("Messages", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(username, onUsername, modifier = Modifier.weight(1f), label = { Text("Start chat with @username") }, singleLine = true)
                IconButton(onClick = onStart, enabled = username.isNotBlank() && !busy) { Icon(Icons.Default.Send, null, tint = Accent) }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text("Create group chat", color = Color.White, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(groupTitle, onGroupTitle, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), label = { Text("Group name") }, singleLine = true)
                    OutlinedTextField(groupUsernames, onGroupUsernames, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), label = { Text("Usernames, comma separated (2+)") }, minLines = 2)
                    Button(onClick = onCreateGroup, enabled = groupUsernames.isNotBlank() && !busy, modifier = Modifier.padding(top = 6.dp)) { Text("Create group") }
                }
            }
            if (message.isNotBlank()) Text(message, color = if (isError) Color(0xFFFF8585) else Color(0xFF9BE7B0))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                items(conversations, key = { it.id }) { c ->
                    Card(onClick = { onOpen(c) }, colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) { Text(c.title, color = Color.White, fontWeight = FontWeight.SemiBold); Text(if (c.isGroup) "Group conversation" else "Direct message", color = Color.LightGray, fontSize = 11.sp) }
                    }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null, tint = Color.White) }
                Text(active.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f)); Text("LIVE", color = Color(0xFF9BE7B0), fontSize = 10.sp)
            }
            if (typingUsers.isNotEmpty()) Text(typingUsers.joinToString { it.displayName } + if (typingUsers.size == 1) " is typing…" else " are typing…", color = Accent, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = false, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(messages, key = { it.id }) { m ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.senderId == myId) Arrangement.End else Arrangement.Start) {
                        Card(colors = CardDefaults.cardColors(containerColor = if (m.senderId == myId) Color(0xFF493B70) else Panel), shape = RoundedCornerShape(14.dp)) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                if (m.body.isNotBlank()) Text(m.body, color = Color.White)
                                val media = m.mediaUrl.orEmpty()
                                if (media.isNotBlank()) {
                                    if (media.contains(".mp4", true) || media.contains(".webm", true)) {
                                        AndroidView(factory = { context -> VideoView(context).apply { setMediaController(MediaController(context).also { it.setAnchorView(this) }); setVideoPath(media); setOnPreparedListener { it.isLooping = false; start() } } }, modifier = Modifier.fillMaxWidth().height(190.dp))
                                    } else AsyncImage(model = media, contentDescription = "Chat attachment", modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp))
                                }
                                Text(m.createdAt.replace("T", " ").take(16) + if (m.senderId == myId) { when { m.recipientCount > 0 && m.seenByCount >= m.recipientCount -> "  • Seen"; m.seenByCount > 0 -> "  • Seen by ${m.seenByCount}/${m.recipientCount}"; else -> "  • Sent" } } else "", color = Color.LightGray, fontSize = 9.sp)
                                if (m.senderId == myId) Row {
                                    TextButton(onClick = { editingMessage = m; editDraft = m.body }) { Text("Edit", fontSize = 10.sp) }
                                    TextButton(onClick = { deleteCandidate = m }) { Text("Delete", color = Color(0xFFFF8585), fontSize = 10.sp) }
                                }
                            }
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                IconButton(onClick = { attachmentPicker.launch("*/*") }, enabled = !busy) { Icon(Icons.Default.AttachFile, "Attach image or video", tint = Accent) }
                OutlinedTextField(draft, onDraft, modifier = Modifier.weight(1f), placeholder = { Text("Message...") }, maxLines = 4)
                IconButton(onClick = { if (draft.isNotBlank()) onSend(draft.trim()) }, enabled = draft.isNotBlank() && !busy) { Icon(Icons.Default.Send, null, tint = Accent) }
            }
            editingMessage?.let { item ->
                AlertDialog(onDismissRequest = { editingMessage = null }, title = { Text("Edit message") },
                    text = { OutlinedTextField(editDraft, { editDraft = it }, modifier = Modifier.fillMaxWidth()) },
                    confirmButton = { TextButton(onClick = { onEdit(item, editDraft); editingMessage = null }) { Text("Save") } },
                    dismissButton = { TextButton(onClick = { editingMessage = null }) { Text("Cancel") } })
            }
            deleteCandidate?.let { item ->
                AlertDialog(onDismissRequest = { deleteCandidate = null }, title = { Text("Delete message?") }, text = { Text("This message will be removed for everyone in this conversation.") },
                    confirmButton = { TextButton(onClick = { onDelete(item); deleteCandidate = null }) { Text("Delete", color = Color(0xFFFF8585)) } },
                    dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text("Cancel") } })
            }
        }
    }
}

@Composable
private fun ExploreScreen(query: String, onQuery: (String) -> Unit, people: List<LinkPerson>, busy: Boolean, message: String, isError: Boolean, onSearch: () -> Unit, onOpen: (LinkPerson) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Text("Explore people", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, onQuery, modifier = Modifier.weight(1f), label = { Text("Search name or username") }, singleLine = true)
            IconButton(onClick = onSearch, enabled = query.isNotBlank() && !busy) { Icon(Icons.Default.Search, "Search", tint = Accent) }
        }
        if (message.isNotBlank()) Text(message, color = if (isError) Color(0xFFFF8585) else Color(0xFF9BE7B0), modifier = Modifier.padding(vertical = 6.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
            items(people, key = { it.id }) { person ->
                Card(onClick = { onOpen(person) }, colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(person.displayName.ifBlank { person.username }, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("@${person.username}", color = Accent, fontSize = 12.sp)
                        if (person.bio.isNotBlank()) Text(person.bio, color = Color.LightGray, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileVisitorsScreen(visitors: List<LinkVisitor>, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null, tint = Color.White) }; Text("Profile visitors", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        if (visitors.isEmpty()) Text("No profile visitors yet.", color = Color.LightGray, modifier = Modifier.padding(16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
            items(visitors, key = { it.visitorId }) { visitor ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (visitor.avatarUrl.isNotBlank()) AsyncImage(model = visitor.avatarUrl, contentDescription = null, modifier = Modifier.size(44.dp)) else Icon(Icons.Default.AccountCircle, null, tint = Color.LightGray, modifier = Modifier.size(44.dp))
                        Column(Modifier.weight(1f).padding(start = 10.dp)) { Text(visitor.displayName.ifBlank { visitor.username }, color = Color.White, fontWeight = FontWeight.SemiBold); Text("@${visitor.username}", color = Accent, fontSize = 11.sp); Text(visitor.visitedAt.replace("T", " ").take(16), color = Color.LightGray, fontSize = 10.sp) }
                        if (visitor.visitsToday >= 5) Text("${visitor.visitsToday}× today", color = Color(0xFFFFA56B), fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun PublicProfileScreen(profile: LinkProfile?, onBack: () -> Unit, onReport: (LinkProfile) -> Unit, onBlock: (LinkProfile) -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null, tint = Color.White) }
        if (profile == null) { CircularProgressIndicator() } else {
            if (profile.avatarUrl.isNotBlank()) AsyncImage(model = profile.avatarUrl, contentDescription = "Profile photo", modifier = Modifier.size(100.dp)) else Icon(Icons.Default.AccountCircle, null, tint = Color.LightGray, modifier = Modifier.size(100.dp))
            Text(profile.displayName, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("@${profile.username}", color = Accent)
            if (profile.bio.isNotBlank()) Text(profile.bio, color = Color.White, modifier = Modifier.padding(top = 12.dp))
            if (profile.website.isNotBlank()) Text(profile.website, color = Accent, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onReport(profile) }) { Text("Report", color = Color(0xFFFFA0A0)) }
                OutlinedButton(onClick = { onBlock(profile) }) { Text("Block account", color = Color(0xFFFF8585)) }
            }
        }
    }
}

@Composable
private fun NotificationScreen(notifications: List<LinkNotification>, onRead: (LinkNotification) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Text("Notifications", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 12.dp))
        if (notifications.isEmpty()) Text("You're all caught up.", color = Color.LightGray)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(notifications, key = { it.id }) { item ->
                Card(onClick = { if (!item.isRead) onRead(item) }, colors = CardDefaults.cardColors(containerColor = if (item.isRead) Panel else Color(0xFF302A43)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(item.body.ifBlank { item.type.replace('_', ' ').replaceFirstChar { it.uppercase() } }, color = Color.White)
                        Text(item.createdAt.replace("T", " ").take(16), color = Color.LightGray, fontSize = 10.sp, modifier = Modifier.padding(top = 5.dp))
                        if (!item.isRead) Text("NEW", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthScreen(
    isSignup: Boolean, onModeChange: (Boolean) -> Unit,
    email: String, onEmail: (String) -> Unit,
    password: String, onPassword: (String) -> Unit,
    username: String, onUsername: (String) -> Unit,
    displayName: String, onDisplayName: (String) -> Unit,
    busy: Boolean, message: String, isError: Boolean, onSubmit: () -> Unit
) {
    Column(Modifier.fillMaxSize().background(Ink).padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("LINK", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black)
        Text("Find your people. Build your circle.", color = Color.LightGray, modifier = Modifier.padding(top = 6.dp, bottom = 28.dp))
        Text(if (isSignup) "Create your account" else "Welcome back", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        if (isSignup) {
            OutlinedTextField(displayName, onDisplayName, label = { Text("Your name") }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), singleLine = true)
            OutlinedTextField(username, onUsername, label = { Text("Username") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true)
        }
        OutlinedTextField(email, onEmail, label = { Text("Email") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        OutlinedTextField(password, onPassword, label = { Text("Password") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        if (message.isNotBlank()) Text(message, color = if (isError) Color(0xFFFF8585) else Color(0xFF9BE7B0), modifier = Modifier.padding(top = 12.dp))
        Button(onClick = onSubmit, enabled = !busy && email.contains("@") && password.length >= 6 && (!isSignup || (username.length >= 3 && displayName.isNotBlank())), modifier = Modifier.fillMaxWidth().padding(top = 18.dp).height(50.dp)) {
            Text(if (busy) "Please wait..." else if (isSignup) "Create account" else "Log in")
        }
        TextButton(onClick = { onModeChange(!isSignup) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text(if (isSignup) "Already have an account? Log in" else "New to LINK? Create account")
        }
    }
}

@Composable
private fun PlaceholderPage(title: String, subtitle: String) {
    Column(Modifier.fillMaxSize().padding(top = 24.dp)) {
        Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Color.LightGray, modifier = Modifier.padding(top = 8.dp))
    }
}
