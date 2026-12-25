package com.huz.maps

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val Blue = Color(0xFF3987FF)
private val DarkColors = darkColorScheme(primary = Blue, background = Color(0xFF080F1D), surface = Color(0xFF111D30),
    surfaceContainerHigh = Color(0xFF111D30), surfaceContainerHighest = Color(0xFF111D30), onSurface = Color.White, onSurfaceVariant = Color(0xFFAAB7CC))
private val LightColors = lightColorScheme(primary = Blue, surface = Color.White)
private val Round = RoundedCornerShape(20.dp)

@Composable
fun App(a: MainActivity) = MaterialTheme(colorScheme = if (a.dark) DarkColors else LightColors) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>?>(null) }
    var message by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf("") }
    var naming by remember { mutableStateOf<Place?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    fun close() { job?.cancel(); loading = false; results = null; message = ""; panel = "" }
    fun search() {
        val q = query.trim()
        if (q.length < 2) return
        close()
        if (!a.online()) { message = "İnternet bağlantısı yok."; return }
        loading = true
        job = scope.launch {
            try {
                results = Nominatim.search(q)
                if (results!!.isEmpty()) message = "“$q” için sonuç bulunamadı."
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = "Arama başarısız. Lütfen tekrar deneyin." }
            loading = false
        }
    }
    fun pick(p: Place) { close(); a.remember(p); a.go(p) }

    BackHandler(results != null || panel != "" || message != "" || a.selected != null) {
        if (results != null || panel != "" || message != "") close() else a.select(null)
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { a.mapView }, modifier = Modifier.fillMaxSize())
        Column(Modifier.safeDrawingPadding().padding(12.dp)) {
            Surface(shape = Round, shadowElevation = 6.dp) {
                TextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Şehir, sokak veya adres ara") },
                    leadingIcon = { IconButton({ search() }) { Icon(Icons.Default.Search, "Ara") } },
                    trailingIcon = {
                        Row {
                            if (query.isNotEmpty()) IconButton({ query = ""; close() }) { Icon(Icons.Default.Close, "Temizle") }
                            IconButton({ close(); panel = "saved" }) { Icon(Icons.Default.Star, "Kaydedilenler") }
                            IconButton({ close(); panel = "settings" }) { Icon(Icons.Default.Settings, "Ayarlar") }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(8.dp))
            if (message != "" || results?.isNotEmpty() == true || panel != "") {
                Card(Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(max = 420.dp), shape = Round) {
                    LazyColumn(Modifier.padding(8.dp)) {
                        if (message != "") item { Text(message, Modifier.padding(12.dp)) }
                        results?.let { list -> items(list) { p -> PlaceRow(p) { pick(p) } } }
                        if (panel == "saved") {
                            val list = a.saved.sortedByDescending { it.fav }
                            item { Title(if (list.isEmpty()) "Henüz kayıt yok. Haritaya uzun basın." else "Kaydedilenler") }
                            items(list) { p -> PlaceRow(p) { close(); a.go(p) } }
                            if (a.recent.isNotEmpty()) {
                                item { Title("Son aramalar") }
                                items(a.recent) { p -> PlaceRow(p) { pick(p) } }
                                item { TextButton({ a.recent.clear(); a.store.save("recent", a.recent) }) { Text("Geçmişi temizle") } }
                            }
                        }
                        if (panel == "settings") item {
                            Column(Modifier.padding(12.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Karanlık tema", Modifier.weight(1f))
                                    Switch(a.dark, { a.toggleTheme() })
                                }
                                Title("Hakkında")
                                Text("Huzmaps 1.0\nHarita: OpenFreeMap · © OpenMapTiles\nVeri: © OpenStreetMap katkıcıları\nArama: Nominatim · Motor: MapLibre")
                            }
                        }
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.CenterEnd).safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SmallFloatingActionButton({ a.turkey() }) { Text("TR") }
            SmallFloatingActionButton({ a.locate() }) { Icon(Icons.Default.LocationOn, "Konumum") }
        }
        AnimatedVisibility(a.selected != null, Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            a.selected?.let { p ->
                val stored = a.saved.firstOrNull { it.coords == p.coords }
                Card(Modifier.navigationBarsPadding().padding(12.dp).fillMaxWidth(), shape = Round) {
                    Column(Modifier.padding(16.dp)) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text(p.coords, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val cur = stored ?: p
                        TextButton({ a.pickSound(cur) }) { Text(if (cur.sound.isEmpty()) "🔔 Meme sesi seç (MP3)" else "🔔 Sesi değiştir") }
                        if (cur.sound.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(30 to "30 m", 100 to "100 m", 500 to "500 m", 1000 to "1 km", 0 to "Kapalı").forEach { (r, label) ->
                                FilterChip(cur.radius == r, { a.put(cur.copy(radius = r)) }, { Text(label, maxLines = 1) })
                            }
                        }
                        Row {
                            TextButton({ naming = stored ?: p }) { Text(if (stored == null) "Kaydet" else "Adlandır") }
                            TextButton({ a.put((stored ?: p).let { it.copy(fav = !it.fav) }) }) { Text(if (stored?.fav == true) "★ Favori" else "☆ Favori") }
                            TextButton({
                                a.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Koordinat", p.coords))
                                a.toast("Koordinat kopyalandı")
                            }) { Text("Kopyala") }
                            if (stored != null) IconButton({ a.remove(p) }) { Icon(Icons.Default.Delete, "Sil") }
                            else IconButton({ a.select(null) }) { Icon(Icons.Default.Close, "Kapat") }
                        }
                    }
                }
            }
        }
    }
    naming?.let { p ->
        var name by remember(p) { mutableStateOf(p.name) }
        AlertDialog(onDismissRequest = { naming = null },
            title = { Text("İşaretçi adı") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton({ a.put(p.copy(name = name.trim())); naming = null }, enabled = name.isNotBlank()) { Text("Kaydet") } },
            dismissButton = { TextButton({ naming = null }) { Text("Vazgeç") } })
    }
}

@Composable
private fun Title(text: String) = Text(text, Modifier.padding(12.dp), color = Blue, style = MaterialTheme.typography.titleSmall)

@Composable
private fun PlaceRow(p: Place, onClick: () -> Unit) = Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(12.dp)) {
    Text((if (p.fav) "★ " else "") + p.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(p.coords, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}
