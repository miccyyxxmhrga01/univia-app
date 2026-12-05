package com.example.kayara

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.FieldValue
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.Query
import com.example.kayara.data.SetOptions
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.CoordinatorKit as K

/**
 * A conversation (user's design, 2026-11-17): full screen with no dock; back, the organization with an online
 * dot, "Group chat · N members · N active" and Chat settings in the header; a pinned notice; a welcome card,
 * day dividers and grouped messages with read receipts; a recessed composer.
 *
 * Read receipts and active members use one record per member, chats/{room}/readers/{uid}, holding server
 * times only (migration 20261117090000). Each member chooses in Chat settings whether to share them.
 */
class ChatActivity : StudentNavigationActivity() {

    companion object {

        const val EXTRA_ORG_ID = "organizationId"
        const val EXTRA_ORG_NAME = "organizationName"
        const val EXTRA_AS_ADMIN = "asAdmin"
        const val EXTRA_SHARED_TEXT = "sharedPostText"

        const val EXTRA_AS_SUPER_ADMIN = "asSuperAdmin"

        const val ADMINS_ROOM_ID = "admins_all"

        private const val MAX_MESSAGES = 200
        private const val HEARTBEAT_MS = 30_000L
        private const val READERS_POLL_MS = 8_000L
    }

    private val auth = SupabaseAuth.getInstance()
    private val db = SupabaseDatabase.getInstance()

    private var messagesListener: ListenerRegistration? = null

    private var organizationId = ""
    private var organizationName = ""

    private var asAdmin = false
    private val officersRoom get() = intent.getBooleanExtra("organization.officersChat", false)
    private val adminsRoom get() = organizationId == ADMINS_ROOM_ID
    private val chatRoomId get() = if (officersRoom) "officers_$organizationId" else organizationId
    private var asSuperAdmin = false

    private var currentUid = ""

    // Sender info
    private var senderName = "Member"
    private var senderRole = ""
    private var senderPhotoUrl = ""

    // Views
    private lateinit var chatAdapter: ChatAdapter
    private lateinit var rvChat: RecyclerView
    private lateinit var etMessage: EditText
    private lateinit var btnSend: ImageView

    private var lastCount = -1
    private var latestReadTime = 0L

    // Conversation state
    private var messages: List<ChatMessageModel> = emptyList()
    private var loaded = false
    private var chatStarted = false
    private var resumed = false
    private val readers = mutableMapOf<String, ChatReader>()
    private val members = linkedMapOf<String, ChatMember>()
    private var membersLoaded = false
    private var adminUid = ""
    private var shortCode = ""
    private var avatarUrl = ""
    private var pinnedExpanded = false

    // Server time, estimated from this member's own heartbeat, so "active" doesn't depend on phone clocks.
    private var serverOffset = 0L
    private var heartbeatSentAt = 0L
    private var ownActiveSeen = 0L
    private var lastReadMarked = 0L

