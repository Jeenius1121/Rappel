package com.rappel.app.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Stockage des rappels dans un simple fichier JSON (robuste aux mises à jour :
 * pas de migration de base de données à gérer).
 */
object Repo {
    private const val TAG = "RappelRepo"
    private var file: File? = null
    private val _items = MutableStateFlow<List<Reminder>>(emptyList())
    val items: StateFlow<List<Reminder>> = _items.asStateFlow()
    private var lastId = 0L

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val f = File(context.applicationContext.filesDir, "reminders.json")
        file = f
        _items.value = load(f)
        lastId = _items.value.maxOfOrNull { it.id } ?: 0L
    }

    private fun load(f: File): List<Reminder> {
        val candidates = listOf(f, File(f.parentFile, f.name + ".bak"))
        for (c in candidates) {
            if (!c.exists()) continue
            try {
                val root = JSONObject(c.readText())
                val arr = root.optJSONArray("reminders") ?: JSONArray()
                return (0 until arr.length()).mapNotNull { i ->
                    runCatching { Reminder.fromJson(arr.getJSONObject(i)) }.getOrNull()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Lecture impossible de ${c.name}", e)
            }
        }
        return emptyList()
    }

    private fun save(list: List<Reminder>) {
        val f = file ?: return
        val root = JSONObject().apply {
            put("version", 1)
            put("reminders", JSONArray().apply { list.forEach { put(it.toJson()) } })
        }
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(root.toString())
        if (f.exists()) f.copyTo(File(f.parentFile, f.name + ".bak"), overwrite = true)
        if (!tmp.renameTo(f)) {
            f.writeText(root.toString())
            tmp.delete()
        }
    }

    @Synchronized
    fun newId(): Long {
        lastId = maxOf(lastId + 1, System.currentTimeMillis())
        return lastId
    }

    fun get(id: Long): Reminder? = _items.value.firstOrNull { it.id == id }

    @Synchronized
    fun upsert(r: Reminder): Reminder {
        val list = _items.value.toMutableList()
        val idx = list.indexOfFirst { it.id == r.id }
        if (idx >= 0) list[idx] = r else list.add(r)
        if (r.id > lastId) lastId = r.id
        _items.value = list
        save(list)
        return r
    }

    @Synchronized
    fun update(id: Long, transform: (Reminder) -> Reminder): Reminder? {
        val list = _items.value.toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return null
        val updated = transform(list[idx])
        list[idx] = updated
        _items.value = list
        save(list)
        return updated
    }

    @Synchronized
    fun updateAll(transform: (Reminder) -> Reminder) {
        val list = _items.value.map(transform)
        if (list != _items.value) {
            _items.value = list
            save(list)
        }
    }

    @Synchronized
    fun delete(id: Long): Reminder? {
        val r = get(id) ?: return null
        val list = _items.value.filter { it.id != id }
        _items.value = list
        save(list)
        return r
    }

    /** Supprime les tâches terminées depuis plus de [days] jours. */
    @Synchronized
    fun purgeDone(days: Int = 30) {
        val limit = System.currentTimeMillis() - days * 24L * 3600 * 1000
        val list = _items.value.filter { !(it.done && (it.doneAt ?: 0L) < limit) }
        if (list.size != _items.value.size) {
            _items.value = list
            save(list)
        }
    }
}
