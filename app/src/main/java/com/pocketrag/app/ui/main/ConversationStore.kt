package com.pocketrag.app.ui.main

import android.content.Context
import android.content.SharedPreferences
import com.pocketrag.app.ui.main.MainContract.ChatMessage
import com.pocketrag.app.ui.main.MainContract.Conversation
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists multiple conversations per workspace.
 *
 * Layout in SharedPreferences:
 *   - "ws_{workspaceId}_ids"     -> JSON array of conversation IDs (most recent first)
 *   - "ws_{workspaceId}_active"  -> active conversation ID
 *   - "conv_{id}"                -> JSON object with title, workspaceId, timestamps, messages
 *
 * Messages are capped at [MAX_TURNS_PER_CONV]; total conversations per workspace at
 * [MAX_CONVS_PER_WORKSPACE] (oldest pruned when exceeded).
 */
object ConversationStore {
    private const val PREFS = "pocketrag_conversations"
    private const val MAX_TURNS_PER_CONV = 100
    private const val MAX_CONVS_PER_WORKSPACE = 50
    private const val LEGACY_PREFS = "pocketrag_chat_history"

    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        migrateLegacyIfNeeded(context)
    }

    private fun migrateLegacyIfNeeded(context: Context) {
        if (prefs.getBoolean("migrated_v1", false)) return
        val legacy = context.applicationContext.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        val all = legacy.all
        val editor = prefs.edit()
        for ((key, value) in all) {
            if (!key.startsWith("history_") || value !is String || value.isBlank()) continue
            val wsId = key.removePrefix("history_").toLongOrNull() ?: continue
            val messages = try {
                val arr = JSONArray(value)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    ChatMessage(
                        id = o.optLong("id", System.currentTimeMillis()),
                        query = o.optString("q"),
                        response = o.optString("r"),
                        timestamp = o.optLong("t", System.currentTimeMillis()),
                        citations = o.optJSONArray("c")?.let { c ->
                            (0 until c.length()).map { c.getString(it) }
                        } ?: emptyList(),
                        reasoningUsed = o.optBoolean("rsn", false),
                    )
                }
            } catch (_: Throwable) {
                emptyList()
            }
            if (messages.isEmpty()) continue
            val convId = messages.first().timestamp
            val title = makeTitle(messages.first().query)
            val conv = Conversation(
                id = convId,
                workspaceId = wsId,
                title = title,
                createdAt = messages.first().timestamp,
                updatedAt = messages.last().timestamp,
                messages = messages,
            )
            writeConversation(editor, conv)
            val ids = listOf(convId)
            editor.putString(idsKey(wsId), JSONArray(ids).toString())
            editor.putLong(activeKey(wsId), convId)
        }
        editor.putBoolean("migrated_v1", true)
        editor.apply()
    }

    /** All conversation summaries for a workspace, most-recent first. */
    fun listForWorkspace(workspaceId: Long): List<Conversation> {
        if (!::prefs.isInitialized) return emptyList()
        val ids = readIds(workspaceId)
        return ids.mapNotNull { readConversation(it) }
            .sortedByDescending { it.updatedAt }
    }

    fun activeConversationId(workspaceId: Long): Long? {
        if (!::prefs.isInitialized) return null
        val raw = prefs.getLong(activeKey(workspaceId), -1L)
        return if (raw <= 0L) null else raw
    }

    fun setActive(workspaceId: Long, conversationId: Long) {
        if (!::prefs.isInitialized) return
        prefs.edit().putLong(activeKey(workspaceId), conversationId).apply()
    }

    fun getConversation(conversationId: Long): Conversation? {
        if (!::prefs.isInitialized) return null
        return readConversation(conversationId)
    }

    /**
     * Creates a new empty conversation in [workspaceId] and sets it as active.
     * Title is "New chat" until the first user message arrives.
     */
    fun createNew(workspaceId: Long): Conversation {
        val now = System.currentTimeMillis()
        val conv = Conversation(
            id = now,
            workspaceId = workspaceId,
            title = "New chat",
            createdAt = now,
            updatedAt = now,
            messages = emptyList(),
        )
        val editor = prefs.edit()
        writeConversation(editor, conv)
        val ids = (listOf(conv.id) + readIds(workspaceId)).distinct()
            .take(MAX_CONVS_PER_WORKSPACE)
        editor.putString(idsKey(workspaceId), JSONArray(ids).toString())
        editor.putLong(activeKey(workspaceId), conv.id)
        editor.apply()
        // Trim conversations beyond cap.
        pruneOverflow(workspaceId)
        return conv
    }

    /** Saves a conversation's messages and bumps updatedAt; auto-titles from first user query. */
    fun saveMessages(conversationId: Long, messages: List<ChatMessage>) {
        if (!::prefs.isInitialized) return
        val existing = readConversation(conversationId) ?: return
        val trimmed = messages.takeLast(MAX_TURNS_PER_CONV)
        val title = if (existing.title.equals("New chat", ignoreCase = true) && trimmed.isNotEmpty()) {
            makeTitle(trimmed.first().query)
        } else existing.title
        val updated = existing.copy(
            title = title,
            messages = trimmed,
            updatedAt = trimmed.lastOrNull()?.timestamp ?: existing.updatedAt,
        )
        val editor = prefs.edit()
        writeConversation(editor, updated)
        // Ensure this id is registered in the workspace's id list.
        val ids = (listOf(updated.id) + readIds(updated.workspaceId).filter { it != updated.id })
        editor.putString(idsKey(updated.workspaceId), JSONArray(ids).toString())
        editor.apply()
    }

    fun rename(conversationId: Long, newTitle: String) {
        val existing = readConversation(conversationId) ?: return
        val safe = newTitle.trim().take(80).ifBlank { "Untitled" }
        val editor = prefs.edit()
        writeConversation(editor, existing.copy(title = safe))
        editor.apply()
    }

    fun delete(conversationId: Long): Boolean {
        if (!::prefs.isInitialized) return false
        val conv = readConversation(conversationId) ?: return false
        val editor = prefs.edit()
        editor.remove(convKey(conversationId))
        val ids = readIds(conv.workspaceId).filter { it != conversationId }
        editor.putString(idsKey(conv.workspaceId), JSONArray(ids).toString())
        // If we just removed the active one, point active at the next most-recent.
        val activeRaw = prefs.getLong(activeKey(conv.workspaceId), -1L)
        if (activeRaw == conversationId) {
            val next = ids.firstOrNull()
            if (next != null) editor.putLong(activeKey(conv.workspaceId), next)
            else editor.remove(activeKey(conv.workspaceId))
        }
        editor.apply()
        return true
    }

    fun clearWorkspace(workspaceId: Long) {
        if (!::prefs.isInitialized) return
        val editor = prefs.edit()
        for (id in readIds(workspaceId)) editor.remove(convKey(id))
        editor.remove(idsKey(workspaceId))
        editor.remove(activeKey(workspaceId))
        editor.apply()
    }

    // --- internal ---

    private fun pruneOverflow(workspaceId: Long) {
        val ids = readIds(workspaceId)
        if (ids.size <= MAX_CONVS_PER_WORKSPACE) return
        val keep = ids.take(MAX_CONVS_PER_WORKSPACE)
        val drop = ids.drop(MAX_CONVS_PER_WORKSPACE)
        val editor = prefs.edit()
        for (id in drop) editor.remove(convKey(id))
        editor.putString(idsKey(workspaceId), JSONArray(keep).toString())
        editor.apply()
    }

    private fun readIds(workspaceId: Long): List<Long> {
        val raw = prefs.getString(idsKey(workspaceId), null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.getLong(it) }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun readConversation(id: Long): Conversation? {
        val raw = prefs.getString(convKey(id), null) ?: return null
        return try {
            val o = JSONObject(raw)
            val msgsArr = o.optJSONArray("msgs") ?: JSONArray()
            val msgs = (0 until msgsArr.length()).map { i ->
                val m = msgsArr.getJSONObject(i)
                ChatMessage(
                    id = m.optLong("id", System.currentTimeMillis()),
                    query = m.optString("q"),
                    response = m.optString("r"),
                    timestamp = m.optLong("t", System.currentTimeMillis()),
                    citations = m.optJSONArray("c")?.let { c ->
                        (0 until c.length()).map { c.getString(it) }
                    } ?: emptyList(),
                    reasoningUsed = m.optBoolean("rsn", false),
                )
            }
            Conversation(
                id = id,
                workspaceId = o.optLong("ws", 0L),
                title = o.optString("title", "Untitled"),
                createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
                messages = msgs,
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeConversation(editor: SharedPreferences.Editor, conv: Conversation) {
        val o = JSONObject()
        o.put("ws", conv.workspaceId)
        o.put("title", conv.title)
        o.put("createdAt", conv.createdAt)
        o.put("updatedAt", conv.updatedAt)
        val arr = JSONArray()
        for (m in conv.messages) {
            val mo = JSONObject()
            mo.put("id", m.id)
            mo.put("q", m.query)
            mo.put("r", m.response)
            mo.put("t", m.timestamp)
            mo.put("rsn", m.reasoningUsed)
            val c = JSONArray()
            m.citations.forEach { c.put(it) }
            mo.put("c", c)
            arr.put(mo)
        }
        o.put("msgs", arr)
        editor.putString(convKey(conv.id), o.toString())
    }

    private fun makeTitle(firstQuery: String): String {
        val cleaned = firstQuery.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isBlank()) return "New chat"
        return if (cleaned.length <= 48) cleaned else cleaned.take(48).trimEnd() + "…"
    }

    private fun idsKey(workspaceId: Long) = "ws_${workspaceId}_ids"
    private fun activeKey(workspaceId: Long) = "ws_${workspaceId}_active"
    private fun convKey(conversationId: Long) = "conv_$conversationId"
}