    // Photos chosen with "+" and waiting for Send.
    private val pendingPhotos = mutableListOf<Uri>()
    private var sendingPhotos = false
    private val photoWork = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val pickPhotos = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(ChatPhotos.MAX)) { uris ->
        addPhotos(uris)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val readersPoll = object : Runnable {
        override fun run() { fetchReaders(); handler.postDelayed(this, READERS_POLL_MS) }
    }
    private val heartbeat = object : Runnable {
        override fun run() { writeReader(active = true); handler.postDelayed(this, HEARTBEAT_MS) }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) { markStudentMessagesSeen(); markRead() }
    }

    private fun markStudentMessagesSeen() {
        if (!asAdmin && !asSuperAdmin && hasWindowFocus())
            StudentChatReadStore.markSeen(this, currentUid, chatRoomId, latestReadTime)
    }

    // =========================================================
    // STYLE
    // =========================================================

    // =========================================================
    // ON CREATE
    // =========================================================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_chat)
        ChatStyle.styleScreen(findViewById(R.id.chatRoot))

        organizationId = intent.getStringExtra(EXTRA_ORG_ID)?.trim() ?: ""
        organizationName = intent.getStringExtra(EXTRA_ORG_NAME)?.trim() ?: ""
        asAdmin = intent.getBooleanExtra(EXTRA_AS_ADMIN, false)
        asSuperAdmin = intent.getBooleanExtra(EXTRA_AS_SUPER_ADMIN, false)

        val uid = auth.currentUser?.uid
        if (uid == null || organizationId.isBlank()) {
            Toast.makeText(this, "Unable to open the chat.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        currentUid = uid

        rvChat = findViewById(R.id.rvChat)
        etMessage = findViewById(R.id.etChatMessage)
        btnSend = findViewById(R.id.btnChatSend)

        findViewById<ImageView>(R.id.btnChatBack).setOnClickListener { finish() }
        findViewById<ImageView>(R.id.btnChatSettings).setOnClickListener { openSettings() }
        findViewById<ImageView>(R.id.btnChatAttach).apply {
            isEnabled = false; alpha = .5f
            setOnClickListener { choosePhotos() }
        }
        findViewById<View>(R.id.chatPinnedExpand).setOnClickListener { pinnedExpanded = !pinnedExpanded; renderPinned() }

        when {
            // Short hints stay on one line beside the attach and send buttons (longer ones wrapped or were cut off).
            adminsRoom -> etMessage.hint = "Message admins…"
            officersRoom -> etMessage.hint = "Message officers…"
        }

        chatAdapter = ChatAdapter(currentUid).apply {
            nameOf = ::nameOf
            onSeenClick = { message, _ -> showSeen(message) }
            onLongPress = ::messageMenu
        }
        rvChat.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        rvChat.adapter = chatAdapter
        renderHeader()

        btnSend.isEnabled = false
        btnSend.alpha = 0.5f
        btnSend.setOnClickListener { sendMessage() }

        if (savedInstanceState == null) {
            intent.getStringExtra(EXTRA_SHARED_TEXT)?.let { shared ->
                etMessage.setText(shared)
                etMessage.setSelection(etMessage.length())
                Toast.makeText(this, "Review your shared post, then tap Send.", Toast.LENGTH_LONG).show()
            }
        }
        verifyAccessAndStart()
    }

    override fun onStart() {
        super.onStart()
        if (chatStarted && messagesListener == null) listenToMessages()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (chatStarted) startPresence()
    }

    override fun onPause() {
        resumed = false
        stopPresence(leaving = true)
        super.onPause()
    }

    override fun onStop() {
        messagesListener?.remove()
        messagesListener = null
        super.onStop()
    }

    // =========================================================
    // VERIFY ACCESS
    // =========================================================

    private fun verifyAccessAndStart() {
        db.accountAccess().addOnSuccessListener(this) accessLoaded@{ access ->
            val managed = access.organizations.firstOrNull { it.id == organizationId }
            val managerRoom = organizationId == ADMINS_ROOM_ID
            if ((asSuperAdmin && !access.coordinator) ||
                (asAdmin && !access.coordinator && (if (managerRoom) access.organizations.isEmpty() else managed == null))) {
                Toast.makeText(this, R.string.manager_access_missing, Toast.LENGTH_LONG).show()
                finish()
                return@accessLoaded
            }
            if (asSuperAdmin || asAdmin) {
                senderName = if (access.coordinator) "Coordinator" else managed?.name ?: "Org Manager"
                senderRole = if (access.coordinator) "Coordinator" else "ADMIN"
                AccountAccessGuard.attach(this) { latest ->
                    if (asSuperAdmin) latest.coordinator
                    else latest.coordinator || if (managerRoom) latest.organizations.isNotEmpty()
                        else latest.organizations.any { it.id == organizationId }
                }
                startChat()
                return@accessLoaded
            }
            db.collection("users").document(currentUid).get().addOnSuccessListener(this) { profile ->
                senderPhotoUrl = profile.getString("profileImageUrl").orEmpty()
                senderName = profile.getString("fullName") ?: "Student"
                db.collection("memberships").document("${currentUid}_$organizationId").get()
                    .addOnSuccessListener(this) { membership ->
                        if (membership.getString("status") == "approved" && (!officersRoom || membership.getString("role") == "officer")) {
                            senderRole = if (membership.getString("role") == "officer") membership.getString("position").orEmpty() else ""
                            startChat()
                        } else {
                            Toast.makeText(this, "Only approved members can join this chat.", Toast.LENGTH_LONG).show()
                            finish()
                        }
                    }.addOnFailureListener(this) { chatAccessFailed(it) }
            }.addOnFailureListener(this) { chatAccessFailed(it) }
        }.addOnFailureListener(this) { chatAccessFailed(it) }
    }

    private fun chatAccessFailed(error: Exception) {
        Toast.makeText(this, error.message ?: getString(R.string.access_load_failed), Toast.LENGTH_LONG).show()
        finish()
    }

    private fun startChat() {
        btnSend.isEnabled = true
        btnSend.alpha = 1f
        findViewById<ImageView>(R.id.btnChatAttach).apply { isEnabled = true; alpha = 1f }
        chatStarted = true
        listenToMessages()
        loadRoom()
        if (resumed) startPresence()
    }

    // =========================================================
    // ROOM: organization, members and the welcome card
    // =========================================================

    private fun loadRoom() {
        if (adminsRoom) { membersLoaded = true; renderAll(); return }
        db.collection("organizations").document(organizationId).get().addOnSuccessListener(this) { org ->
            adminUid = org.getString("adminUid").orEmpty()
            shortCode = org.getString("shortCode").orEmpty().trim()
            avatarUrl = org.getString("avatarUrl").orEmpty()
            org.getString("orgName")?.takeIf { it.isNotBlank() }?.let { organizationName = it.trim() }
            if (avatarUrl.isNotBlank()) {
                val img = findViewById<ImageView>(R.id.imgChatOrgAvatar)
                img.visibility = View.VISIBLE
                findViewById<TextView>(R.id.tvChatOrgAvatar).visibility = View.GONE
                Glide.with(this).load(avatarUrl).circleCrop().into(img)
            }
            renderAll()
            loadMembers()
        }
    }

    private fun loadMembers() {
        db.collection("memberships").whereEqualTo("organizationId", organizationId).whereEqualTo("status", "approved").get()
            .addOnSuccessListener(this) { snapshot ->
                members.clear()
                snapshot.documents.forEach { document ->
                    val uid = document.getString("studentId").orEmpty()
                    if (uid.isBlank()) return@forEach
                    val officer = document.getString("role") == "officer"
                    if (officersRoom && !officer && uid != adminUid) return@forEach
                    val role = when {
                        uid == adminUid -> "President"
                        officer -> document.getString("position").orEmpty().ifBlank { "Officer" }
                        else -> "Member"
                    }
                    members[uid] = ChatMember(uid, document.getString("fullName").orEmpty().ifBlank { "Member" }, role, staff = officer || uid == adminUid)
                }
                if (adminUid.isNotBlank() && adminUid !in members)
                    members[adminUid] = ChatMember(adminUid, "${code()} President", "President", staff = true)
                membersLoaded = true
                renderAll()
            }
            .addOnFailureListener(this) { membersLoaded = true; renderAll() }
    }

    private fun code(): String = shortCode.ifBlank {
        organizationName.split(Regex("\\s+")).filter { it.isNotBlank() && it.lowercase() !in setOf("of", "and", "the", "&") }
            .take(3).joinToString("") { it.take(1) }.uppercase().ifBlank { "ORG" }
    }

    private fun intro(): ChatIntro = when {
        adminsRoom -> ChatIntro("Org Managers Group Chat", "Managers only",
            "The Coordinator and every organization's President.", monogram = "ADM", seed = ADMINS_ROOM_ID)
        officersRoom -> ChatIntro("${organizationName.ifBlank { "Organization" }} officers", "Officers only",
            "A private space for ${code()} officers and the President.", avatarUrl, code(), organizationId)
        else -> ChatIntro("Welcome to ${organizationName.ifBlank { "your organization" }}", "Official ${code()} Channel",
            "Official space for BISU Balilihan ${code()} members & officers.", avatarUrl, code(), organizationId)
    }

    /** [compact] drops "Group chat ·" while "● N active" sits beside it, so both fit on a phone. */
    private fun subtitle(compact: Boolean = false): String {
        val count = "${members.size} ${if (members.size == 1) "member" else "members"}"
        return when {
            adminsRoom -> if (compact) "Managers" else "Coordinator + all organization admins"
            officersRoom -> if (members.isEmpty()) "Officers & President" else "${members.size} officers"
            members.isEmpty() -> if (compact) "Members only" else "Group chat · Members only"
            compact -> count
            else -> "Group chat · $count"
        }
    }

    private fun nameOf(uid: String): String = members[uid]?.name
        ?: messages.lastOrNull { it.senderId == uid }?.senderName?.takeIf { it.isNotBlank() } ?: "Member"

    private fun amStaff(): Boolean = asAdmin || asSuperAdmin || adminsRoom || currentUid == adminUid || members[currentUid]?.staff == true

    // =========================================================
    // RENDER
    // =========================================================

    private fun serverNow() = System.currentTimeMillis() + serverOffset
    private fun activeOthers() = ChatReceipts.active(readers.values, currentUid, serverNow())

    private fun renderAll() {
        if (isDestroyed) return
        chatAdapter.setIntro(intro())
        chatAdapter.submit(ChatTimeline.rows(messages, currentUid, readers.values), loaded)
        renderHeader()
        renderPinned()
    }

    private fun renderHeader() {
        findViewById<TextView>(R.id.tvChatTitle).text = if (adminsRoom) "Org Managers Group Chat" else organizationName.ifBlank { "Organization" }
        findViewById<TextView>(R.id.tvChatOrgAvatar).apply {
            text = if (adminsRoom) "ADM" else code()
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(K.orgColor(organizationId)) }
        }
        val active = activeOthers().size
        findViewById<TextView>(R.id.tvChatSubtitle).text = subtitle(compact = active > 0)
        findViewById<TextView>(R.id.tvChatActive).apply {
            visibility = if (active > 0) View.VISIBLE else View.GONE
            text = ChatStyle.activeLabel(this@ChatActivity, active)
            contentDescription = "$active ${if (active == 1) "member" else "members"} active now"
        }
        findViewById<View>(R.id.chatOnlineDot).visibility = if (active > 0) View.VISIBLE else View.GONE
    }

    /** The newest notice pinned by the President, an officer or (in the managers' room) any manager. */
    private fun renderPinned() {
        val banner = findViewById<View>(R.id.chatPinned)
        val pin = messages.filter { it.pinned && pinTrusted(it) }.maxByOrNull { if (it.pinnedAt > 0) it.pinnedAt else it.timeMillis }
        val key = pin?.let { "${it.id}/${it.pinnedAt}" }
        if (pin == null || key == null || ChatPrivacy.pinHidden(this, currentUid, chatRoomId, key)) { banner.visibility = View.GONE; return }
        banner.visibility = View.VISIBLE
        val role = when {
            pin.senderId == adminUid -> "President"
            else -> members[pin.senderId]?.role ?: ChatStyle.roleLabel(pin.senderRole)
        }.ifBlank { "Officer" }
        findViewById<TextView>(R.id.chatPinnedLabel).text = "PINNED NOTICE · $role"
        findViewById<TextView>(R.id.chatPinnedText).apply { text = pin.text; maxLines = if (pinnedExpanded) 8 else 1 }
        findViewById<ImageView>(R.id.chatPinnedExpand).apply {
            rotation = if (pinnedExpanded) 180f else 0f
            contentDescription = if (pinnedExpanded) "Show less" else "Show the whole notice"
        }
        findViewById<View>(R.id.chatPinnedClose).setOnClickListener {
            ChatPrivacy.hidePin(this, currentUid, chatRoomId, key); renderPinned()
        }
        banner.setOnClickListener { scrollTo(pin) }
    }

    private fun pinTrusted(message: ChatMessageModel): Boolean =
        adminsRoom || message.senderId == adminUid || members[message.senderId]?.staff == true

    private fun scrollTo(message: ChatMessageModel) {
        val index = ChatTimeline.rows(messages, currentUid, emptyList())
            .indexOfFirst { it is ChatRow.Message && it.message.id == message.id }
        if (index >= 0) rvChat.smoothScrollToPosition(index)
    }

    // =========================================================
    // LISTEN TO MESSAGES
    // =========================================================

    private fun listenToMessages() {
        messagesListener?.remove()
        messagesListener = db.collection("chats").document(chatRoomId).collection("messages")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .limitToLast(MAX_MESSAGES.toLong())
            .addSnapshotListener(pollSeconds = SupabaseDatabase.FAST_POLL_SECONDS) { snapshot, error ->
                if (isDestroyed) return@addSnapshotListener
                if (error != null) {
                    Toast.makeText(this, "Failed to load messages: ${error.message}", Toast.LENGTH_LONG).show()
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener

                messages = snapshot.documents.map { document ->
                    val time = document.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?.toDate()?.time ?: System.currentTimeMillis()
                    ChatMessageModel(
                        id = document.id,
                        senderId = document.getString("senderId") ?: "",
                        senderName = document.getString("senderName") ?: "Member",
                        senderRole = document.getString("senderRole") ?: "",
                        senderPhotoUrl = document.getString("senderPhotoUrl") ?: "",
                        text = document.getString("text") ?: "",
                        timeMillis = time,
                        pinned = document.getBoolean("pinned") == true,
                        pinnedAt = document.getTimestamp("pinnedAt")?.toDate()?.time ?: 0L,
                        imageRefs = ChatPhotos.refs(document.get("imageRefs")),
                        photoOnly = document.getBoolean("photoOnly") == true
                    )
                }
                loaded = true
                renderAll()
                latestReadTime = snapshot.documents.mapNotNull { it.getTimestamp("createdAt")?.toDate()?.time }.maxOrNull() ?: 0
                markStudentMessagesSeen()
                markRead()

                if (messages.size != lastCount && messages.isNotEmpty()) rvChat.scrollToPosition(chatAdapter.itemCount - 1)
                lastCount = messages.size
            }
    }

    // =========================================================
    // READ RECEIPTS AND ACTIVE MEMBERS
    // =========================================================

    private fun readersRef() = db.collection("chats").document(chatRoomId).collection("readers")

    private fun startPresence() {
        stopPresence(leaving = false)
        writeReader(active = true)
        handler.post(readersPoll)
        handler.postDelayed(heartbeat, HEARTBEAT_MS)
        markRead()
    }

    private fun stopPresence(leaving: Boolean) {
        handler.removeCallbacks(readersPoll)
        handler.removeCallbacks(heartbeat)
        if (leaving && chatStarted && ChatPrivacy.active(this, currentUid)) writeReader(active = false)
    }

    private fun fetchReaders() {
        if (!chatStarted) return
        readersRef().get().addOnSuccessListener(this) { snapshot ->
            val next = snapshot.documents.associate { document ->
                document.id to ChatReader(document.id,
                    document.getTimestamp("readAt")?.toDate()?.time ?: 0L,
                    document.getTimestamp("activeAt")?.toDate()?.time ?: 0L)
            }
            val own = next[currentUid]?.activeAt ?: 0L
            if (own > 0 && own != ownActiveSeen && heartbeatSentAt > 0) { serverOffset = own - heartbeatSentAt; ownActiveSeen = own }
            if (next != readers) { readers.clear(); readers.putAll(next); renderAll() } else renderHeader()
        }
    }

    /**
     * Updates this member's own record: [read] marks the conversation read now; [active] true marks it open,
     * false clears it. Choices turned off in Chat settings are never written. Before the server change (or
     * offline) the write fails quietly and receipts stay hidden.
     */
    private fun writeReader(read: Boolean = false, active: Boolean? = null, clearRead: Boolean = false) {
        if (!chatStarted || currentUid.isBlank()) return
        val data = hashMapOf<String, Any?>("uid" to currentUid)
        if (clearRead) data["readAt"] = null
        else if (read && ChatPrivacy.receipts(this, currentUid)) data["readAt"] = FieldValue.serverTimestamp()
        when (active) {
            true -> if (ChatPrivacy.active(this, currentUid)) {
                data["activeAt"] = FieldValue.serverTimestamp(); heartbeatSentAt = System.currentTimeMillis()
            }
            false -> data["activeAt"] = null
            null -> Unit
        }
        if (data.size == 1) return
        readersRef().document(currentUid).set(data, SetOptions.merge())
            .addOnSuccessListener { if (!isDestroyed && resumed) fetchReaders() }
    }

    private fun markRead() {
        if (!chatStarted || !resumed || !hasWindowFocus()) return
        val newest = messages.lastOrNull { it.senderId != currentUid }?.timeMillis ?: return
        if (newest <= lastReadMarked) return
        lastReadMarked = newest
        writeReader(read = true, active = true)
    }

    // =========================================================
    // SETTINGS, SEEN BY, MESSAGE MENU
    // =========================================================

    private fun openSettings() {
        val note = when {
            adminsRoom -> "The Coordinator and every organization's President can read and send messages here."
            !membersLoaded -> "Members are still loading."
            else -> ""
        }
        ChatSettingsSheet.show(this,
            ChatSettingsSheet.Model(intro().copy(title = if (adminsRoom) "Org Managers Group Chat" else organizationName.ifBlank { "Organization" }),
                subtitle(), members.values.toList(), note, activeOthers().map { it.uid }.toSet(), currentUid,
                ChatPrivacy.receipts(this, currentUid), ChatPrivacy.active(this, currentUid)),
            onReceipts = { on ->
                ChatPrivacy.setReceipts(this, currentUid, on)
                if (on) { lastReadMarked = 0; markRead() } else writeReader(clearRead = true)
            },
            onActive = { on ->
                ChatPrivacy.setActive(this, currentUid, on)
                writeReader(active = on)
            })
    }

    private fun showSeen(message: ChatMessageModel) {
        val rows = ChatReceipts.seenBy(message, readers.values, currentUid).map { nameOf(it.uid) to it.readAt }
        ChatSeenSheet.show(this, message.text, rows, ChatPrivacy.receipts(this, currentUid))
    }

    private fun messageMenu(anchor: View, message: ChatMessageModel) {
        val items = mutableListOf<PostMenuPopup.Item>()
        if (message.imageRefs.isNotEmpty()) items += PostMenuPopup.Item(R.drawable.co_ic_zoom_in,
            if (message.imageRefs.size == 1) "View photo" else "View photos") { ChatPhotos.view(this, message.imageRefs, 0) }
        if (!message.photoOnly) items += PostMenuPopup.Item(R.drawable.co_ic_copy, "Copy text") {
            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Message", message.text))
            Toast.makeText(this, "Message copied", Toast.LENGTH_SHORT).show()
        }
        if (message.senderId == currentUid) {
            items += PostMenuPopup.Item(R.drawable.co_ic_check_circle, "Seen by") { showSeen(message) }
            if (amStaff()) items += PostMenuPopup.Item(R.drawable.co_ic_pin, if (message.pinned) "Unpin notice" else "Pin as notice",
                dividerBefore = true) { togglePin(message) }
        }
        if (items.isNotEmpty()) PostMenuPopup.show(anchor, items)
    }

    /** Only the sender can change a message, so the President and officers pin their own notices. */
    private fun togglePin(message: ChatMessageModel) {
        val data: Map<String, Any?> = if (message.pinned) mapOf("pinned" to false, "pinnedAt" to null)
            else mapOf("pinned" to true, "pinnedAt" to FieldValue.serverTimestamp())
        db.collection("chats").document(chatRoomId).collection("messages").document(message.id).update(data)
            .addOnSuccessListener(this) {
                Toast.makeText(this, if (message.pinned) "Notice unpinned" else "Pinned for everyone in this chat", Toast.LENGTH_SHORT).show()
            }
            .addOnFailureListener(this) {
                Toast.makeText(this, "Couldn't update the notice. ${it.message.orEmpty()}", Toast.LENGTH_LONG).show()
            }
    }

    // =========================================================
    // SEND MESSAGE
    // =========================================================

    // =========================================================
    // PHOTOS
    // =========================================================

    private fun choosePhotos() {
        if (!chatStarted || sendingPhotos) return
        if (pendingPhotos.size >= ChatPhotos.MAX) {
            Toast.makeText(this, "You can send up to ${ChatPhotos.MAX} photos at a time.", Toast.LENGTH_SHORT).show(); return
        }
        pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun addPhotos(uris: List<Uri>) {
        val room = ChatPhotos.MAX - pendingPhotos.size
        val fresh = uris.filter { it !in pendingPhotos }
        pendingPhotos += fresh.take(room)
        if (fresh.size > room) Toast.makeText(this, "You can send up to ${ChatPhotos.MAX} photos at a time.", Toast.LENGTH_SHORT).show()
        renderTray()
    }

    /** The photos waiting above the composer, each with a remove button, and what Send will do. */
    private fun renderTray(status: String? = null) {
        val tray = findViewById<View>(R.id.chatAttachTray)
        val list = findViewById<android.widget.LinearLayout>(R.id.chatAttachList)
        tray.visibility = if (pendingPhotos.isEmpty()) View.GONE else View.VISIBLE
        list.removeAllViews()
        pendingPhotos.forEachIndexed { index, uri ->
            val tile = android.widget.FrameLayout(this)
            tile.addView(ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP; contentDescription = "Photo ${index + 1}"
                background = GradientDrawable().apply { setColor(0xFFEDE6FB.toInt()); cornerRadius = K.dp(this@ChatActivity, 14).toFloat() }
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND; clipToOutline = true
                Glide.with(this).load(uri).centerCrop().into(this)
            }, android.widget.FrameLayout.LayoutParams(K.dp(this, 68), K.dp(this, 68)).apply { setMargins(0, K.dp(this@ChatActivity, 6), K.dp(this@ChatActivity, 6), 0) })
            if (!sendingPhotos) tile.addView(ImageView(this).apply {
                setImageResource(R.drawable.co_ic_close); imageTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xE6241433.toInt()); setStroke(K.dp(this@ChatActivity, 2), android.graphics.Color.WHITE) }
                setPadding(K.dp(this@ChatActivity, 5), K.dp(this@ChatActivity, 5), K.dp(this@ChatActivity, 5), K.dp(this@ChatActivity, 5))
                contentDescription = "Remove photo ${index + 1}"
                setOnClickListener { pendingPhotos.remove(uri); renderTray() }
            }, android.widget.FrameLayout.LayoutParams(K.dp(this, 26), K.dp(this, 26), android.view.Gravity.TOP or android.view.Gravity.END))
            list.addView(tile, android.widget.LinearLayout.LayoutParams(K.dp(this, 74), K.dp(this, 74)).apply { marginEnd = K.dp(this@ChatActivity, 4) })
        }
        val count = pendingPhotos.size
        findViewById<TextView>(R.id.chatAttachStatus).text = status
            ?: "${if (count == 1) "1 photo" else "$count photos"} ready · add a caption if you like, then Send"
    }

    /** Shrinks and uploads each photo in turn, then sends one message with all of them. */
    private fun sendPhotos(caption: String) {
        val photos = pendingPhotos.toList()
        sendingPhotos = true
        btnSend.isEnabled = false; btnSend.alpha = .5f
        findViewById<ImageView>(R.id.btnChatAttach).apply { isEnabled = false; alpha = .5f }
        val refs = mutableListOf<String>()
        fun ready() {
            sendingPhotos = false
            if (isDestroyed) return
            findViewById<ImageView>(R.id.btnChatAttach).apply { isEnabled = true; alpha = 1f }
            renderTray()
        }
        fun failed(error: String) {
            ready()
            if (isDestroyed) return
            btnSend.isEnabled = true; btnSend.alpha = 1f
            Toast.makeText(this, "Photos not sent. They are still here. $error", Toast.LENGTH_LONG).show()
        }
        fun next(index: Int) {
            if (isDestroyed) return
            if (index == photos.size) {
                // post() re-enables Send and explains a failure itself.
                post(caption, refs) { sent -> if (sent) pendingPhotos.removeAll(photos); ready() }
                return
            }
            renderTray("Sending photo ${index + 1} of ${photos.size}…")
            photoWork.execute {
                val prepared = runCatching { ChatPhotos.prepare(this, photos[index]) }
                runOnUiThread {
                    val file = prepared.getOrElse { failed("A photo couldn't be read."); return@runOnUiThread }
                    PrivateFiles.uploadChatPhoto(this, Uri.fromFile(file), chatRoomId,
                        onSuccess = { ref -> file.delete(); refs += ref; next(index + 1) },
                        onError = { message -> file.delete(); failed(message) })
                }
            }
        }
        next(0)
    }

    private fun sendMessage() {
        val text = etMessage.text.toString().trim()
        if (text.isEmpty() && pendingPhotos.isEmpty()) return
        if (!btnSend.isEnabled || sendingPhotos) return
        if (pendingPhotos.isNotEmpty()) { sendPhotos(text); return }
        post(text, emptyList()) {}
    }

    /**
     * Writes one message. With photos and no caption the text is "Sent a photo" (photoOnly), which older
     * app versions and chat previews show. [done] receives whether it was saved.
     */
    private fun post(caption: String, photos: List<String>, done: (Boolean) -> Unit) {
        val text = caption.ifBlank { ChatPhotos.fallbackText(photos.size) }
        btnSend.isEnabled = false
        btnSend.alpha = .5f

        val data = hashMapOf<String, Any>(
            "senderId" to currentUid,
            "senderName" to senderName,
            "senderRole" to senderRole,
            "senderPhotoUrl" to senderPhotoUrl,
            "text" to text,
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (photos.isNotEmpty()) {
            data["imageRefs"] = photos
            if (caption.isBlank()) data["photoOnly"] = true
        }

        db.collection("chats").document(chatRoomId).collection("messages").add(data)
            .addOnSuccessListener { messageDocument ->
                if (!isDestroyed && caption.isNotBlank() && etMessage.text.toString().trim() == caption) etMessage.text.clear()
                done(true)

                // Student/member message ra ang mo-notify sa Admin.
                if (!asAdmin && !asSuperAdmin && !officersRoom && organizationId != ADMINS_ROOM_ID) {
                    val preview = if (text.length > 70) text.take(70) + "..." else text
                    AdminNotificationHelper.create(
                        organizationId = organizationId,
                        organizationName = organizationName,
                        title = "New Group Chat Message",
                        message = "$senderName: $preview",
                        type = "chat",
                        referenceId = messageDocument.id,
                        studentId = currentUid
                    )
                }
            }
            .addOnFailureListener { error ->
                done(false)
                if (isDestroyed) return@addOnFailureListener
                Toast.makeText(this, "Message not sent. Your draft is still here. ${error.message.orEmpty()}", Toast.LENGTH_LONG).show()
            }
            .addOnCompleteListener {
                if (!isDestroyed) { btnSend.isEnabled = true; btnSend.alpha = 1f }
            }
    }

    // =========================================================
    // DESTROY
    // =========================================================

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        photoWork.shutdown()
        messagesListener?.remove()
        messagesListener = null
        super.onDestroy()
    }
}
