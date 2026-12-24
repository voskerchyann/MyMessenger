package com.example.mymessenger

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import io.github.jan.supabase.auth.*
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

class ChatActivity : AppCompatActivity() {

    private lateinit var usersContainer: LinearLayout
    private lateinit var chatsContainer: LinearLayout
    private lateinit var groupsContainer: LinearLayout

    private lateinit var edtSearch: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var txtNoUsers: TextView
    private lateinit var txtNoChats: TextView
    private lateinit var txtNoGroups: TextView

    private lateinit var btnCreateGroup: Button
    private lateinit var btnSettings: TextView

    private var users = listOf<JsonObject>()

    private var chatsJob: Job? = null
    private var groupsJob: Job? = null

    private data class DirectChat(
        val id: String,
        val name: String,
        val lastMessage: String,
        val unreadCount: Int,
        val sortDate: String
    )

    private data class GroupChat(
        val id: String,
        val name: String,
        val lastMessage: String,
        val unreadCount: Int,
        val sortDate: String
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_chat)

        usersContainer = findViewById(R.id.usersContainer)
        chatsContainer = findViewById(R.id.chatsContainer)
        groupsContainer = findViewById(R.id.groupsContainer)
        edtSearch = findViewById(R.id.edtSearch)
        progressBar = findViewById(R.id.progressBar)
        txtNoUsers = findViewById(R.id.txtNoUsers)
        txtNoChats = findViewById(R.id.txtNoChats)
        txtNoGroups = findViewById(R.id.txtNoGroups)
        btnCreateGroup = findViewById(R.id.btnCreateGroup)
        btnSettings = findViewById(R.id.btnSettings)

        btnSettings.setOnClickListener {
            val popup = PopupMenu(this, btnSettings)
            popup.menu.add("Log out")
            popup.setOnMenuItemClickListener { item ->
                if (item.title == "Log out") logout()
                true
            }
            popup.show()
        }

        edtSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                showUsers(s.toString())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnCreateGroup.setOnClickListener { showCreateGroupDialog() }

