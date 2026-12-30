package com.mundymorning.touchrecipe.data

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/**
 * Words being written in a sheet that has not been saved yet: a family story, a memory, a dedication. They are written to the phone
 * as they are typed, so a phone call, a flat battery or a stray swipe never costs anyone the story they were telling.
 */
class Unsaved(context: Context) {
    private val sp = context.getSharedPreferences("touch_recipe_unsaved", Context.MODE_PRIVATE)
    fun get(key: String): String? = sp.getString(key, null)
    fun put(key: String, value: String) { sp.edit().putString(key, value).apply() }
    fun clear(key: String) { sp.edit().remove(key).apply() }
    fun eraseAll() { sp.edit().clear().commit() }
}

/** One value that survives until it is saved ([done]) or given up on purpose ([done] as well). */
class UnsavedState<T>(private val store: Unsaved, private val key: String, private val initial: T, private val ser: KSerializer<T>) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val found: T? = store.get(key)?.let { runCatching { json.decodeFromString(ser, it) }.getOrNull() }?.takeIf { it != initial }
    /** True when this picks up where an interrupted edit stopped. */
    var continued by mutableStateOf(found != null); private set
    private var held by mutableStateOf(found ?: initial)
    var value: T
        get() = held
        set(v) { held = v; if (v == initial) store.clear(key) else store.put(key, json.encodeToString(ser, v)) }
    val changed: Boolean get() = held != initial
    fun startOver() { held = initial; continued = false; store.clear(key) }
    fun done() { store.clear(key) }
}

@Composable
fun <T> rememberUnsaved(store: Unsaved, key: String, initial: T, ser: KSerializer<T>): UnsavedState<T> = remember(key) { UnsavedState(store, key, initial, ser) }
