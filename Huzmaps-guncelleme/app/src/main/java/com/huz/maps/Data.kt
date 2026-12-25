package com.huz.maps

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class Place(val name: String, val lat: Double, val lon: Double, val fav: Boolean = false,
    val sound: String = "", val radius: Int = 0) {
    val coords get() = "%.6f, %.6f".format(java.util.Locale.US, lat, lon)
    fun json() = JSONObject().put("n", name).put("a", lat).put("o", lon).put("f", fav).put("s", sound).put("r", radius)
}

class Store(context: Context) {
    private val p = context.getSharedPreferences("huzmaps", Context.MODE_PRIVATE)
    var dark: Boolean
        get() = p.getBoolean("dark", true)
        set(v) = p.edit().putBoolean("dark", v).apply()

    fun load(key: String): List<Place> = runCatching {
        val a = JSONArray(p.getString(key, "[]"))
        List(a.length()) { a.getJSONObject(it).run { Place(getString("n"), getDouble("a"), getDouble("o"), optBoolean("f"), optString("s"), optInt("r")) } }
    }.getOrDefault(emptyList())

    fun save(key: String, list: List<Place>) =
        p.edit().putString(key, JSONArray(list.map { it.json() }).toString()).apply()
}

object Nominatim {
    private var last = 0L
    private val cache = HashMap<String, List<Place>>()

    suspend fun search(query: String): List<Place> {
        cache[query]?.let { return it }
        // Nominatim kuralı: saniyede en fazla 1 istek
        delay((last + 1100 - System.currentTimeMillis()).coerceAtLeast(0))
        last = System.currentTimeMillis()
        return withContext(Dispatchers.IO) {
            val c = URL("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=8&accept-language=tr&q=${Uri.encode(query)}")
                .openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 10000
                c.readTimeout = 10000
                c.setRequestProperty("User-Agent", "Huzmaps/1.0 (com.huz.maps)")
                check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
                val a = JSONArray(c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                List(a.length()) { a.getJSONObject(it).run { Place(getString("display_name"), getDouble("lat"), getDouble("lon")) } }
            } finally { c.disconnect() }
        }.also { cache[query] = it }
    }
}