        loadUsers()
        startRealtime()
    }

    override fun onResume() {
        super.onResume()
        loadChats()
        loadGroups()
    }

    private fun logout() {
        lifecycleScope.launch {
            try {
                SupabaseClient.client.auth.signOut()

                val intent = Intent(this@ChatActivity, MainActivity::class.java)
                intent.flags =
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                startActivity(intent)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast(e.message ?: "Logout failed")
            }
        }
    }

    private fun startRealtime() {
        lifecycleScope.launch {
            val channel = SupabaseClient.client.channel("chat-list-updates")
            try {
                channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
                    table = "messages"
                }.onEach {
                    loadChats()
                    loadGroups()
                }.launchIn(this)

                channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
                    table = "message_reads"
                }.onEach {
                    loadChats()
                    loadGroups()
                }.launchIn(this)

                channel.subscribe(blockUntilSubscribed = true)
                loadChats()
                loadGroups()
                awaitCancellation()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast(e.message ?: "Realtime connection failed")
            } finally {
                withContext(NonCancellable) {
                    SupabaseClient.client.realtime.removeChannel(channel)
                }
            }
        }
    }

    private fun loadUsers() {
        lifecycleScope.launch {
            progressBar.visibility = View.VISIBLE
            txtNoUsers.visibility = View.GONE

            try {
                val currentUserId = SupabaseClient.client.auth.currentUserOrNull()?.id

                users = SupabaseClient.client
                    .from("profiles")
                    .select()
                    .decodeList<JsonObject>()
                    .filter { it.text("id") != currentUserId }

                showUsers(edtSearch.text.toString())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                txtNoUsers.text = e.message ?: "Could not load users"
                txtNoUsers.visibility = View.VISIBLE
            } finally {
                progressBar.visibility = View.GONE
            }
        }
    }

    private fun showUsers(search: String) {
        usersContainer.removeAllViews()

        val filteredUsers = users.filter {
            (it.text("username") ?: "").contains(search, ignoreCase = true) ||
                    (it.text("display_name") ?: "").contains(search, ignoreCase = true)
        }

        if (filteredUsers.isEmpty()) {
            txtNoUsers.text = "No users found"
            txtNoUsers.visibility = View.VISIBLE
            return
        }

        txtNoUsers.visibility = View.GONE

        for (user in filteredUsers) {
            val username = user.text("username") ?: "Unknown"
            val displayName = user.text("display_name") ?: username

            val userLayout = LinearLayout(this)
            userLayout.orientation = LinearLayout.VERTICAL
            userLayout.setPadding(20, 20, 20, 20)
            userLayout.setBackgroundColor(Color.WHITE)

            val nameText = TextView(this)
            nameText.text = displayName
            nameText.textSize = 18f
            nameText.setTextColor(Color.rgb(23, 35, 61))

            val usernameText = TextView(this)
            usernameText.text = "@$username"
            usernameText.textSize = 14f
            usernameText.setTextColor(Color.GRAY)

            userLayout.addView(nameText)
            userLayout.addView(usernameText)
            usersContainer.addView(userLayout, rowParams(12))

            userLayout.setOnClickListener {
                val otherUserId = user.text("id")
                if (otherUserId == null) {
                    showToast("User ID not found")
                } else {
                    openConversation(otherUserId, displayName)
                }
            }
        }
    }

    private fun openConversation(otherUserId: String, displayName: String) {
        lifecycleScope.launch {
            try {
                val conversationId = SupabaseClient.client.postgrest
                    .rpc(
                        "get_or_create_direct_conversation",
                        buildJsonObject { put("other_user_id", otherUserId) }
                    )
                    .decodeAs<String>()

                openChat(conversationId, displayName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast(e.message ?: "Could not open chat")
            }
        }
    }

    private fun loadChats() {
        chatsJob?.cancel()
        chatsJob = lifecycleScope.launch {
            try {
                val userId = SupabaseClient.client.auth.currentUserOrNull()?.id
                    ?: return@launch

                val memberships = SupabaseClient.client
                    .from("conversation_members")
                    .select { filter { eq("user_id", userId) } }
                    .decodeList<JsonObject>()

                val readIds = SupabaseClient.client
                    .from("message_reads")
                    .select { filter { eq("user_id", userId) } }
                    .decodeList<JsonObject>()
                    .mapNotNull { it.text("message_id") }
                    .toSet()

                val directChats = mutableListOf<DirectChat>()

                for (membership in memberships) {
                    val conversationId = membership.text("conversation_id") ?: continue

                    val conversation = SupabaseClient.client
                        .from("conversations")
                        .select { filter { eq("id", conversationId) } }
                        .decodeList<JsonObject>()
                        .firstOrNull() ?: continue

                    if (conversation.text("type") != "direct") continue

                    val otherUserId = SupabaseClient.client
                        .from("conversation_members")
                        .select { filter { eq("conversation_id", conversationId) } }
                        .decodeList<JsonObject>()
                        .firstOrNull { it.text("user_id") != userId }
                        ?.text("user_id") ?: continue

                    val profile = SupabaseClient.client
                        .from("profiles")
                        .select { filter { eq("id", otherUserId) } }
                        .decodeList<JsonObject>()
                        .firstOrNull() ?: continue

                    val displayName = profile.text("display_name")
                        ?: profile.text("username")
                        ?: "Unknown"

                    val messages = SupabaseClient.client
                        .from("messages")
                        .select { filter { eq("conversation_id", conversationId) } }
                        .decodeList<JsonObject>()

                    val lastMessage = messages.maxByOrNull { it.text("created_at") ?: "" }

                    val unreadCount = messages.count {
                        val messageId = it.text("id")
                        it.text("sender_id") != userId &&
                                messageId != null &&
                                messageId !in readIds
                    }

                    directChats.add(
                        DirectChat(
                            conversationId,
                            displayName,
                            lastMessage?.text("content") ?: "No messages yet",
                            unreadCount,
                            lastMessage?.text("created_at")
                                ?: conversation.text("created_at")
                                ?: ""
                        )
                    )
                }

                showChats(directChats.sortedByDescending { it.sortDate })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                txtNoChats.text = e.message ?: "Could not load chats"
                txtNoChats.visibility = View.VISIBLE
            }
        }
    }

    private fun showChats(chats: List<DirectChat>) {
        chatsContainer.removeAllViews()

        for (chat in chats) {
            val chatLayout = LinearLayout(this)
            chatLayout.orientation = LinearLayout.HORIZONTAL
            chatLayout.gravity = Gravity.CENTER_VERTICAL
            chatLayout.setPadding(20, 20, 20, 20)
            chatLayout.setBackgroundColor(Color.WHITE)

            val textLayout = LinearLayout(this)
            textLayout.orientation = LinearLayout.VERTICAL

            val nameText = TextView(this)
            nameText.text = chat.name
            nameText.textSize = 17f
            nameText.setTextColor(Color.rgb(23, 35, 61))

            val messageText = TextView(this)
            messageText.text = chat.lastMessage
            messageText.textSize = 14f
            messageText.setTextColor(Color.GRAY)

            textLayout.addView(nameText)
            textLayout.addView(messageText)

            chatLayout.addView(
                textLayout,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )

            if (chat.unreadCount > 0) {
                val unreadText = TextView(this)
                unreadText.text = chat.unreadCount.toString()
                unreadText.textSize = 13f
                unreadText.setTextColor(Color.WHITE)
                unreadText.gravity = Gravity.CENTER
                unreadText.setPadding(12, 6, 12, 6)
                unreadText.setBackgroundColor(Color.rgb(40, 167, 69))
                chatLayout.addView(unreadText)
            }

            chatsContainer.addView(chatLayout, rowParams(10))
            chatLayout.setOnClickListener { openChat(chat.id, chat.name) }
        }

        txtNoChats.text = "No chats yet"
        txtNoChats.visibility = if (chats.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showCreateGroupDialog() {
        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.setPadding(40, 20, 40, 10)

        val groupNameInput = EditText(this)
        groupNameInput.hint = "Group name"
        layout.addView(groupNameInput)

        val selectedUserIds = mutableSetOf<String>()

        val usersLayout = LinearLayout(this)
        usersLayout.orientation = LinearLayout.VERTICAL

        for (user in users) {
            val userId = user.text("id") ?: continue

            val checkBox = CheckBox(this)
            checkBox.text = user.text("display_name") ?: user.text("username") ?: "Unknown"
            checkBox.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) selectedUserIds.add(userId) else selectedUserIds.remove(userId)
            }
            usersLayout.addView(checkBox)
        }

        val scrollView = ScrollView(this)
        scrollView.addView(usersLayout)

        val scrollParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            400
        )
        scrollParams.topMargin = 20
        layout.addView(scrollView, scrollParams)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Create group")
            .setView(layout)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val groupName = groupNameInput.text.toString().trim()

                if (groupName.isEmpty()) {
                    groupNameInput.error = "Enter group name"
                    return@setOnClickListener
                }

                if (selectedUserIds.isEmpty()) {
                    showToast("Select at least one member")
                    return@setOnClickListener
                }

                dialog.dismiss()
                createGroup(groupName, selectedUserIds.toList())
            }
        }

        dialog.show()
    }

    private fun createGroup(groupName: String, memberIds: List<String>) {
        lifecycleScope.launch {
            try {
                val conversationId = SupabaseClient.client.postgrest
                    .rpc(
                        "create_group_conversation",
                        buildJsonObject {
                            put("group_title", groupName)
                            put("member_ids", JsonArray(memberIds.map { JsonPrimitive(it) }))
                        }
                    )
                    .decodeAs<String>()

                showToast("Group created!")
                openChat(conversationId, groupName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast(e.message ?: "Could not create group")
            }
        }
    }

    private fun loadGroups() {
        groupsJob?.cancel()
        groupsJob = lifecycleScope.launch {
            try {
                val userId = SupabaseClient.client.auth.currentUserOrNull()?.id
                    ?: return@launch

                val memberships = SupabaseClient.client
                    .from("conversation_members")
                    .select { filter { eq("user_id", userId) } }
                    .decodeList<JsonObject>()

                val readIds = SupabaseClient.client
                    .from("message_reads")
                    .select { filter { eq("user_id", userId) } }
                    .decodeList<JsonObject>()
                    .mapNotNull { it.text("message_id") }
                    .toSet()

                val groups = mutableListOf<GroupChat>()

                for (membership in memberships) {
                    val id = membership.text("conversation_id") ?: continue

                    val conversation = SupabaseClient.client
                        .from("conversations")
                        .select { filter { eq("id", id) } }
                        .decodeList<JsonObject>()
                        .firstOrNull() ?: continue

                    if (conversation.text("type") != "group") continue

                    val title = conversation.text("title") ?: "Group"

                    val messages = SupabaseClient.client
                        .from("messages")
                        .select { filter { eq("conversation_id", id) } }
                        .decodeList<JsonObject>()

                    val lastMessage = messages.maxByOrNull { it.text("created_at") ?: "" }

                    val unreadCount = messages.count {
                        val messageId = it.text("id")
                        it.text("sender_id") != userId &&
                                messageId != null &&
                                messageId !in readIds
                    }

                    groups.add(
                        GroupChat(
                            id,
                            title,
                            lastMessage?.text("content") ?: "No messages yet",
                            unreadCount,
                            lastMessage?.text("created_at")
                                ?: conversation.text("created_at")
                                ?: ""
                        )
                    )
                }

                showGroups(groups.sortedByDescending { it.sortDate })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                txtNoGroups.text = e.message ?: "Could not load groups"
                txtNoGroups.visibility = View.VISIBLE
            }
        }
    }

    private fun showGroups(groups: List<GroupChat>) {
        groupsContainer.removeAllViews()

        for (group in groups) {
            val groupLayout = LinearLayout(this)
            groupLayout.orientation = LinearLayout.HORIZONTAL
            groupLayout.gravity = Gravity.CENTER_VERTICAL
            groupLayout.setPadding(20, 20, 20, 20)
            groupLayout.setBackgroundColor(Color.WHITE)

            val icon = TextView(this)
            icon.text = "👥"
            icon.textSize = 24f
            icon.setPadding(0, 0, 15, 0)

            val textLayout = LinearLayout(this)
            textLayout.orientation = LinearLayout.VERTICAL

            val nameText = TextView(this)
            nameText.text = group.name
            nameText.textSize = 17f
            nameText.setTextColor(Color.rgb(23, 35, 61))

            val messageText = TextView(this)
            messageText.text = group.lastMessage
            messageText.textSize = 14f
            messageText.setTextColor(Color.GRAY)

            textLayout.addView(nameText)
            textLayout.addView(messageText)

            groupLayout.addView(icon)
            groupLayout.addView(
                textLayout,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )

            if (group.unreadCount > 0) {
                val unreadText = TextView(this)
                unreadText.text = group.unreadCount.toString()
                unreadText.textSize = 13f
                unreadText.setTextColor(Color.WHITE)
                unreadText.gravity = Gravity.CENTER
                unreadText.setPadding(12, 6, 12, 6)
                unreadText.setBackgroundColor(Color.rgb(40, 167, 69))
                groupLayout.addView(unreadText)
            }

            groupsContainer.addView(groupLayout, rowParams(10))
            groupLayout.setOnClickListener { openChat(group.id, group.name) }
        }

        txtNoGroups.visibility = if (groups.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun openChat(conversationId: String, chatName: String) {
        val intent = Intent(this, MessageActivity::class.java)
        intent.putExtra("conversationId", conversationId)
        intent.putExtra("chatName", chatName)
        startActivity(intent)
    }

    private fun rowParams(bottomMargin: Int): LinearLayout.LayoutParams {
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.setMargins(0, 0, 0, bottomMargin)
        return params
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun JsonObject.text(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull
}