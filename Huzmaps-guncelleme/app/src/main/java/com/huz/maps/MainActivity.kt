package com.huz.maps

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.RectF
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

class MainActivity : ComponentActivity() {
    lateinit var mapView: MapView
    lateinit var store: Store
    private var map: MapLibreMap? = null
    val saved = mutableStateListOf<Place>()
    val recent = mutableStateListOf<Place>()
    var selected by mutableStateOf<Place?>(null)
    var dark by mutableStateOf(true)

    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasLocation()) { locate(); syncAlarm() } else toast("Konum izni verilmedi. Haritayı izinsiz de kullanabilirsiniz.")
    }

    private val notify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private var target: Place? = null
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val p = target
        if (uri != null && p != null) runCatching {
            val file = java.io.File(filesDir, "ses_${System.currentTimeMillis()}")
            contentResolver.openInputStream(uri)!!.use { i -> file.outputStream().use { i.copyTo(it) } }
            put(p.copy(sound = file.absolutePath, radius = if (p.radius > 0) p.radius else 100))
        }.onFailure { toast("Ses dosyası okunamadı.") }
    }

    fun pickSound(p: Place) { target = p; picker.launch(arrayOf("audio/*")) }

    fun syncAlarm() {
        val service = android.content.Intent(this, AlarmService::class.java)
        if (store.load("saved").none { it.radius > 0 }) { stopService(service); return }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            toast("Alarm için konum düğmesine basıp 'kesin konum' izni verin.")
            return
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        runCatching { if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service) }.onFailure { toast("Alarm başlatılamadı.") }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        store = Store(this)
        dark = store.dark
        saved.addAll(store.load("saved"))
        recent.addAll(store.load("recent"))
        MapLibre.getInstance(this)
        mapView = MapView(this)
        mapView.onCreate(state)
        mapView.addOnDidFailLoadingMapListener { toast("Harita yüklenemedi. İnternetinizi kontrol edin.") }
        mapView.getMapAsync { m ->
            map = m
            turkey()
            applyStyle()
            m.addOnMapLongClickListener { select(Place("İşaretçi", it.latitude, it.longitude)); true }
            m.addOnMapClickListener { ll ->
                val s = m.projection.toScreenLocation(ll)
                val hit = m.queryRenderedFeatures(RectF(s.x - 30, s.y - 30, s.x + 30, s.y + 30), "pins").firstOrNull()
                select(hit?.let { saved.getOrNull(it.getNumberProperty("i").toInt()) })
                true
            }
        }
        if (!online()) toast("İnternet bağlantısı yok.")
        setContent { App(this) }
    }

    fun applyStyle() {
        val url = "https://tiles.openfreemap.org/styles/" + if (dark) "dark" else "liberty"
        map?.setStyle(Style.Builder().fromUri(url)) { style ->
            listOf("pins" to "#3987FF", "sel" to "#FF5A6E").forEach { (id, color) ->
                style.addSource(GeoJsonSource(id))
                style.addLayer(CircleLayer(id, id).withProperties(
                    circleColor(color), circleRadius(9f), circleStrokeColor("#FFFFFF"), circleStrokeWidth(3f)))
            }
            drawPins()
            if (hasLocation()) enableDot()
        }
    }

    private fun feature(p: Place) = Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat))

    private fun drawPins() {
        val style = map?.style ?: return
        style.getSourceAs<GeoJsonSource>("pins")?.setGeoJson(FeatureCollection.fromFeatures(
            saved.mapIndexed { i, p -> feature(p).apply { addNumberProperty("i", i) } }))
        style.getSourceAs<GeoJsonSource>("sel")?.setGeoJson(FeatureCollection.fromFeatures(
            listOfNotNull(selected).map { feature(it) }))
    }

    fun select(p: Place?) { selected = p; drawPins() }

    fun go(p: Place) {
        stopTracking()
        select(p)
        map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(p.lat, p.lon), 15.0), 1200)
    }

    fun turkey() {
        stopTracking()
        map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(39.0, 35.2), 4.8), 1000)
    }

    private fun stopTracking() {
        map?.locationComponent?.let { if (it.isLocationComponentActivated) it.cameraMode = CameraMode.NONE }
    }

    fun remember(p: Place) {
        recent.removeAll { it.coords == p.coords }
        recent.add(0, p)
        while (recent.size > 8) recent.removeAt(recent.lastIndex)
        store.save("recent", recent)
    }

    /** Aynı koordinattaki kaydı günceller, yoksa ekler. */
    fun put(p: Place) {
        val i = saved.indexOfFirst { it.coords == p.coords }
        if (i < 0) saved.add(p) else saved[i] = p
        store.save("saved", saved)
        select(p)
        syncAlarm()
    }

    fun remove(p: Place) {
        saved.removeAll { it.coords == p.coords }
        store.save("saved", saved)
        select(null)
        syncAlarm()
    }

    fun toggleTheme() { dark = !dark; store.dark = dark; applyStyle() }

    fun online(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun hasLocation() = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        .any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun locate() {
        if (!hasLocation()) {
            permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        val lm = getSystemService(LocationManager::class.java)
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER) && !lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
            toast("Konum servisi kapalı. Lütfen açın.")
            return
        }
        enableDot()
        val c = map?.locationComponent ?: return
        if (!c.isLocationComponentActivated) return
        c.cameraMode = CameraMode.TRACKING
        val last = c.lastKnownLocation
        if (last == null) toast("Konum bekleniyor…") else c.zoomWhileTracking(15.0)
    }

    @SuppressLint("MissingPermission")
    private fun enableDot() {
        val m = map ?: return
        val style = m.style ?: return
        runCatching {
            m.locationComponent.activateLocationComponent(
                LocationComponentActivationOptions.builder(this, style).useDefaultLocationEngine(true).build())
            m.locationComponent.isLocationComponentEnabled = true
            m.locationComponent.renderMode = RenderMode.COMPASS
        }.onFailure { toast("Konum alınamadı.") }
    }

    override fun onStart() { super.onStart(); mapView.onStart() }
    override fun onResume() { super.onResume(); mapView.onResume(); syncAlarm() }
    override fun onPause() { mapView.onPause(); super.onPause() }
    override fun onStop() { mapView.onStop(); super.onStop() }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); mapView.onSaveInstanceState(out) }
    override fun onLowMemory() { super.onLowMemory(); mapView.onLowMemory() }
    override fun onDestroy() { mapView.onDestroy(); super.onDestroy() }
}
