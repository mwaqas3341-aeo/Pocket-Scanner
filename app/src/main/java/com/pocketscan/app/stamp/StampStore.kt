package com.pocketscan.app.stamp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * The shelf of saved stamps and signatures.
 *
 * Files, not database rows, on purpose: a new Room column means a schema version bump and a
 * migration for every existing install, while a small `index.json` next to the PNGs gets the
 * same job done with no upgrade risk. Losing this index is harmless — the PNGs still exist
 * and can be re-imported.
 */
class StampStore(context: Context) {

    private val dir = File(context.filesDir, "stamps").apply { if (!exists()) mkdirs() }
    private val indexFile = File(dir, "index.json")

    fun list(): List<Stamp> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val array = JSONArray(indexFile.readText())
            (0 until array.length()).mapNotNull { index ->
                val json = array.optJSONObject(index) ?: return@mapNotNull null
                val path = json.optString("path")
                if (path.isBlank() || !File(path).exists()) return@mapNotNull null
                Stamp(
                    id = json.optString("id"),
                    name = json.optString("name").ifBlank { "Mark" },
                    kind = StampKind.fromName(json.optString("kind")),
                    path = path,
                    createdAt = json.optLong("createdAt"),
                    width = json.optInt("width"),
                    height = json.optInt("height")
                )
            }
        }.getOrElse { emptyList() }
    }

    /** Stores a *prepared* (transparent) bitmap and returns the saved mark. */
    fun save(bitmap: Bitmap, name: String, kind: StampKind): Stamp? {
        val id = UUID.randomUUID().toString()
        val file = File(dir, "$id.png")
        val written = runCatching {
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }.isSuccess
        if (!written) return null

        val stamp = Stamp(
            id = id,
            name = name.ifBlank { if (kind == StampKind.SIGNATURE) "Signature" else "Stamp" },
            kind = kind,
            path = file.absolutePath,
            createdAt = System.currentTimeMillis(),
            width = bitmap.width,
            height = bitmap.height
        )
        writeIndex(list() + stamp)
        return stamp
    }

    fun delete(stamp: Stamp) {
        runCatching { File(stamp.path).delete() }
        writeIndex(list().filterNot { it.id == stamp.id })
    }

    fun load(stamp: Stamp): Bitmap? = runCatching {
        BitmapFactory.decodeFile(stamp.path)?.copy(Bitmap.Config.ARGB_8888, false)
    }.getOrNull()

    private fun writeIndex(stamps: List<Stamp>) {
        val array = JSONArray()
        stamps.forEach { stamp ->
            array.put(
                JSONObject().apply {
                    put("id", stamp.id)
                    put("name", stamp.name)
                    put("kind", stamp.kind.name)
                    put("path", stamp.path)
                    put("createdAt", stamp.createdAt)
                    put("width", stamp.width)
                    put("height", stamp.height)
                }
            )
        }
        runCatching { indexFile.writeText(array.toString()) }
    }
}
