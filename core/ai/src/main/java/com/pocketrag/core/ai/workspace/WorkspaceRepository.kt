package com.pocketrag.core.ai.workspace

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * A workspace (a.k.a. "notebook") groups a subset of documents and pairs them
 * with their own system prompt. Switching workspaces filters retrieval to
 * that workspace's chunks and applies its custom persona.
 */
data class Workspace(
    val id: Long,
    val name: String,
    val systemPrompt: String,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("systemPrompt", systemPrompt)
    }

    companion object {
        const val DEFAULT_ID: Long = 0L
        const val DEFAULT_NAME: String = "Default"

        fun fromJson(o: JSONObject): Workspace = Workspace(
            id = o.getLong("id"),
            name = o.getString("name"),
            systemPrompt = o.optString("systemPrompt", ""),
        )
    }
}

/**
 * SharedPreferences-backed list of workspaces. Survives process restart but is
 * device-local. The Default workspace (id = 0) is always present.
 */
object WorkspaceRepository {
    private const val PREFS = "pocketrag_workspaces"
    private const val KEY_LIST = "workspaces"
    private const val KEY_ACTIVE = "active_workspace_id"

    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Ensure Default workspace exists.
        if (getAll().none { it.id == Workspace.DEFAULT_ID }) {
            save(
                listOf(
                    Workspace(
                        id = Workspace.DEFAULT_ID,
                        name = Workspace.DEFAULT_NAME,
                        systemPrompt = "",
                    )
                ) + getAll()
            )
        }
    }

    fun getAll(): List<Workspace> {
        val raw = prefs.getString(KEY_LIST, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { Workspace.fromJson(arr.getJSONObject(it)) }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun activeId(): Long = prefs.getLong(KEY_ACTIVE, Workspace.DEFAULT_ID)

    fun setActive(id: Long) {
        prefs.edit().putLong(KEY_ACTIVE, id).apply()
    }

    fun active(): Workspace {
        val id = activeId()
        return getAll().firstOrNull { it.id == id }
            ?: Workspace(Workspace.DEFAULT_ID, Workspace.DEFAULT_NAME, "")
    }

    fun create(name: String, systemPrompt: String): Workspace {
        val existing = getAll()
        val newId = (existing.maxOfOrNull { it.id } ?: 0L) + 1L
        val w = Workspace(id = newId, name = name.trim().ifBlank { "Untitled" }, systemPrompt = systemPrompt)
        save(existing + w)
        return w
    }

    fun update(workspace: Workspace) {
        val list = getAll().map { if (it.id == workspace.id) workspace else it }
        save(list)
    }

    fun delete(id: Long): Boolean {
        if (id == Workspace.DEFAULT_ID) return false
        val list = getAll().filter { it.id != id }
        save(list)
        if (activeId() == id) setActive(Workspace.DEFAULT_ID)
        return true
    }

    private fun save(list: List<Workspace>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(KEY_LIST, arr.toString()).apply()
    }
}
