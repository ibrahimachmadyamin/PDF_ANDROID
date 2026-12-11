package com.pdfku.app.data

import android.content.Context
import com.pdfku.app.model.NormPoint
import com.pdfku.app.model.SavedSignature
import org.json.JSONArray
import org.json.JSONObject

class SignatureRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getSignatures(): List<SavedSignature> {
        val raw = prefs.getString(KEY_SIGNATURES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val strokesJson = obj.getJSONArray("strokes")
                    val strokes = buildList {
                        for (s in 0 until strokesJson.length()) {
                            val strokeArr = strokesJson.getJSONArray(s)
                            val pts = buildList {
                                for (p in 0 until strokeArr.length()) {
                                    val pt = strokeArr.getJSONObject(p)
                                    add(
                                        NormPoint(
                                            x = pt.getDouble("x").toFloat(),
                                            y = pt.getDouble("y").toFloat()
                                        )
                                    )
                                }
                            }
                            if (pts.isNotEmpty()) add(pts)
                        }
                    }
                    add(
                        SavedSignature(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            strokes = strokes
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveSignature(signature: SavedSignature) {
        val current = getSignatures().filterNot { it.id == signature.id }.toMutableList()
        current.add(0, signature)
        persist(current.take(MAX_SIGNATURES))
    }

    fun deleteSignature(id: String) {
        val current = getSignatures().filterNot { it.id == id }
        persist(current)
    }

    private fun persist(list: List<SavedSignature>) {
        val array = JSONArray()
        list.forEach { sig ->
            val strokesJson = JSONArray()
            sig.strokes.forEach { stroke ->
                val strokeArr = JSONArray()
                stroke.forEach { pt ->
                    strokeArr.put(
                        JSONObject().apply {
                            put("x", pt.x.toDouble())
                            put("y", pt.y.toDouble())
                        }
                    )
                }
                strokesJson.put(strokeArr)
            }
            array.put(
                JSONObject().apply {
                    put("id", sig.id)
                    put("name", sig.name)
                    put("strokes", strokesJson)
                }
            )
        }
        prefs.edit().putString(KEY_SIGNATURES, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "pdfku_signatures"
        private const val KEY_SIGNATURES = "saved_signatures"
        private const val MAX_SIGNATURES = 10
    }
}

