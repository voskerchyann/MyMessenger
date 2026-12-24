package com.example.mymessenger

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import io.github.jan.supabase.auth.*
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class MessageActivity : AppCompatActivity() {

    private lateinit var txtChatName: TextView
    private lateinit var messagesContainer: LinearLayout
    private lateinit var messagesScroll: ScrollView
    private lateinit var edtMessage: EditText
    private lateinit var btnSend: Button

    private var conversationId = ""
    private var realtimeChannel: RealtimeChannel? = null
    private var isGroup = false
    private var isAdmin = false
    private var loadJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_message)

        txtChatName = findViewById(R.id.txtChatName)
        messagesContainer = findViewById(R.id.messagesContainer)
        messagesScroll = findViewById(R.id.messagesScroll)
        edtMessage = findViewById(R.id.edtMessage)
        btnSend = findViewById(R.id.btnSend)

        conversationId = intent.getStringExtra("conversationId") ?: ""
        txtChatName.text = intent.getStringExtra("chatName") ?: "Chat"

        if (conversationId.isEmpty()) {
            toast("Conversation not found")
            finish()
            return
        }

        txtChatName.setOnClickListener { if (isGroup) showGroupMenu() }
        btnSend.setOnClickListener { sendMessage() }

        loadChatInfo()
        loadMessages()
        startRealtime()
    }

    private fun loadChatInfo() {
        lifecycleScope.launch {
            try {
                val conversations = SupabaseClient.client
                    .from("conversations")
                    .select { filter { eq("id", conversationId) } }
                    .decodeList<JsonObject>()

                val type = conversations.firstOrNull()?.text("type")
                isGroup = type == "group"

                if (isGroup) {
                    checkAdmin()
                }
                loadMessages()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(e.message ?: "Could not load chat information")
            }
        }
    }

    private suspend fun checkAdmin() {
        val userId = SupabaseClient.client.auth.currentUserOrNull()?.id ?: return

        val members = SupabaseClient.client
            .from("conversation_members")
            .select {
                filter {
                    eq("conversation_id", conversationId)
                    eq("user_id", userId)
                }
            }
            .decodeList<JsonObject>()

        isAdmin = members.any { it.text("role") == "admin" }
    }

    private fun showGroupMenu() {
        val popup = PopupMenu(this, txtChatName)
        popup.menu.add("View members")

        if (isAdmin) {
            popup.menu.add("Add members")
            popup.menu.add("Remove members")
            popup.menu.add("Delete group")
        }

        popup.setOnMenuItemClickListener { item ->
            when (item.title.toString()) {
                "View members" -> showMembers()
                "Add members" -> addMembers()
                "Remove members" -> removeMembers()
                "Delete group" -> confirmDeleteGroup()
            }
            true
        }
        popup.show()
    }

    private fun loadMembers(callback: (List<JsonObject>) -> Unit) {
        lifecycleScope.launch {
            try {
                val members = SupabaseClient.client
                    .from("conversation_members")
                    .select { filter { eq("conversation_id", conversationId) } }
                    .decodeList<JsonObject>()
                callback(members)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(e.message ?: "Could not load members")
            }
        }
    }

    private fun showMembers() {
        loadMembers { members ->
            lifecycleScope.launch {
                try {
                    val profiles = fetchProfilesMap()
                    val currentUserId = SupabaseClient.client.auth.currentUserOrNull()?.id

                    val names = mutableListOf<String>()
                    val userIds = mutableListOf<String>()

                    for (member in members) {
                        val userId = member.text("user_id") ?: continue
                        val name = profiles[userId] ?: "Unknown"
                        val role = member.text("role") ?: "member"
                        names.add("$name ($role)")
                        userIds.add(userId)
                    }

                    if (names.isEmpty()) {
                        Toast.makeText(this@MessageActivity, "No other members", Toast.LENGTH_SHORT).show()
                        return@launch
                    }

                    AlertDialog.Builder(this@MessageActivity)
                        .setTitle("Group members")
                        .setItems(names.toTypedArray()) { _, which ->
                            if (userIds[which] == currentUserId) {
                                Toast.makeText(
                                    this@MessageActivity,
                                    "You can't have a chat with yourself",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                openDirectChat(userIds[which], names[which].substringBefore(" ("))
                            }
                        }
                        .setPositiveButton("Close", null)
                        .show()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    toast(e.message ?: "Could not show members")
                }
            }
        }
    }

    private fun openDirectChat(otherUserId: String, displayName: String) {
        lifecycleScope.launch {
            try {
                val directConversationId = SupabaseClient.client.postgrest
                    .rpc(
                        "get_or_create_direct_conversation",
                        buildJsonObject { put("other_user_id", otherUserId) }
                    )
                    .decodeAs<String>()

                val intent = Intent(this@MessageActivity, MessageActivity::class.java)
                intent.putExtra("conversationId", directConversationId)
                intent.putExtra("chatName", displayName)
                startActivity(intent)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(e.message ?: "Could not open personal chat")
            }
        }
    }

    private fun addMembers() {
        if (!isAdmin) return

        loadMembers { members ->
            lifecycleScope.launch {
                try {
                    val existingIds = members.mapNotNull { it.text("user_id") }.toSet()
                    val profiles = SupabaseClient.client.from("profiles").select().decodeList<JsonObject>()
                    val availableUsers = profiles.filter {
                        val id = it.text("id")
                        id != null && id !in existingIds
                    }

                    if (availableUsers.isEmpty()) {
                        Toast.makeText(this@MessageActivity, "No users available", Toast.LENGTH_SHORT).show()
                        return@launch
                    }

                    val selectedIds = availableUsers.mapNotNull { it.text("id") }
                    val names = availableUsers.map {
                        it.text("display_name") ?: it.text("username") ?: "Unknown"
                    }

                    val layout = LinearLayout(this@MessageActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(30, 10, 30, 10)
                    }
                    val checks = names.map { name ->
                        CheckBox(this@MessageActivity).apply {
                            text = name
                            layout.addView(this)
                        }
                    }
                    val scroll = ScrollView(this@MessageActivity).apply { addView(layout) }

                    AlertDialog.Builder(this@MessageActivity)
                        .setTitle("Add members")
                        .setView(scroll)
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Add", null)
                        .create()
                        .apply {
                            setOnShowListener {
                                getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                                    val selected = checks.mapIndexedNotNull { i, cb ->
                                        if (cb.isChecked) selectedIds.getOrNull(i) else null
                                    }
                                    if (selected.isEmpty()) {
                                        Toast.makeText(
                                            this@MessageActivity,
                                            "Select at least one user",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        return@setOnClickListener
                                    }
                                    dismiss()
                                    lifecycleScope.launch {
                                        try {
                                            for (id in selected) {
                                                SupabaseClient.client.postgrest.rpc(
                                                    "add_group_member",
                                                    buildJsonObject {
                                                        put("target_conversation_id", conversationId)
                                                        put("target_user_id", id)
                                                    }
                                                )
                                            }
                                            Toast.makeText(
                                                this@MessageActivity,
                                                "Members added!",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            toast(e.message ?: "Could not add members")
                                        }
                                    }
                                }
                            }
                            show()
                        }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    toast(e.message ?: "Could not load users")
                }
            }
        }
    }

    private fun removeMembers() {
        if (!isAdmin) return

        loadMembers { members ->
            val currentUserId = SupabaseClient.client.auth.currentUserOrNull()?.id
            val removable = members.filter { it.text("user_id") != currentUserId }

            if (removable.isEmpty()) {
                Toast.makeText(this, "No members to remove", Toast.LENGTH_SHORT).show()
                return@loadMembers
            }

            lifecycleScope.launch {
                try {
                    val profiles = fetchProfilesMap()
                    val ids = removable.mapNotNull { it.text("user_id") }
                    val names = ids.map { profiles[it] ?: it }

                    AlertDialog.Builder(this@MessageActivity)
                        .setTitle("Remove member")
                        .setItems(names.toTypedArray()) { _, which ->
                            val selectedId = ids[which]
                            AlertDialog.Builder(this@MessageActivity)
                                .setTitle("Remove member?")
                                .setMessage("Are you sure?")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Remove") { _, _ ->
                                    lifecycleScope.launch {
                                        try {
                                            SupabaseClient.client.postgrest.rpc(
                                                "remove_group_member",
                                                buildJsonObject {
                                                    put("target_conversation_id", conversationId)
                                                    put("target_user_id", selectedId)
                                                }
                                            )
                                            Toast.makeText(
                                                this@MessageActivity,
                                                "Member removed",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            toast(e.message ?: "Could not remove member")
                                        }
                                    }
                                }
                                .show()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    toast(e.message ?: "Could not load members")
                }
            }
        }
    }

    private fun confirmDeleteGroup() {
        if (!isAdmin) return

        AlertDialog.Builder(this)
            .setTitle("Delete group")
            .setMessage("Are you sure you want to delete this group and all its messages?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                lifecycleScope.launch {
                    try {
                        SupabaseClient.client.postgrest.rpc(
                            "delete_group",
                            buildJsonObject { put("target_conversation_id", conversationId) }
                        )
                        Toast.makeText(this@MessageActivity, "Group deleted", Toast.LENGTH_SHORT).show()
                        finish()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        toast(e.message ?: "Could not delete group")
                    }
                }
            }
            .show()
    }

    private fun startRealtime() {
        lifecycleScope.launch {
            try {
                val channel = SupabaseClient.client.channel("messages-$conversationId")
                realtimeChannel = channel

                val messageFlow = channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
                    table = "messages"
                }
                val readFlow = channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
                    table = "message_reads"
                }

                this@MessageActivity.lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    messageFlow.collect { action ->
                        val eventConvId = action.record.text("conversation_id")
                        if (eventConvId == conversationId) {
                            loadMessages()
                        }
                    }
                }

                this@MessageActivity.lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    readFlow.collect {
                        loadMessages()
                    }
                }

                channel.subscribe()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("CHAT_REALTIME", "Realtime connection failed", e)
                toast(e.message ?: "Realtime connection failed")
            }
        }
    }

    private fun loadMessages() {
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            try {
                val messages = SupabaseClient.client
                    .from("messages")
                    .select {
                        filter { eq("conversation_id", conversationId) }
                        order(column = "created_at", order = Order.ASCENDING)
                    }
                    .decodeList<JsonObject>()

                val currentUserId = SupabaseClient.client.auth.currentUserOrNull()?.id

                val readMessages = SupabaseClient.client
                    .from("message_reads")
                    .select()
                    .decodeList<JsonObject>()

                val readByOthers = readMessages
                    .filter { it.text("user_id") != currentUserId }
                    .mapNotNull { it.text("message_id") }
                    .toSet()

                val senderNames = if (isGroup) fetchProfilesMap() else emptyMap()

                markMessagesAsRead(messages)

                messagesContainer.removeAllViews()

                for (message in messages) {
                    val content = message.text("content") ?: ""
                    val senderId = message.text("sender_id")
                    val messageId = message.text("id")
                    val isMine = senderId == currentUserId

                    val bubble = LinearLayout(this@MessageActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(20, 12, 20, 12)
                        setBackgroundColor(
                            if (isMine) Color.rgb(190, 220, 255) else Color.WHITE
                        )
                    }

                    // В групповом чате показываем имя отправителя над чужими сообщениями
                    if (isGroup && !isMine && senderId != null) {
                        val authorView = TextView(this@MessageActivity).apply {
                            text = senderNames[senderId] ?: "Unknown"
                            textSize = 12f
                            setTextColor(Color.rgb(60, 85, 130))
                            setPadding(0, 0, 0, 4)
                        }
                        bubble.addView(authorView)
                    }

                    val textView = TextView(this@MessageActivity).apply {
                        text = if (isMine) {
                            val mark = if (messageId != null && messageId in readByOthers) "  ✓✓" else "  ✓"
                            content + mark
                        } else {
                            content
                        }
                        textSize = 16f
                        setTextColor(Color.rgb(23, 35, 61))
                    }
                    bubble.addView(textView)

                    val params = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        setMargins(8, 6, 8, 6)
                        gravity = if (isMine) Gravity.END else Gravity.START
                    }

                    messagesContainer.addView(bubble, params)
                }

                messagesScroll.post { messagesScroll.fullScroll(ScrollView.FOCUS_DOWN) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(e.message ?: "Could not load messages")
            }
        }
    }

    private fun sendMessage() {
        val content = edtMessage.text.toString().trim()
        if (content.isEmpty()) return

        lifecycleScope.launch {
            btnSend.isEnabled = false
            try {
                val userId = SupabaseClient.client.auth.currentUserOrNull()?.id
                    ?: throw Exception("Please sign in again")

                val message = buildJsonObject {
                    put("conversation_id", conversationId)
                    put("sender_id", userId)
                    put("content", content)
                }

                SupabaseClient.client.from("messages").insert(message)
                edtMessage.text.clear()
                loadMessages()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(e.message ?: "Message could not be sent")
            } finally {
                btnSend.isEnabled = true
            }
        }
    }

    override fun onDestroy() {
        val channel = realtimeChannel
        realtimeChannel = null

        if (channel != null) {
            MainScope().launch {
                try {
                    SupabaseClient.client.realtime.removeChannel(channel)
                } catch (e: Exception) {
                    Log.e("CHAT_REALTIME", "Could not remove channel", e)
                }
            }
        }
        super.onDestroy()
    }

    private fun markMessagesAsRead(messages: List<JsonObject>) {
        lifecycleScope.launch {
            try {
                val currentUserId = SupabaseClient.client.auth.currentUserOrNull()?.id ?: return@launch

                val readMessages = SupabaseClient.client
                    .from("message_reads")
                    .select { filter { eq("user_id", currentUserId) } }
                    .decodeList<JsonObject>()

                val readIds = readMessages.mapNotNull { it.text("message_id") }.toSet()

                val newReads = messages
                    .filter { it.text("sender_id") != currentUserId }
                    .mapNotNull { it.text("id") }
                    .filter { it !in readIds }
                    .map { messageId ->
                        buildJsonObject {
                            put("message_id", messageId)
                            put("user_id", currentUserId)
                        }
                    }

                if (newReads.isNotEmpty()) {
                    SupabaseClient.client.from("message_reads").upsert(newReads) {
                        onConflict = "message_id,user_id"
                        ignoreDuplicates = true
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(e.message ?: "Could not mark messages as read")
            }
        }
    }

    private suspend fun fetchProfilesMap(): Map<String, String> =
        SupabaseClient.client
            .from("profiles")
            .select()
            .decodeList<JsonObject>()
            .mapNotNull { profile ->
                val id = profile.text("id") ?: return@mapNotNull null
                val name = profile.text("display_name") ?: profile.text("username") ?: "Unknown"
                id to name
            }
            .toMap()

    private fun JsonObject.text(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
