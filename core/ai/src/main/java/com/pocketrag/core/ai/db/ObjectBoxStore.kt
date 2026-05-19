package com.pocketrag.core.ai.db

import android.content.Context
import io.objectbox.Box
import io.objectbox.BoxStore

/**
 * Singleton for initializing and accessing the ObjectBox database.
 */
object ObjectBoxStore {
    lateinit var store: BoxStore
        private set

    val isInitialized: Boolean
        get() = this::store.isInitialized

    /**
     * Initializes the ObjectBox store. Should be called once in the Application class.
     */
    fun init(context: Context) {
        if (!this::store.isInitialized) {
            store = MyObjectBox.builder()
                .androidContext(context.applicationContext)
                .build()
        }
    }

    fun ensureInitialized(context: Context) {
        if (!isInitialized) {
            init(context)
        }
    }

    /**
     * Helper to get the Box for TextChunk entities.
     */
    val textChunkBox: Box<TextChunk>
        get() = store.boxFor(TextChunk::class.java)
}
