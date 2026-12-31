package com.hermes.studio.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.hermes.studio.*
import com.hermes.studio.update.AppUpdateManager
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// ---------- Design system (dai mockup approvati) ----------
val Bg = Color(0xFF0B0B12)
val Card = Color(0xFF171726)
val CardBorder = Color.White.copy(alpha = 0.08f)
val AccentV = Color(0xFF9B5CFF)
val AccentB = Color(0xFF4AA8FF)
val Good = Color(0xFF3DFF88)
val Warn = Color(0xFFFFC9D1)
val Muted = Color(0xFF9AA0B4)

val CardShape = RoundedCornerShape(18.dp)
val HeroGradient = Brush.linearGradient(listOf(Color(0xFF4C1D95), Color(0xFF1B1740)))
val CtaGradient = Brush.horizontalGradient(listOf(AccentV, AccentB))
val BlueGradient = Brush.horizontalGradient(listOf(Color(0xFF3B82F6), Color(0xFF1D4ED8)))
val Scrim = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)))

/** ImageRequest stabile fra recompose: evita reload/flicker di Coil (perf). */
@Composable
fun rememberImgReq(url: String?, loader: coil.ImageLoader?): coil.request.ImageRequest? {
    val ctx = LocalContext.current
    return remember(url, loader) {
        if (url == null || loader == null) null
        else coil.request.ImageRequest.Builder(ctx).data(url).crossfade(true).build()
    }
}

@Composable
fun HermesTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Bg, surface = Card, surfaceVariant = Card,
            primary = AccentV, secondary = AccentB, tertiary = AccentV,
            onBackground = Color.White, onSurface = Color.White
        ),
        content = content
    )
}

// ---------- Condivisi ----------

@Composable
fun HermesTopBar(online: Boolean, label: String, onClick: () -> Unit) {
    Surface(color = Bg, modifier = Modifier.statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(CtaGradient),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.width(1.dp).height(30.dp).background(Muted.copy(alpha = 0.4f)))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Hermes Studio", fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("AI CREATIVE SERVER", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp, maxLines = 1)
            }
            Surface(
                shape = RoundedCornerShape(16.dp), color = Card,
                border = BorderStroke(1.dp, CardBorder), onClick = onClick
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(if (online) Good else Color.Red))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.widthIn(max = 130.dp)) {
                        Text(if (online) "Server connesso" else "Server offline", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(label.ifBlank { "—" }, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = Muted, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
fun SectionHeader(icon: ImageVector, title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = AccentV, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null && onAction != null) {
            TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(action, color = AccentV, fontSize = 14.sp, maxLines = 1)
                Icon(Icons.Filled.ChevronRight, null, tint = AccentV, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
fun GradientButton(text: String, icon: ImageVector, onClick: () -> Unit, enabled: Boolean = true, blue: Boolean = false) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier.fillMaxWidth().height(60.dp).clip(shape)
            .background(if (enabled) (if (blue) BlueGradient else CtaGradient) else Brush.linearGradient(listOf(Card, Card)))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Color.White.copy(alpha = if (enabled) 1f else 0.4f))
            Spacer(Modifier.width(10.dp))
            Text(text, color = Color.White.copy(alpha = if (enabled) 1f else 0.4f), fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun StatusPill(text: String, good: Boolean) {
    val c = if (good) Good else AccentV
    Surface(shape = CircleShape, color = Color.Transparent, border = BorderStroke(1.dp, c.copy(alpha = 0.7f))) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (good) { Icon(Icons.Filled.Check, null, tint = c, modifier = Modifier.size(13.dp)); Spacer(Modifier.width(4.dp)) }
            Text(text, color = c, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

fun jobLabel(s: String): String = when (s) {
    "queued" -> "In coda"
    "preparing" -> "Preparazione"
    "running" -> "Rendering"
    "completed" -> "Completato"
    "failed" -> "Fallito"
    "cancelling" -> "Annullamento"
    "cancelled" -> "Annullato"
    else -> s
}

fun jobGood(s: String): Boolean = s == "completed"

fun formatDuration(s: Double?): String? {
    if (s == null || s <= 0) return null
    val total = s.toInt()
    return "%d:%02d".format(total / 60, total % 60)
}

/** Titolo leggibile per card e ricerca; il prompt arriva dal backend. */
fun assetTitle(a: Asset): String {
    val source = a.prompt.ifBlank { a.job_id ?: a.id }
    val firstLine = source.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    return firstLine.take(42).ifBlank { a.id.take(14) }
}

/** Effetto che gira solo con app in primo piano (niente poll in background). */
@Composable
fun LaunchedEffectResumed(key: Any?, block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) {
    val lc = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(key, lc) {
        lc.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { block() }
    }
}

// ---------- Job live: segui la generazione senza uscire da Crea ----------

fun phaseLabel(j: Job): String = when {
    j.status == "queued" -> "In coda"
    j.status == "preparing" -> "Preparazione file"
    j.status == "cancelling" -> "Annullamento"
    j.status == "cancelled" -> "Annullato"
    j.status == "failed" -> "Fallito"
    j.status == "completed" -> "Completato"
    j.phase == "submitted" -> "Accodato al manager"
    j.phase == "executing" -> "Rendering in corso"
    j.phase == "saving" -> "Salvataggio"
    j.phase == "loading" || j.phase == "vram" -> "Carico modello"
    else -> "Rendering"
}

private fun elapsedLabel(createdIso: String, nowMs: Long): String? {
    val start = runCatching { java.time.OffsetDateTime.parse(createdIso).toInstant().toEpochMilli() }.getOrNull() ?: return null
    val s = ((nowMs - start) / 1000).coerceAtLeast(0)
    return if (s < 60) "${s}s" else "${s / 60}m ${s % 60}s"
}

/**
 * Card che segue i job nati da questa schermata: fase reale dal manager,
 * barra indeterminata quando il manager non riporta i passi (niente 50% finto),
 * risultati cliccabili appena pronti.
 */
@Composable
fun LiveJobsCard(
    jobs: List<Job>,
    assets: Map<String, Asset>,
    urlFor: (String) -> String?,
    loader: coil.ImageLoader?,
    onOpenAsset: (String) -> Unit,
    onCancel: (String) -> Unit,
) {
    if (jobs.isEmpty()) return
    val activeStates = setOf("queued", "preparing", "running", "cancelling")
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(jobs) {
        while (jobs.any { it.status in activeStates }) {
            kotlinx.coroutines.delay(1000)
            nowMs = System.currentTimeMillis()
        }
    }
    Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, AccentV.copy(alpha = 0.4f))) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AutoAwesome, null, tint = AccentV, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("La tua generazione", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (jobs.any { it.status in activeStates }) Text("· Live", color = Good, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            jobs.forEach { j ->
                val active = j.status in activeStates
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(phaseLabel(j), j.status == "completed")
                        Spacer(Modifier.width(8.dp))
                        elapsedLabel(j.created_at, nowMs)?.let { Text(it, color = Muted, fontSize = 12.sp) }
                        Spacer(Modifier.weight(1f))
                        if (active) {
                            TextButton(onClick = { onCancel(j.id) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                Text("Annulla", color = Warn, fontSize = 13.sp)
                            }
                        }
                    }
                    Text(j.prompt.take(90), color = Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (active) {
                        // executing/saving: il manager non riporta i passi → barra indeterminata onesta.
                        if (j.phase == "executing" || j.phase == "saving" || j.progress == null) {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                color = AccentV, trackColor = Color.White.copy(alpha = 0.12f)
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { ((j.progress ?: 0.02).toFloat()).coerceIn(0.01f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                color = AccentV, trackColor = Color.White.copy(alpha = 0.12f)
                            )
                        }
                    }
                    if (!j.error.isNullOrBlank()) {
                        Text(j.error!!.take(180), color = Warn, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    if (j.status == "completed" && j.outputs.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(j.outputs, key = { it }) { aid ->
                                val a = assets[aid]
                                val url = urlFor(aid)
                                Box(
                                    Modifier.size(120.dp, 120.dp).clip(RoundedCornerShape(12.dp))
                                        .background(Bg)
                                        .clickable { onOpenAsset("asset/$aid") }
                                ) {
                                    if (url != null && loader != null) {
                                        AsyncImage(
                                            model = rememberImgReq(url, loader), imageLoader = loader,
                                            contentDescription = aid, modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                    if (a?.kind == "video") {
                                        Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.55f), modifier = Modifier.align(Alignment.Center)) {
                                            Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.padding(6.dp).size(22.dp))
                                        }
                                    } else {
                                        Icon(Icons.Filled.OpenInFull, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------- Card globale per i job attivi ----------

@Composable
fun ActiveJobsBanner(jobs: List<Job>, onOpenJob: (String) -> Unit) {
    if (jobs.isEmpty()) return
    Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, AccentV.copy(alpha = 0.4f))) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AutoAwesome, null, tint = AccentV, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Generazioni in corso (${jobs.size})", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            jobs.take(3).forEach { j ->
                Surface(shape = RoundedCornerShape(12.dp), color = Bg, onClick = { onOpenJob(j.id) }) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(j.prompt.take(60), color = Color.White, fontSize = 13.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(phaseLabel(j), color = Muted, fontSize = 12.sp)
                        }
                        StatusPill(jobLabel(j.status), false)
                    }
                }
            }
        }
    }
}

// ---------- Home (mockup 01) ----------

@Composable
fun HomeScreen(repo: StudioRepo, onNav: (String) -> Unit) {
    var caps by remember { mutableStateOf<Capabilities?>(repo.memCaps) }
    var jobs by remember { mutableStateOf<List<Job>>(repo.memJobs ?: emptyList()) }
    var assets by remember { mutableStateOf<List<Asset>>(repo.memAssets ?: emptyList()) }
    var urls by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var err by remember { mutableStateOf<String?>(null) }
    var managerState by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var loader by remember { mutableStateOf<coil.ImageLoader?>(null) }
    // URL derivate appena ci sono assets+loader (anche da cache di sessione:
    // assetUrl legge solo DataStore, niente rete — la griglia si riempie subito).
    LaunchedEffect(assets, loader) {
        val l = loader ?: return@LaunchedEffect
        val ids = assets.map { it.id }.toSet()
        if (ids.isEmpty()) { if (urls.isNotEmpty()) urls = emptyMap(); return@LaunchedEffect }
        if (urls.keys != ids) {
            urls = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                assets.associate { a -> a.id to (repo.assetUrl(a, true) ?: repo.assetUrl(a, false)) }
            }
        }
    }

    suspend fun refreshLight() {
        // Poll leggero: jobs+assets in parallelo, assegna solo se cambiato.
        try {
            val api = repo.api()
            val jobsD = scope.async(kotlinx.coroutines.Dispatchers.IO) { api.jobs(10) }
            val assetsD = scope.async(kotlinx.coroutines.Dispatchers.IO) { api.assets() }
            val freshJobs = jobsD.await()
            if (freshJobs != jobs) { jobs = freshJobs; repo.memJobs = freshJobs }
            val al = assetsD.await()
            if (al != assets) { assets = al; repo.memAssets = al }
            err = null
        } catch (e: Exception) {
            err = e.message
        }
    }
    suspend fun refresh() {
        try {
            // Loader subito: con la cache di sessione la griglia si riempie prima della rete.
            loader = repo.imageLoader()
            // Parallelo: capabilities + status + jobs/assets in un solo giro.
            val api = repo.api()
            val capsD = scope.async(kotlinx.coroutines.Dispatchers.IO) { api.capabilities() }
            val stD = scope.async(kotlinx.coroutines.Dispatchers.IO) {
                try { api.status() } catch (_: Exception) { null }
            }
            val lightD = scope.async(kotlinx.coroutines.Dispatchers.IO) { refreshLight() }
            val c = capsD.await()
            caps = c; repo.memCaps = c
            stD.await()?.let { st ->
                val ms = st.manager_state.orEmpty()
                managerState = if (ms.isNotBlank()) {
                    "Manager ${st.manager_desired.orEmpty()} · $ms"
                } else ""
            }
            lightD.await()
            err = null
        } catch (e: Exception) { err = e.message }
    }
    suspend fun reuse(a: Asset, go: (String) -> Unit) {
        val p = try { a.job_id?.let { repo.api().job(it).prompt } } catch (_: Exception) { null }
        val tab = if (a.kind == "video") "video" else "image"
        go(if (p.isNullOrBlank()) "create?tab=$tab" else "create?tab=$tab&prompt=" + Uri.encode(p))
    }
    var live by remember { mutableStateOf(false) }
    var lastRefreshAt by remember { mutableStateOf(0L) }
    var esRef by remember { mutableStateOf<okhttp3.sse.EventSource?>(null) }
    LaunchedEffect(Unit) { refresh() }
    // SSE live con riconnessione: i commenti ": ping" del server non arrivano
    // a onEvent, quindi un watchdog sul silenzio ucciderebbe una connessione sana.
    DisposableEffect(Unit) {
        var cancelled = false
        val task = scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            while (!cancelled) {
                val closed = kotlinx.coroutines.CompletableDeferred<Unit>()
                var source: okhttp3.sse.EventSource? = null
                try {
                    source = repo.watchEvents(object : okhttp3.sse.EventSourceListener() {
                        override fun onOpen(e: okhttp3.sse.EventSource, response: okhttp3.Response) {
                            scope.launch { live = true }
                        }
                        override fun onEvent(e: okhttp3.sse.EventSource, id: String?, type: String?, data: String) {
                            val now = System.currentTimeMillis()
                            if (now - lastRefreshAt < 2500) return
                            lastRefreshAt = now
                            scope.launch {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { refreshLight() }
                            }
                        }
                        override fun onFailure(e: okhttp3.sse.EventSource, t: Throwable?, r: okhttp3.Response?) {
                            scope.launch { live = false }
                            if (!closed.isCompleted) closed.complete(Unit)
                        }
                        override fun onClosed(e: okhttp3.sse.EventSource) {
                            if (!closed.isCompleted) closed.complete(Unit)
                        }
                    })
                    esRef = source
                    closed.await()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    scope.launch { live = false }
                } finally {
                    try { source?.cancel() } catch (_: Exception) {}
                    if (esRef === source) esRef = null
                }
                if (!cancelled) kotlinx.coroutines.delay(5000)
            }
        }
        onDispose {
            cancelled = true
            task.cancel()
            try { esRef?.cancel() } catch (_: Exception) {}
            esRef = null
        }
    }
    // Rete di sicurezza: poll leggero ogni 30s (SSE assente o in pausa).
    LaunchedEffectResumed(Unit) {
        while (true) {
            ensureActive()
            kotlinx.coroutines.delay(30000)
            refreshLight()
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp).imePadding(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)
    ) {
        item {
            // Hero compatto (niente decorazione a tutto schermo): gradiente + glow.
            Box(
                Modifier.fillMaxWidth().clip(CardShape).background(HeroGradient)
                    .background(Brush.radialGradient(listOf(AccentV.copy(alpha = 0.35f), Color.Transparent), radius = 600f))
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Bentornato\nin Hermes Studio", fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 30.sp)
                    Text("Crea immagini e video con l'AI del tuo server, in modo semplice e veloce.", color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) {
                            GradientButton("Genera immagine", Icons.Filled.Image, onClick = { onNav("create") })
                        }
                        Box(Modifier.weight(1f)) {
                            GradientButton("Crea video", Icons.Filled.Videocam, onClick = { onNav("create?tab=video") }, blue = true)
                        }
                    }
                }
            }
        }
        if (err != null) item {
            Text("Offline: $err — i job restano sul server e si recuperano al ritorno.", color = Warn, fontSize = 13.sp)
            TextButton(onClick = { onNav("settings") }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text("Apri Impostazioni (raggiungibili anche offline)", color = AccentV, fontSize = 13.sp)
            }
            TextButton(onClick = { scope.launch { refresh() } }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text("Riprova connessione", color = AccentV, fontSize = 13.sp)
            }
        }
        item {
            SectionHeader(Icons.Filled.History, "Progetti recenti", "Vedi tutto", onAction = { onNav("library") })
            Spacer(Modifier.height(10.dp))
            if (assets.isEmpty()) {
                Text("Nessuna generazione ancora. Crea la prima immagine.", color = Muted, fontSize = 13.sp)
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(assets.take(6), key = { it.id }) { a ->
                        val req = rememberImgReq(urls[a.id], loader)
                        Box(
                            Modifier.size(150.dp, 190.dp).clip(RoundedCornerShape(16.dp)).background(Card)
                                .clickable { onNav("asset/${a.id}") }
                        ) {
                            if (req != null && loader != null) {
                                AsyncImage(
                                    model = req, imageLoader = loader!!,
                                    contentDescription = a.id,
                                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                                )
                            }
                            Box(Modifier.fillMaxSize().background(Scrim))
                            Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(if (a.kind == "video") Icons.Filled.Videocam else Icons.Filled.Image, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        assetTitle(a),
                                        color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    if (a.width != null && a.height != null) "${a.width} × ${a.height}" else a.kind,
                                    color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp, maxLines = 1
                                )
                            }
                            if (a.job_id != null) {
                                Surface(
                                    shape = CircleShape, color = Color.Black.copy(alpha = 0.55f),
                                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                                ) {
                                    IconButton(onClick = { scope.launch { reuse(a, onNav) } }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Filled.ContentCopy, "Riusa prompt", tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            val active = jobs.filter { it.status in listOf("queued", "preparing", "running", "cancelling") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Layers, null, tint = AccentV, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text("Coda di rendering (Server)", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (live) Text("· Live", color = Good, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (active.isEmpty()) "Nessuna attività in corso" else "${active.size} attività in corso" +
                    (if (managerState.isNotBlank()) " · $managerState" else ""),
                color = Muted, fontSize = 13.sp
            )
            Spacer(Modifier.height(10.dp))
            Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, CardBorder)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (active.isEmpty()) {
                        Text("La coda è vuota. I nuovi job appariranno qui in tempo reale.", color = Muted, fontSize = 13.sp)
                    }
                    active.take(4).forEach { j ->
                        Surface(shape = RoundedCornerShape(14.dp), color = Bg, border = BorderStroke(1.dp, CardBorder), onClick = { onNav("job/${j.id}") }) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(j.prompt.take(48), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.width(8.dp))
                                    StatusPill(jobLabel(j.status), jobGood(j.status))
                                }
                                Text("${j.engine} · ${j.model}", color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val busyNoSteps = j.phase == "executing" || j.phase == "saving" || j.progress == null
                                    if (busyNoSteps) {
                                        LinearProgressIndicator(
                                            modifier = Modifier.weight(1f).height(6.dp).clip(CircleShape),
                                            color = AccentV, trackColor = Color.White.copy(alpha = 0.12f)
                                        )
                                    } else {
                                        LinearProgressIndicator(
                                            progress = { ((j.progress ?: 0.0).toFloat()).coerceIn(0f, 1f) },
                                            modifier = Modifier.weight(1f).height(6.dp).clip(CircleShape),
                                            color = AccentV, trackColor = Color.White.copy(alpha = 0.12f)
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(phaseLabel(j), color = AccentV, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                                if (j.status in listOf("queued", "running", "preparing")) {
                                    TextButton(onClick = { scope.launch { try { repo.api().cancel(j.id); refresh() } catch (_: Exception) {} } }, contentPadding = PaddingValues(0.dp)) {
                                        Text("Annulla job", color = Warn, fontSize = 13.sp)
                                    }
                                }
                                if (!j.error.isNullOrBlank()) {
                                    Text(j.error!!.take(160), color = Warn, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            SectionHeader(Icons.Filled.AutoAwesome, "Modelli disponibili")
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val img = caps?.image?.firstOrNull { it.enabled } ?: caps?.image?.firstOrNull()
                // H3: preferisci image-to-video; fallback al primo task video abilitato.
                val vid = caps?.video?.firstOrNull { it.task == "image-to-video" && it.enabled }
                    ?: caps?.video?.firstOrNull { it.enabled }
                Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, AccentV.copy(alpha = 0.35f)), modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(CtaGradient), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        Text("Qwen Image", fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Generazione immagini di alta qualità", color = Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, minLines = 2)
                        StatusPill(if (img?.enabled == true) "Pronto" else "Non pronto", img?.enabled == true)
                    }
                }
                Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, AccentB.copy(alpha = 0.35f)), modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(BlueGradient), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Movie, null, tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        Text("MiniMax H3", fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (vid?.enabled == true) "5 modalità H3: i2v, first/last, ref, t2v, v2v" else "Video non pronto",
                            color = Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, minLines = 2
                        )
                        StatusPill(if (vid?.enabled == true) "Pronto" else "Disabilitato", vid?.enabled == true)
                    }
                }
            }
        }
    }
}

// ---------- Crea unificata (selettore Immagine/Video in top) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateScreen(
    repo: StudioRepo,
    initialTab: String? = null,
    initialPrompt: String? = null,
    onOpenAsset: (String) -> Unit
) {
    var tab by rememberSaveable(initialTab) { mutableStateOf(if (initialTab == "video") 1 else 0) }
    var activeJobs by remember { mutableStateOf<List<Job>>(emptyList()) }
    LaunchedEffectResumed(Unit) {
        while (true) {
            val fresh = runCatching { repo.api().jobs(50) }.getOrNull().orEmpty()
            val next = fresh.filter { it.status in setOf("queued", "preparing", "running", "cancelling") }
            if (next != activeJobs) activeJobs = next
            kotlinx.coroutines.delay(5000)
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (activeJobs.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                ActiveJobsBanner(activeJobs, onOpenAsset)
            }
        }
        SingleChoiceSegmentedButtonRow(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            SegmentedButton(
                selected = tab == 0, onClick = { tab = 0 },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
                icon = { Icon(Icons.Filled.Image, null, modifier = Modifier.size(18.dp)) },
                label = { Text("Immagine") }
            )
            SegmentedButton(
                selected = tab == 1, onClick = { tab = 1 },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
                icon = { Icon(Icons.Filled.Videocam, null, modifier = Modifier.size(18.dp)) },
                label = { Text("Video") }
            )
        }
        if (tab == 0) {
            CreateImageScreen(repo, initialPrompt = initialPrompt, showHeader = false, onOpenAsset = onOpenAsset)
        } else {
            CreateVideoScreen(repo, onOpenAsset = onOpenAsset, initialPrompt = initialPrompt, showHeader = false)
        }
    }
}

// ---------- Genera immagine (mockup 02) ----------

data class StylePreset(val key: String, val label: String, val icon: ImageVector)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateImageScreen(
    repo: StudioRepo,
    initialPrompt: String? = null,
    onDone: (() -> Unit)? = null,
    showHeader: Boolean = true,
    onOpenAsset: (String) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var prompt by rememberSaveable(initialPrompt) { mutableStateOf(initialPrompt ?: "") }
    // Stile facoltativo: null = nessuno (prompt puro). Tocca per attivare, ritocca per togliere.
    var preset by rememberSaveable { mutableStateOf("") }
    var modelChoice by rememberSaveable { mutableStateOf("Qwen Image") }
    var format by rememberSaveable { mutableStateOf("1:1") }
    var resolution by rememberSaveable { mutableStateOf("") }
    var count by rememberSaveable { mutableStateOf(1) }
    var state by remember { mutableStateOf("Pronto") }
    var submitting by remember { mutableStateOf(false) }
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    // Chiave stabile per batch: un retry dopo rotazione non duplica i job.
    var batchId by rememberSaveable { mutableStateOf(java.util.UUID.randomUUID().toString()) }
    // Fino a 10 riferimenti: il nodo Qwen 2.1 accetta image_1..image_16,
    // template e manager ora ne collegano 10 (oltre: serve più VRAM).
    val maxRefs = 10
    var refIds by remember { mutableStateOf(setOf<String>()) }
    var recent by remember { mutableStateOf(repo.memAssets?.filter { it.kind != "video" }?.take(6) ?: emptyList()) }
    var recentUrls by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var loader by remember { mutableStateOf<coil.ImageLoader?>(null) }
    // Sorgenti riferimenti: telefono (upload) o libreria del server (Hub).
    var pickerOpen by remember { mutableStateOf(false) }
    var refUrls by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var imageCapabilities by remember { mutableStateOf<List<com.hermes.studio.CapTask>>(emptyList()) }
    // Job lanciati da qui: seguiti in schermata, senza passare dalla Home.
    var tracked by rememberSaveable { mutableStateOf<ArrayList<String>>(arrayListOf()) }
    var liveJobs by remember { mutableStateOf<List<Job>>(emptyList()) }
    var resultAssets by remember { mutableStateOf<Map<String, Asset>>(emptyMap()) }
    var resultUrls by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    // URL derivate (anche da cache): i riferimenti si vedono subito.
    LaunchedEffect(recent, loader) {
        loader ?: return@LaunchedEffect
        val ids = recent.map { it.id }.toSet()
        if (ids.isEmpty()) { if (recentUrls.isNotEmpty()) recentUrls = emptyMap(); return@LaunchedEffect }
        if (recentUrls.keys != ids) {
            recentUrls = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                recent.associate { a -> a.id to (repo.assetUrl(a, true) ?: repo.assetUrl(a, false)) }
            }
        }
    }
    LaunchedEffect(pickerOpen) {
        if (!pickerOpen) return@LaunchedEffect
        loader = repo.imageLoader()
    }
    // Poll leggero dei job di questa schermata: 2s finché qualcuno è attivo.
    LaunchedEffectResumed(tracked) {
        if (tracked.isEmpty()) return@LaunchedEffectResumed
        var misses = 0
        while (true) {
            val js = tracked.mapNotNull { id ->
                runCatching { repo.api().job(id) }.getOrNull()
            }
            if (js.isNotEmpty()) liveJobs = js
            misses = if (js.size < tracked.size) misses + 1 else 0
            val terminal = js.all { it.status in setOf("completed", "failed", "cancelled") }
            if (js.size == tracked.size && terminal) break
            if (js.isNotEmpty() && terminal && misses >= 6) break
            if (js.isEmpty() && misses >= 6) break
            kotlinx.coroutines.delay(2000)
        }
    }
    // Asset dei risultati: dettagli + URL per le miniature in schermata.
    LaunchedEffect(liveJobs) {
        val outIds = liveJobs.filter { it.status == "completed" }.flatMap { it.outputs }.distinct()
        val missing = outIds.filter { !resultAssets.containsKey(it) }
        if (missing.isEmpty()) return@LaunchedEffect
        try {
            val fetched = missing.mapNotNull { id -> runCatching { repo.api().asset(id) }.getOrNull() }
            resultAssets = resultAssets + fetched.associateBy { it.id }
            resultUrls = resultUrls + kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                fetched.associate { a -> a.id to (repo.assetUrl(a, true) ?: repo.assetUrl(a, false)) }
            }
        } catch (_: Exception) {}
    }

    val styles = listOf(
        StylePreset("cinematico", "Cinematico", Icons.Filled.Movie),
        StylePreset("fotografico", "Fotografico", Icons.Filled.PhotoCamera),
        StylePreset("ritratto", "Ritratto", Icons.Filled.Face),
        StylePreset("realistico", "Realistico", Icons.Filled.CameraAlt),
        StylePreset("anime", "Anime", Icons.Filled.AutoAwesome),
        StylePreset("illustrazione", "Illustrazione", Icons.Filled.Brush),
        StylePreset("acquerello", "Acquerello", Icons.Filled.Palette),
        StylePreset("fumetto", "Fumetto", Icons.Filled.AutoStories),
        StylePreset("fantasy", "Fantasy", Icons.Filled.Star),
        StylePreset("cyberpunk", "Cyberpunk", Icons.Filled.Bolt),
        StylePreset("3d", "3D Render", Icons.Filled.ViewInAr),
        StylePreset("noir", "Noir", Icons.Filled.Nightlight),
        StylePreset("minimale", "Minimale", Icons.Filled.CropSquare),
        StylePreset("vintage", "Vintage", Icons.Filled.FilterVintage)
    )
    // Dimensioni già normalizzate dal backend (multipli di 32): niente sorprese sul render.
    fun resOptions(f: String): List<Triple<String, Int, Int>> = when (f) {
        "16:9" -> listOf(
            Triple("2K · 2560 × 1440", 2560, 1440),
            Triple("Alta · 1920 × 1056", 1920, 1056),
            Triple("Media · 1280 × 704", 1280, 704),
            Triple("Bassa · 832 × 480", 832, 480)
        )
        "9:16" -> listOf(
            Triple("2K · 1440 × 2560", 1440, 2560),
            Triple("Alta · 1056 × 1920", 1056, 1920),
            Triple("Media · 704 × 1280", 704, 1280),
            Triple("Bassa · 480 × 832", 480, 832)
        )
        else -> listOf(
            Triple("2K · 1920 × 1920", 1920, 1920),
            Triple("Alta · 1056 × 1056", 1056, 1056),
            Triple("Media · 704 × 704", 704, 704),
            Triple("Bassa · 480 × 480", 480, 480)
        )
    }
    // Passi fissi: la qualità si sceglie con la risoluzione, non con un flag separato.
    val fixedSteps = 20

    suspend fun refreshRecent() {
        try {
            val al = repo.api().assets("image").take(6)
            recent = al
            loader = repo.imageLoader()
        } catch (_: Exception) {}
    }
    LaunchedEffect(Unit) {
        refreshRecent()
        try {
            imageCapabilities = repo.api().capabilities().image
        } catch (_: Exception) {}
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        state = "Caricamento foto…"
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val up = repo.uploadImage(uri)
                val id = up.asset_id.ifBlank { null } ?: up.asset_upload_id
                if (refIds.size >= maxRefs && !refIds.contains(id)) {
                    state = "Max $maxRefs riferimenti: deselezionane uno prima."
                } else {
                    refIds = refIds + id
                    runCatching { repo.api().asset(id) }.getOrNull()?.let { a ->
                        refUrls = refUrls + (id to (repo.assetUrl(a, true) ?: repo.assetUrl(a, false)))
                    }
                    state = "Foto caricata: verrà usata come riferimento."
                }
                refreshRecent()
            } catch (e: Exception) { state = "Upload fallito: ${e.message}" }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp).imePadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)
    ) {
        if (showHeader) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Genera immagine", fontWeight = FontWeight.Bold, fontSize = 28.sp)
                    Text("Crea immagini con l'AI a partire da una descrizione.", color = Muted, fontSize = 14.sp)
                }
            }
        }
        item {
            Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, AccentV.copy(alpha = 0.35f))) {
                Column(Modifier.padding(6.dp)) {
                    OutlinedTextField(
                        value = prompt, onValueChange = { if (it.length <= 4000) prompt = it }, minLines = 3,
                        placeholder = { Text("Descrivi l'immagine che vuoi creare…") },
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            if (prompt.isNotEmpty()) {
                                IconButton(onClick = { prompt = "" }) { Icon(Icons.Filled.Close, "Pulisci", tint = Muted) }
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent)
                    )
                }
            }
        }
        item {
            TextButton(onClick = { advancedOpen = !advancedOpen }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text(if (advancedOpen) "Nascondi avanzate" else "Avanzate", color = AccentV, fontSize = 14.sp)
                Icon(
                    if (advancedOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    null, tint = AccentV, modifier = Modifier.size(18.dp)
                )
            }
        }
        if (advancedOpen) {
        item {
            Text("Stile (opzionale)", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(
                "Nessuno selezionato = prompt puro. Tocca per attivare, ritocca per togliere.",
                color = Muted, fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(styles, key = { it.key }) { s ->
                    val sel = preset == s.key
                    Surface(
                        shape = RoundedCornerShape(16.dp), color = Card,
                        border = BorderStroke(if (sel) 2.dp else 1.dp, if (sel) AccentV else CardBorder),
                        onClick = { preset = if (sel) "" else s.key }
                    ) {
                        Box(Modifier.size(104.dp, 118.dp)) {
                            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2A1B4E), Color(0xFF141428)))))
                            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(s.icon, null, tint = if (sel) AccentV else Muted, modifier = Modifier.size(30.dp))
                                Spacer(Modifier.height(6.dp))
                                Text(s.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                            if (sel) {
                                Surface(shape = CircleShape, color = AccentV, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                                    Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            DropDownField("Modello", modelChoice, listOf("Qwen Image", "DreamLite2"), { modelChoice = it }, Icons.Filled.AutoAwesome)
        }
        item {
            val resOpts = resOptions(format)
            // Default prudente: Full HD (indice 1), non il massimo. Scelta esplicita rispettata.
            val resSel = resOpts.firstOrNull { it.first == resolution } ?: resOpts.getOrNull(1) ?: resOpts.first()
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) { DropDownField("Formato", format, listOf("1:1", "16:9", "9:16"), { format = it }, Icons.Filled.Crop) }
                    Box(Modifier.weight(1f)) {
                        DropDownField(
                            "Risoluzione", resSel.first,
                            resOpts.map { it.first },
                            { resolution = it }, Icons.Filled.AspectRatio
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) { DropDownField("Numero", "$count", listOf("1", "2", "4"), { count = it.toInt() }, Icons.Filled.Layers) }
                }
            }
        }
        }
        item {
            Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, CardBorder)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Immagini di riferimento", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${refIds.size}/$maxRefs", color = if (refIds.isEmpty()) Muted else AccentV, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        if (refIds.isNotEmpty()) {
                            TextButton(onClick = { refIds = emptySet() }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                                Text("Svuota", color = Warn, fontSize = 13.sp)
                            }
                        }
                    }
                    Text(
                        if (refIds.isEmpty()) "Scegli da telefono o dalla libreria del server. Fino a 10: il risultato segue tutti i riferimenti."
                        else "Ritocco con ${refIds.size} riferimenti: descrivi nel prompt cosa cambiare.",
                        color = Muted, fontSize = 13.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        RefSourceButton("Da telefono", Icons.Filled.AddPhotoAlternate, Modifier.weight(1f)) {
                            picker.launch("image/*")
                        }
                        RefSourceButton("Dal server", Icons.Filled.PhotoLibrary, Modifier.weight(1f)) {
                            pickerOpen = true
                        }
                    }
                    if (refIds.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(refIds.toList(), key = { it }) { id ->
                                val url = refUrls[id] ?: recentUrls[id]
                                Box(Modifier.size(84.dp, 96.dp).clip(RoundedCornerShape(12.dp)).background(Bg)) {
                                    val req = rememberImgReq(url, loader)
                                    if (req != null && loader != null) {
                                        AsyncImage(
                                            model = req, imageLoader = loader!!, contentDescription = id,
                                            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                                        )
                                    }
                                    Surface(
                                        shape = CircleShape, color = Color.Black.copy(alpha = 0.6f),
                                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                                        onClick = { refIds = refIds - id }
                                    ) {
                                        Icon(Icons.Filled.Close, null, tint = Color.White, modifier = Modifier.padding(3.dp).size(13.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val isEdit = refIds.isNotEmpty()
        val requiredImageTask = if (isEdit) "image-to-image" else "text-to-image"
        val imageCap = imageCapabilities.firstOrNull { it.task == requiredImageTask }
        val imageEnabled = imageCap?.enabled != false
        item {
            Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, AccentV.copy(alpha = 0.25f))) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(CtaGradient), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(modelChoice, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Generazione immagini di alta qualità", color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        StatusPill(if (imageEnabled) "Pronto" else "Non pronto", imageEnabled)
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = Muted)
                }
            }
        }
        item {
            GradientButton(if (isEdit) "Ritocca immagine" else "Genera immagine", Icons.Filled.AutoAwesome, enabled = prompt.isNotBlank() && !submitting && imageEnabled, onClick = {
                if (submitting) return@GradientButton
                val opts = resOptions(format)
                val sel = opts.firstOrNull { it.first == resolution } ?: opts.getOrNull(1) ?: opts.first()
                val steps = fixedSteps
                val refs = refIds.toList()
                state = "Accodamento…"
                submitting = true
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    try {
                        val api = repo.api()
                        tracked = arrayListOf(); liveJobs = emptyList()
                        repeat(count) {
                            val j = api.createJob(JobCreate("image", prompt, null, if (modelChoice == "DreamLite2") "dreamlite2" else null, null, sel.second, sel.third, steps, null, null, preset.takeIf { it.isNotBlank() }, refs, "app-$batchId-$it-${prompt.hashCode()}"))
                            // Aggiorna subito: se il batch si interrompe, i job
                            // già accettati restano visibili e tracciati.
                            tracked = ArrayList(tracked + j.id)
                            liveJobs = liveJobs + j
                        }
                        state = (if (isEdit) "Ritocco" else "Generazione") + " avviata (${sel.second}×${sel.third}, $steps passi): segui qui sotto."
                        batchId = java.util.UUID.randomUUID().toString()
                        refreshRecent()
                        onDone?.invoke()
                    } catch (e: Exception) { state = "Errore: ${e.message}" }
                    finally { submitting = false }
                }
            })
            Spacer(Modifier.height(4.dp))
            Text(state, color = Muted, fontSize = 13.sp)
            Text("La generazione continua sul server anche ad app chiusa.", color = Muted, fontSize = 12.sp)
        }
        item {
            LiveJobsCard(
                jobs = liveJobs,
                assets = resultAssets,
                urlFor = { id -> resultUrls[id] },
                loader = loader,
                onOpenAsset = onOpenAsset,
                onCancel = { id ->
                    scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { repo.api().cancel(id) } }
                }
            )
        }
        val doneOutputs = liveJobs.filter { it.status == "completed" }.flatMap { it.outputs }
        if (doneOutputs.isNotEmpty()) item {
            SectionHeader(Icons.Filled.CheckCircle, "Risultato pronto")
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(doneOutputs, key = { it }) { aid ->
                    val url = resultUrls[aid]
                    val req = rememberImgReq(url, loader)
                    Box(
                        Modifier.size(190.dp, 190.dp).clip(RoundedCornerShape(16.dp)).background(Bg)
                            .clickable { onOpenAsset("asset/$aid") }
                    ) {
                        if (req != null && loader != null) {
                            AsyncImage(
                                model = req, imageLoader = loader!!, contentDescription = aid,
                                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                            )
                        }
                        Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.55f), modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                            Icon(Icons.Filled.OpenInFull, null, tint = Color.White, modifier = Modifier.padding(7.dp).size(18.dp))
                        }
                    }
                }
            }
        }
        item {
            SectionHeader(Icons.Filled.History, "Generazioni recenti")
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(recent, key = { it.id }) { a ->
                    val req = rememberImgReq(recentUrls[a.id], loader)
                    Box(Modifier.size(150.dp, 170.dp).clip(RoundedCornerShape(14.dp)).background(Card)) {
                        if (req != null && loader != null) {
                            AsyncImage(
                                model = req, imageLoader = loader!!, contentDescription = a.id,
                                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                            )
                        }
                    }
                }
            }
        }
    }

    // Sorgenti riferimenti: Studio (asset) o Server (stessa libreria di Hub,
    // con navigazione cartelle). Un solo picker condiviso con Crea video.
    if (pickerOpen) {
        ReferencePickerSheet(
            repo = repo,
            loader = loader,
            selectedIds = refIds,
            maxRefs = maxRefs,
            onToggle = { asset, url ->
                refIds = if (refIds.contains(asset.id)) {
                    refIds - asset.id
                } else if (refIds.size >= maxRefs) {
                    refIds
                } else {
                    if (url != null) refUrls = refUrls + (asset.id to url)
                    refIds + asset.id
                }
            },
            onDismiss = { pickerOpen = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefSourceButton(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp), color = Color.Transparent,
        border = BorderStroke(1.dp, AccentV.copy(alpha = 0.55f)),
        modifier = modifier, onClick = onClick
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, null, tint = AccentV, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(7.dp))
            Text(label, color = AccentV, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/**
 * Picker condiviso (Crea immagine e Crea video).
 * - "Studio": gli asset già in libreria.
 * - "Server": la stessa cartella di Hermes Hub (~/.hermes/hub_uploads) con
 *   navigazione a cartelle; l'immagine scelta viene importata come asset
 *   (dedupe per contenuto), così i job la trovano staged.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReferencePickerSheet(
    repo: StudioRepo,
    loader: coil.ImageLoader?,
    selectedIds: Set<String>,
    maxRefs: Int,
    mediaMode: String = "image", // image | video | all
    onToggle: (Asset, String?) -> Unit,
    onPickVideo: ((Asset, String?) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    var studio by remember { mutableStateOf<List<Asset>>(emptyList()) }
    var studioUrls by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var base by remember { mutableStateOf("") }
    var path by remember { mutableStateOf("") }
    var homePath by remember { mutableStateOf("denudate") }
    var browse by remember { mutableStateOf<LibraryOut?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var imported by remember { mutableStateOf<Map<String, Asset>>(emptyMap()) }

    fun pickAsset(a: Asset, url: String?) {
        if (a.kind == "video") onPickVideo?.invoke(a, url) else onToggle(a, url)
    }

    LaunchedEffect(Unit) {
        base = repo.baseUrl()
        try {
            val kind = when (mediaMode) {
                "video" -> "video"
                "all" -> null
                else -> "image"
            }
            val all = repo.api().assets(kind)
            studio = all
            studioUrls = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                all.associate { a -> a.id to (repo.assetUrl(a, true) ?: repo.assetUrl(a, false)) }
            }
        } catch (_: Exception) {}
    }
    suspend fun load(p: String) {
        try {
            browse = repo.api().library(p)
            path = p
            err = null
        } catch (e: Exception) {
            err = "Server: ${e.message}"
        }
    }
    LaunchedEffect(tab) {
        if (tab == 1 && browse == null) {
            // Stessa radice iniziale di Hub: denudate; se assente, root.
            load(homePath)
            if (browse == null) {
                homePath = ""
                load("")
            }
        }
    }
    val crumbs = remember(path) {
        val segs = path.split("/").filter { it.isNotBlank() }
        segs.mapIndexed { i, s -> s to segs.take(i + 1).joinToString("/") }
    }
    val title = when (mediaMode) {
        "video" -> "Video di riferimento"
        "all" -> "Media di riferimento"
        else -> "Immagini di riferimento"
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Bg) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.PhotoLibrary, null, tint = AccentV, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                if (tab == 1) {
                    IconButton(onClick = { scope.launch { load(path) } }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Refresh, "Aggiorna", tint = AccentV, modifier = Modifier.size(18.dp))
                    }
                }
                Text(
                    "${selectedIds.size}/$maxRefs",
                    color = if (selectedIds.isEmpty()) Muted else AccentV,
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(10.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = tab == 0, onClick = { tab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) { Text("Studio") }
                SegmentedButton(
                    selected = tab == 1, onClick = { tab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) { Text("Server") }
            }
            Spacer(Modifier.height(10.dp))

            if (tab == 0) {
                if (studio.isEmpty()) {
                    Text("Nessun ${if (mediaMode == "video") "video" else "media"} nello Studio.", color = Muted, fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().height(380.dp)
                    ) {
                        items(studio, key = { it.id }) { a ->
                            val sel = selectedIds.contains(a.id)
                            val isVideo = a.kind == "video"
                            val req = rememberImgReq(studioUrls[a.id], loader)
                            Surface(
                                shape = RoundedCornerShape(12.dp), color = Card,
                                border = BorderStroke(if (sel) 2.dp else 1.dp, if (sel) AccentV else CardBorder),
                                onClick = { pickAsset(a, studioUrls[a.id]) }
                            ) {
                                Box(Modifier.height(112.dp)) {
                                    if (req != null && loader != null) {
                                        AsyncImage(
                                            model = req, imageLoader = loader, contentDescription = a.id,
                                            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                                        )
                                    }
                                    if (isVideo) {
                                        Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.55f), modifier = Modifier.align(Alignment.Center)) {
                                            Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.padding(6.dp).size(22.dp))
                                        }
                                    }
                                    if (sel) {
                                        Surface(shape = CircleShape, color = AccentV, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                                            Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Navigazione come Hub: breadcrumb + cartelle + immagini.
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (path.isNotEmpty()) {
                        IconButton(
                            onClick = { val p = browse?.parent ?: ""; scope.launch { load(p) } },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(Icons.Filled.ArrowBack, "Cartella superiore", tint = Muted, modifier = Modifier.size(18.dp))
                        }
                    }
                    TextButton(
                        onClick = { scope.launch { load(homePath) } },
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Text(
                            "Home", color = if (path == homePath) Color.White else AccentV,
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                        )
                    }
                    crumbs.forEach { (name, target) ->
                        Text("/", color = Muted, fontSize = 13.sp)
                        TextButton(
                            onClick = { scope.launch { load(target) } },
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            Text(
                                name, color = if (target == path) Color.White else AccentV,
                                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                val dirs = browse?.dirs ?: emptyList()
                if (dirs.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(dirs, key = { it.path }) { d ->
                            Surface(
                                shape = RoundedCornerShape(12.dp), color = Card,
                                border = BorderStroke(1.dp, CardBorder),
                                onClick = { scope.launch { load(d.path) } }
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.Folder, null, tint = AccentB, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(d.name, fontSize = 13.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                val files = (browse?.files ?: emptyList()).filter { f ->
                    when (mediaMode) {
                        "video" -> f.kind == "video"
                        "image" -> f.kind == "image"
                        else -> true
                    }
                }
                when {
                    err != null -> Text(err!!, color = Warn, fontSize = 12.sp)
                    files.isEmpty() -> Text(
                        when (mediaMode) {
                            "video" -> "Nessun video in questa cartella."
                            "all" -> "Nessun media in questa cartella."
                            else -> "Nessuna immagine in questa cartella."
                        },
                        color = Muted, fontSize = 13.sp
                    )
                    else -> LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().height(360.dp)
                    ) {
                        items(files, key = { it.path }) { f ->
                            val known = imported[f.path]
                            val sel = known != null && selectedIds.contains(known.id)
                            val isVideo = f.kind == "video"
                            val url = if (base.isBlank() || isVideo) null
                            else base.trimEnd('/') + "/api/v1/library/file?path=" + Uri.encode(f.path)
                            val req = rememberImgReq(url, loader)
                            Surface(
                                shape = RoundedCornerShape(12.dp), color = Card,
                                border = BorderStroke(if (sel) 2.dp else 1.dp, if (sel) AccentV else CardBorder),
                                onClick = {
                                    if (busy == null) scope.launch {
                                        busy = f.path
                                        try {
                                            val a = imported[f.path] ?: repo.api()
                                                .importLibrary(LibraryImport(f.path))
                                                .also { imported = imported + (f.path to it) }
                                            val thumb = repo.assetUrl(a, true) ?: repo.assetUrl(a, false)
                                            pickAsset(a, thumb)
                                        } catch (e: Exception) {
                                            err = "Import fallito: ${e.message}"
                                        } finally {
                                            busy = null
                                        }
                                    }
                                }
                            ) {
                                Box(Modifier.height(112.dp)) {
                                    if (!isVideo && req != null && loader != null) {
                                        AsyncImage(
                                            model = req, imageLoader = loader, contentDescription = f.name,
                                            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                                        )
                                    }
                                    if (isVideo) {
                                        Column(
                                            Modifier.fillMaxSize().padding(8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Icon(Icons.Filled.PlayCircle, null, tint = AccentB, modifier = Modifier.size(34.dp))
                                            Spacer(Modifier.height(4.dp))
                                            Text(f.name, color = Muted, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    if (sel) {
                                        Surface(shape = CircleShape, color = AccentV, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                                            Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
                                        }
                                    }
                                    if (busy == f.path) {
                                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            GradientButton("Fatto (${selectedIds.size})", Icons.Filled.Check, onClick = onDismiss)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DropDownField(label: String, value: String, options: List<String>, onSelect: (String) -> Unit, icon: ImageVector) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = !open }) {
        Surface(shape = RoundedCornerShape(14.dp), color = Card, border = BorderStroke(1.dp, CardBorder)) {
            Row(
                Modifier.menuAnchor().fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, null, tint = AccentV, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f)) {
                    Text(label, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(value, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Filled.ExpandMore, null, tint = Muted, modifier = Modifier.size(18.dp))
            }
        }
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(o) }, onClick = { onSelect(o); open = false })
            }
        }
    }
}

// ---------- Crea video (mockup 03, image-to-video H3 turbo) ----------

@Composable
fun CreateVideoScreen(
    repo: StudioRepo,
    onOpenAsset: (String) -> Unit,
    initialPrompt: String? = null,
    onDone: (() -> Unit)? = null,
    showHeader: Boolean = true
) {
    val scope = rememberCoroutineScope()
    var recentVideos by remember { mutableStateOf(repo.memAssets?.filter { it.kind == "video" }?.take(6) ?: emptyList()) }
    var videoUrls by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var selectedIds by remember { mutableStateOf(listOf<String>()) }
    // Sorgenti start frame: telefono o libreria Hub (stesso picker delle immagini).
    var pickerOpen by remember { mutableStateOf(false) }
    var videoPickerOpen by remember { mutableStateOf(false) }
    var refUrls by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var prompt by rememberSaveable(initialPrompt) { mutableStateOf(initialPrompt ?: "") }
    // Dimensioni già normalizzate dal backend: il render non cambia più i valori scelti.
    val videoFormats = mapOf(
        "16:9 · 1280 × 704" to (1280 to 704),
        "16:9 · 832 × 480" to (832 to 480),
        "9:16 · 704 × 1280" to (704 to 1280),
        "9:16 · 480 × 832" to (480 to 832)
    )
    var format by rememberSaveable { mutableStateOf("16:9 · 1280 × 704") }
    // Modalità workflow H3 (verificate con render reali): ognuna ha preset e
    // requisiti propri. Default i2v, il caso più comune.
    var mode by rememberSaveable { mutableStateOf("i2v") }
    var inputVideoId by remember { mutableStateOf<String?>(null) }
    fun limitRefs(): Int = when (mode) {
        "i2v" -> 1
        "first_last" -> 2
        "ref2va" -> 4
        else -> 0  // t2v, v2v: nessuna immagine
    }
    // Al cambio modalità pota le selezioni in eccesso e libera il video.
    LaunchedEffect(mode) {
        selectedIds = selectedIds.take(limitRefs()).toList()
        if (mode != "v2v") inputVideoId = null
    }
    var duration by rememberSaveable { mutableStateOf("5 s") }
    var state by remember { mutableStateOf("Pronto") }
    var submitting by remember { mutableStateOf(false) }
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    var useCustomNegative by rememberSaveable { mutableStateOf(false) }
    var customNegativeText by rememberSaveable { mutableStateOf("") }
    var batchId by rememberSaveable { mutableStateOf(java.util.UUID.randomUUID().toString()) }
    var capsVideo by remember { mutableStateOf<com.hermes.studio.CapTask?>(null) }
    var capsTextVideo by remember { mutableStateOf<com.hermes.studio.CapTask?>(null) }
    var loader by remember { mutableStateOf<coil.ImageLoader?>(null) }
    // Job lanciato da qui: seguito in schermata, risultato visibile subito.
    var tracked by rememberSaveable { mutableStateOf<ArrayList<String>>(arrayListOf()) }
    var liveJobs by remember { mutableStateOf<List<Job>>(emptyList()) }
    var resultAssets by remember { mutableStateOf<Map<String, Asset>>(emptyMap()) }
    var resultUrls by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    LaunchedEffectResumed(tracked) {
        if (tracked.isEmpty()) return@LaunchedEffectResumed
        var misses = 0
        while (true) {
            val js = tracked.mapNotNull { id -> runCatching { repo.api().job(id) }.getOrNull() }
            if (js.isNotEmpty()) liveJobs = js
            misses = if (js.size < tracked.size) misses + 1 else 0
            val terminal = js.all { it.status in setOf("completed", "failed", "cancelled") }
            if (js.size == tracked.size && terminal) break
            // Un id sparito dal server (prune) non deve bloccare gli altri:
            // dopo ~12s mostra i risultati dei job ancora presenti.
            if (js.isNotEmpty() && terminal && misses >= 6) break
            if (js.isEmpty() && misses >= 6) break
            kotlinx.coroutines.delay(2000)
        }
    }
    LaunchedEffect(liveJobs) {
        val outIds = liveJobs.filter { it.status == "completed" }.flatMap { it.outputs }.distinct()
        val missing = outIds.filter { !resultAssets.containsKey(it) }
        if (missing.isEmpty()) return@LaunchedEffect
        try {
            val fetched = missing.mapNotNull { id -> runCatching { repo.api().asset(id) }.getOrNull() }
            resultAssets = resultAssets + fetched.associateBy { it.id }
            resultUrls = resultUrls + kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                fetched.associate { a -> a.id to (repo.assetUrl(a, true) ?: repo.assetUrl(a, false)) }
            }
        } catch (_: Exception) {}
    }
    val maxPrompt = 1000

    val camHints = listOf(
        "Dolly in" to "dolly in",
        "Pan" to "panoramica laterale",
        "Loop" to "loop continuo",
        "Cinematico" to "stile cinematografico"
    )
    val videoModes = listOf(
        Triple("i2v", "Immagine → video", Icons.Filled.Image),
        Triple("first_last", "Primo/ultimo", Icons.Filled.SwapHoriz),
        Triple("ref2va", "Reference", Icons.Filled.Collections),
        Triple("t2v", "Solo testo", Icons.Filled.TextFields),
        Triple("v2v", "Video → video", Icons.Filled.Movie)
    )
    fun modeDesc(m: String): String = when (m) {
        "first_last" -> "Due frame: primo e ultimo. H3 riempie il movimento in mezzo."
        "ref2va" -> "1-4 immagini di riferimento: personaggi o oggetti ricorrenti."
        "t2v" -> "Solo testo, nessuna immagine: il video nasce dal prompt."
        "v2v" -> "Un video della libreria viene riframato in verticale 9:16, con audio."
        else -> "Un frame iniziale: il video prende vita da lì."
    }

    // URL derivate (anche da cache): video recenti subito visibili.
    LaunchedEffect(recentVideos, loader) {
        loader ?: return@LaunchedEffect
        val vi = recentVideos.map { it.id }.toSet()
        if (vi.isEmpty()) { if (videoUrls.isNotEmpty()) videoUrls = emptyMap() }
        else if (videoUrls.keys != vi) {
            videoUrls = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                recentVideos.associate { a -> a.id to (repo.assetUrl(a, true) ?: repo.assetUrl(a, false)) }
            }
        }
    }

    suspend fun refresh() {
        try {
            // Caps + video recenti in parallelo.
            val api = repo.api()
            val capsD = scope.async(kotlinx.coroutines.Dispatchers.IO) { api.capabilities() }
            val vidsD = scope.async(kotlinx.coroutines.Dispatchers.IO) { api.assets("video").take(24) }
            val videoCaps = capsD.await().video
            capsVideo = videoCaps.firstOrNull { it.task == "image-to-video" }
            capsTextVideo = videoCaps.firstOrNull { it.task == "text-to-video" }
            loader = repo.imageLoader()
            recentVideos = vidsD.await()
        } catch (_: Exception) {}
    }
    LaunchedEffect(Unit) {
        if (format !in videoFormats) format = videoFormats.keys.first()
        refresh()
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (limitRefs() == 0) {
            state = "Questa modalità non usa immagini."
            return@rememberLauncherForActivityResult
        }
        if (selectedIds.size >= limitRefs()) {
            state = "Max ${limitRefs()} start frame: deselezionane uno prima."
            return@rememberLauncherForActivityResult
        }
        state = "Caricamento foto…"
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val up = repo.uploadImage(uri)
                val id = up.asset_id.ifBlank { null } ?: up.asset_upload_id
                selectedIds = selectedIds + id
                runCatching { repo.api().asset(id) }.getOrNull()?.let { a ->
                    refUrls = refUrls + (id to (repo.assetUrl(a, true) ?: repo.assetUrl(a, false)))
                }
                state = "Foto caricata e selezionata."
            } catch (e: Exception) { state = "Upload fallito: ${e.message}" }
        }
    }

    LazyColumn(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).imePadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)
    ) {
        if (showHeader) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Videocam, null, tint = AccentV, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Crea video", fontWeight = FontWeight.Bold, fontSize = 28.sp)
                }
                Text("Anima un'immagine con l'AI, in modo semplice e veloce.", color = Muted, fontSize = 14.sp)
            }
        }
        item {
            SectionHeader(Icons.Filled.Tune, "Modalità video")
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(videoModes, key = { it.first }) { (key, label, icon) ->
                    val sel = mode == key
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (sel) AccentV.copy(alpha = 0.22f) else Card,
                        border = BorderStroke(if (sel) 2.dp else 1.dp, if (sel) AccentV else CardBorder),
                        onClick = { mode = key }
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(icon, null, tint = if (sel) AccentV else Muted, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(label, fontSize = 13.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(modeDesc(mode), color = Muted, fontSize = 13.sp)
        }
        item {
            when (mode) {
                "t2v" -> {
                    SectionHeader(Icons.Filled.TextFields, "Nessuna immagine")
                    Spacer(Modifier.height(6.dp))
                    Text("Questa modalità genera il video dal solo prompt.", color = Muted, fontSize = 13.sp)
                }
                "v2v" -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SectionHeader(Icons.Filled.Movie, "Video di partenza") }
                        Text("1", color = if (inputVideoId == null) Muted else AccentV, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Scegli un video dalla libreria Studio o dal server: verrà riframato in 9:16.", color = Muted, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    RefSourceButton("Dal server", Icons.Filled.PhotoLibrary, Modifier.fillMaxWidth()) {
                        videoPickerOpen = true
                    }
                    Spacer(Modifier.height(8.dp))
                    if (inputVideoId != null && recentVideos.none { it.id == inputVideoId }) {
                        val req = rememberImgReq(refUrls[inputVideoId], loader)
                        Box(Modifier.size(160.dp, 120.dp).clip(RoundedCornerShape(14.dp)).background(Bg)) {
                            if (req != null && loader != null) {
                                AsyncImage(
                                    model = req, imageLoader = loader!!, contentDescription = inputVideoId,
                                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                                )
                            }
                            Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.55f), modifier = Modifier.align(Alignment.Center)) {
                                Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.padding(7.dp).size(20.dp))
                            }
                            Surface(
                                shape = CircleShape, color = Color.Black.copy(alpha = 0.6f),
                                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                                onClick = { inputVideoId = null }
                            ) {
                                Icon(Icons.Filled.Close, null, tint = Color.White, modifier = Modifier.padding(3.dp).size(13.dp))
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (recentVideos.isEmpty()) {
                        Text("Nessun video in libreria. Generane uno prima.", color = Muted, fontSize = 13.sp)
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(recentVideos, key = { it.id }) { a ->
                                val sel = inputVideoId == a.id
                                val req = rememberImgReq(videoUrls[a.id], loader)
                                Surface(
                                    shape = RoundedCornerShape(14.dp), color = Card,
                                    border = BorderStroke(if (sel) 2.dp else 1.dp, if (sel) AccentV else CardBorder),
                                    onClick = { inputVideoId = if (sel) null else a.id }
                                ) {
                                    Box(Modifier.size(160.dp, 120.dp)) {
                                        if (req != null && loader != null) {
                                            AsyncImage(
                                                model = req, imageLoader = loader!!, contentDescription = a.id,
                                                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                                            )
                                        }
                                        Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.55f), modifier = Modifier.align(Alignment.Center)) {
                                            Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.padding(7.dp).size(20.dp))
                                        }
                                        if (sel) {
                                            Surface(shape = CircleShape, color = AccentV, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                                                Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            SectionHeader(
                                if (mode == "first_last") Icons.Filled.SwapHoriz else Icons.Filled.Image,
                                when (mode) {
                                    "first_last" -> "Primo e ultimo frame"
                                    "ref2va" -> "Immagini di riferimento"
                                    else -> "Immagine di partenza"
                                }
                            )
                        }
                        Text("${selectedIds.size}/${limitRefs()}", color = if (selectedIds.isEmpty()) Muted else AccentV, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when {
                            selectedIds.isEmpty() && mode == "first_last" -> "Servono 2 immagini: il primo e l'ultimo frame."
                            selectedIds.isEmpty() && mode == "ref2va" -> "1-4 immagini di riferimento da telefono o libreria Hub."
                            selectedIds.isEmpty() -> "Scegli dal telefono o dalla libreria Hub."
                            else -> "Selezionate: ${selectedIds.size}."
                        },
                        color = Muted, fontSize = 13.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        RefSourceButton("Da telefono", Icons.Filled.AddPhotoAlternate, Modifier.weight(1f)) {
                            videoPicker.launch("image/*")
                        }
                        RefSourceButton("Dal server", Icons.Filled.PhotoLibrary, Modifier.weight(1f)) {
                            pickerOpen = true
                        }
                    }
                    if (selectedIds.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        val refList = selectedIds
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(refList.size, key = { refList[it] }) { i ->
                                val id = refList[i]
                                val req = rememberImgReq(refUrls[id], loader)
                                Box(Modifier.size(104.dp, 118.dp).clip(RoundedCornerShape(12.dp)).background(Bg)) {
                                    if (req != null && loader != null) {
                                        AsyncImage(
                                            model = req, imageLoader = loader!!, contentDescription = id,
                                            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                                        )
                                    }
                                    if (mode == "first_last") {
                                        Surface(shape = RoundedCornerShape(8.dp), color = Color.Black.copy(alpha = 0.65f), modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)) {
                                            Text(
                                                if (i == 0) "Primo" else "Ultimo",
                                                color = Color.White, fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = CircleShape, color = Color.Black.copy(alpha = 0.6f),
                                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                                        onClick = { selectedIds = selectedIds - id }
                                    ) {
                                        Icon(Icons.Filled.Close, null, tint = Color.White, modifier = Modifier.padding(3.dp).size(13.dp))
                                    }
                                }
                            }
                        }
                        if (mode == "first_last" && selectedIds.size == 2) {
                            TextButton(onClick = { selectedIds = selectedIds.reversed() }, contentPadding = PaddingValues(0.dp)) {
                                Text("Inverti primo/ultimo", color = AccentV, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AutoAwesome, null, tint = AccentV, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Prompt di movimento", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${prompt.length} / $maxPrompt", color = Muted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(8.dp))
            Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, AccentV.copy(alpha = 0.35f))) {
                OutlinedTextField(
                    value = prompt, onValueChange = { if (it.length <= maxPrompt) prompt = it },
                    minLines = 3, placeholder = { Text("Descrivi il movimento: che cosa si anima e come…") },
                    modifier = Modifier.fillMaxWidth().padding(6.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent)
                )
            }
        }
        item {
            TextButton(onClick = { advancedOpen = !advancedOpen }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text(if (advancedOpen) "Nascondi avanzate" else "Avanzate", color = AccentV, fontSize = 14.sp)
                Icon(
                    if (advancedOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    null, tint = AccentV, modifier = Modifier.size(18.dp)
                )
            }
        }
        if (advancedOpen) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Negative prompt personalizzato", modifier = Modifier.weight(1f), fontSize = 14.sp)
                Switch(checked = useCustomNegative, onCheckedChange = { useCustomNegative = it })
            }
            if (useCustomNegative) {
                OutlinedTextField(
                    value = customNegativeText,
                    onValueChange = { customNegativeText = it.take(2000) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    placeholder = { Text("Vuoto = negative prompt del workflow") }
                )
                Text("Il flag è disattivo di default: il backend usa il negative prompt specifico del preset.", color = Muted, fontSize = 12.sp)
            }
        }
        item {
            Text("Stile di movimento", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text("I suggerimenti vengono aggiunti al prompt come testo.", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(camHints, key = { it.first }) { (label, phrase) ->
                    val active = prompt.contains(phrase, true)
                    Surface(
                        shape = RoundedCornerShape(24.dp), color = if (active) AccentV.copy(alpha = 0.28f) else Card,
                        border = BorderStroke(1.dp, if (active) AccentV else CardBorder),
                        onClick = {
                            prompt = if (active) {
                                prompt.replace(phrase, "", true).replace(Regex("\\s{2,}"), " ").trim(' ', ',', '.', ';')
                            } else {
                                (if (prompt.isBlank()) "" else prompt.trimEnd() + ", ") + phrase
                            }.take(maxPrompt)
                        }
                    ) {
                        Text(label, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp), fontSize = 13.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (mode != "v2v") {
                    Box(Modifier.weight(1f)) { DropDownField("Formato", format, videoFormats.keys.toList(), { format = it }, Icons.Filled.Crop) }
                }
                Box(Modifier.weight(1f)) { DropDownField("Durata", duration, listOf("3 s", "5 s", "8 s"), { duration = it }, Icons.Filled.Schedule) }
            }
            if (mode == "v2v") {
                Spacer(Modifier.height(6.dp))
                Text("Output verticale 9:16 · il video di partenza viene riframato.", color = Muted, fontSize = 12.sp)
            }
        }
        }
        val activeVideoCap = if (mode == "t2v") capsTextVideo else capsVideo
        val videoEnabled = activeVideoCap?.enabled != false
        item {
            Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, AccentB.copy(alpha = 0.25f))) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(BlueGradient), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Movie, null, tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("MiniMax H3 turbo", fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("5 modalità · preset manager verificati", color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        StatusPill(if (videoEnabled) "Pronto" else "Non pronto", videoEnabled)
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = Muted)
                }
            }
        }
        item {
            val dims = if (mode == "v2v") (768 to 1344) else (videoFormats[format] ?: (1280 to 704))
            val durSecs = duration.substringBefore(" ").toDoubleOrNull() ?: 5.0
            val sids = selectedIds.toList()
            val ready = prompt.isNotBlank() && when (mode) {
                "i2v" -> sids.size >= 1
                "first_last" -> sids.size == 2
                "ref2va" -> sids.isNotEmpty()
                "v2v" -> inputVideoId != null
                else -> true
            }
            GradientButton("Avvia rendering", Icons.Filled.PlayArrow, enabled = ready && !submitting && videoEnabled, onClick = {
                if (submitting) return@GradientButton
                state = "Accodamento…"
                submitting = true
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    try {
                        val created = repo.api().createJob(
                            JobCreate(
                                taskType = "video",
                                prompt = prompt,
                                model = "minimax-h3-turbo-4step",
                                negative_prompt = if (useCustomNegative) customNegativeText else null,
                                width = dims.first,
                                height = dims.second,
                                steps = 4,
                                duration = durSecs,
                                asset_ids = sids,
                                idempotency_key = "app-v-$batchId-${prompt.hashCode()}",
                                video_mode = mode,
                                input_video_asset_id = if (mode == "v2v") inputVideoId else null,
                                use_custom_negative_prompt = useCustomNegative
                            )
                        )
                        tracked = arrayListOf(created.id)
                        liveJobs = listOf(created)
                        state = "Rendering avviato (${durSecs.toInt()} s): segui qui sotto."
                        batchId = java.util.UUID.randomUUID().toString()
                        onDone?.invoke()
                    } catch (e: Exception) { state = "Errore: ${e.message}" }
                    finally { submitting = false }
                }
            })
            Spacer(Modifier.height(4.dp))
            Text(state, color = Muted, fontSize = 13.sp)
            Text("Il rendering gira sul server anche ad app chiusa.", color = Muted, fontSize = 12.sp)
        }
        item {
            LiveJobsCard(
                jobs = liveJobs,
                assets = resultAssets,
                urlFor = { id -> resultUrls[id] },
                loader = loader,
                onOpenAsset = onOpenAsset,
                onCancel = { id ->
                    scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { repo.api().cancel(id) } }
                }
            )
        }
        item {
            SectionHeader(Icons.Filled.History, "Video recenti", "Vedi tutto", onAction = { onOpenAsset("library") })
            Spacer(Modifier.height(10.dp))
            if (recentVideos.isEmpty()) {
                Text("Nessun video ancora. Il primo rendering apparirà qui.", color = Muted, fontSize = 13.sp)
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(recentVideos.take(6), key = { it.id }) { a ->
                        val req = rememberImgReq(videoUrls[a.id], loader)
                        Surface(shape = RoundedCornerShape(14.dp), color = Card, border = BorderStroke(1.dp, CardBorder), onClick = { onOpenAsset("asset/${a.id}") }) {
                            Box(Modifier.size(170.dp, 130.dp)) {
                                if (req != null && loader != null) {
                                    AsyncImage(
                                        model = req, imageLoader = loader!!, contentDescription = a.id,
                                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                                    )
                                }
                                Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.55f), modifier = Modifier.align(Alignment.Center)) {
                                    Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.padding(10.dp).size(26.dp))
                                }
                                formatDuration(a.duration)?.let { d ->
                                    Surface(shape = RoundedCornerShape(8.dp), color = Color.Black.copy(alpha = 0.6f), modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)) {
                                        Text(d, color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (pickerOpen) {
        ReferencePickerSheet(
            repo = repo,
            loader = loader,
            selectedIds = selectedIds.toSet(),
            maxRefs = limitRefs(),
            onToggle = { asset, url ->
                selectedIds = if (selectedIds.contains(asset.id)) {
                    selectedIds - asset.id
                } else if (selectedIds.size >= limitRefs()) {
                    selectedIds
                } else {
                    if (url != null) refUrls = refUrls + (asset.id to url)
                    selectedIds + asset.id
                }
            },
            onDismiss = { pickerOpen = false }
        )
    }
    if (videoPickerOpen) {
        ReferencePickerSheet(
            repo = repo,
            loader = loader,
            selectedIds = inputVideoId?.let { setOf(it) } ?: emptySet(),
            maxRefs = 1,
            mediaMode = "video",
            onToggle = { _, _ -> },
            onPickVideo = { asset, url ->
                inputVideoId = if (inputVideoId == asset.id) null else asset.id
                if (url != null) refUrls = refUrls + (asset.id to url)
                videoPickerOpen = false
            },
            onDismiss = { videoPickerOpen = false }
        )
    }
}

// ---------- Libreria (mockup 04) ----------

@Composable
fun LibraryScreen(repo: StudioRepo, onAsset: (String) -> Unit, onReuse: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("Tutto") }
    var sortNewest by remember { mutableStateOf(true) }
    var assets by remember { mutableStateOf<List<Asset>>(repo.memAssets ?: emptyList()) }
    var favIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var projects by remember { mutableStateOf<List<Project>>(emptyList()) }
    var urls by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var err by remember { mutableStateOf<String?>(null) }
    var showNewProject by remember { mutableStateOf(false) }
    var newProjectName by remember { mutableStateOf("") }
    var loader by remember { mutableStateOf<coil.ImageLoader?>(null) }
    // URL derivate (anche da cache): la griglia si riempie prima della rete.
    LaunchedEffect(assets, loader) {
        loader ?: return@LaunchedEffect
        val ids = assets.map { it.id }.toSet()
        if (ids.isEmpty()) { if (urls.isNotEmpty()) urls = emptyMap(); return@LaunchedEffect }
        if (urls.keys != ids) {
            urls = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                assets.associate { a -> a.id to (repo.assetUrl(a, true) ?: repo.assetUrl(a, false)) }
            }
        }
    }
    // Serializza i toggle: tap rapidi non devono perdersi/ribaltarsi.
    val favMutex = remember { Mutex() }
    // Richieste concorrenti: vince solo l'ultima partita (niente griglia stantia).
    val reloadSeq = remember { java.util.concurrent.atomic.AtomicInteger(0) }

    suspend fun reload() {
        val my = reloadSeq.incrementAndGet()
        try {
            // Un solo giro di rete: lista intera + preferiti + progetti in parallelo.
            val api = repo.api()
            val kind = when (filter) {
                "Immagini" -> "image"
                "Video" -> "video"
                else -> null
            }
            val allD = scope.async(kotlinx.coroutines.Dispatchers.IO) { api.assets(kind = kind) }
            val favD = scope.async(kotlinx.coroutines.Dispatchers.IO) {
                try { api.assets(favorite = true).map { it.id }.toSet() } catch (_: Exception) { favIds }
            }
            val prjD = scope.async(kotlinx.coroutines.Dispatchers.IO) {
                try { api.projects() } catch (_: Exception) { emptyList() }
            }
            val all = allD.await()
            if (my != reloadSeq.get()) return
            if (all != assets) { assets = all; repo.memAssets = all }
            val favs = favD.await()
            if (my != reloadSeq.get()) return
            favIds = favs
            val prjs = prjD.await()
            if (my != reloadSeq.get()) return
            projects = prjs
            loader = repo.imageLoader()
            err = null
        } catch (e: Exception) { err = e.message }
    }
    // Filtro/sort/ricerca TUTTI client-side: zero rete mentre digiti (perf).
    val visible by remember(q, assets, filter, sortNewest, favIds) {
        mutableStateOf(
            assets.filter { a ->
                (filter != "Preferiti" || favIds.contains(a.id)) &&
                    (q.isBlank() || a.id.contains(q, true) || a.prompt.contains(q, true) ||
                        (a.job_id ?: "").contains(q, true))
            }.let { if (sortNewest) it.sortedByDescending { a -> a.created_at } else it.sortedBy { a -> a.created_at } }
        )
    }
    fun toggleFav(a: Asset) {
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            favMutex.withLock {
                val on = !favIds.contains(a.id)
                favIds = if (on) favIds + a.id else favIds - a.id // ottimistico: UI immediata
                try {
                    repo.api().favorite(a.id, on)
                } catch (_: Exception) {
                    favIds = if (on) favIds - a.id else favIds + a.id // rollback
                }
            }
        }
    }
    fun reuse(a: Asset) {
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val p = try { a.job_id?.let { repo.api().job(it).prompt } } catch (_: Exception) { null }
            // NavController vive sul Main: il salto di thread è obbligatorio.
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                val tab = if (a.kind == "video") "video" else "image"
                onReuse(if (p.isNullOrBlank()) "create?tab=$tab" else "create?tab=$tab&prompt=" + Uri.encode(p))
            }
        }
    }
    LaunchedEffectResumed(filter) {
        scope.launch(kotlinx.coroutines.Dispatchers.IO) { reload() }
    }
    val filters = listOf("Tutto" to Icons.Filled.Apps, "Immagini" to Icons.Filled.Image, "Video" to Icons.Filled.Videocam, "Preferiti" to Icons.Filled.Favorite)
    // Un'unica griglia scrollabile: header compatto che scorre via, chips sticky,
    // contenuto al centro. Niente più colonna fissa che ruba metà schermo.
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Libreria", fontWeight = FontWeight.Bold, fontSize = 26.sp, modifier = Modifier.weight(1f), maxLines = 1)
                    Text("${visible.size}", color = Muted, fontSize = 14.sp)
                }
                Text("Tutte le tue generazioni, sul server.", color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = q, onValueChange = { q = it },
                        modifier = Modifier.weight(1f), placeholder = { Text("Cerca nelle tue generazioni…") },
                        leadingIcon = { Icon(Icons.Filled.Search, null, tint = Muted) },
                        shape = RoundedCornerShape(24.dp), singleLine = true
                    )
                    Surface(shape = RoundedCornerShape(24.dp), color = Card, border = BorderStroke(1.dp, AccentV.copy(alpha = 0.5f))) {
                        TextButton(onClick = { sortNewest = !sortNewest }) {
                            Icon(Icons.Filled.Tune, null, tint = AccentV, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (sortNewest) "Recenti" else "Vecchi", color = AccentV, fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
                if (err != null) {
                    Spacer(Modifier.height(6.dp))
                    Text("Offline: $err", color = Warn, fontSize = 13.sp)
                    TextButton(onClick = { scope.launch(kotlinx.coroutines.Dispatchers.IO) { reload() } }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                        Text("Riprova", color = AccentV, fontSize = 13.sp)
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filters, key = { it.first }) { (f, ic) ->
                    val sel = filter == f
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = if (sel) AccentV.copy(alpha = 0.28f) else Card,
                        border = BorderStroke(1.dp, if (sel) AccentV else CardBorder),
                        onClick = { filter = f }
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(ic, null, tint = if (sel) Color.White else Muted, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(f, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                SectionHeader(Icons.Filled.Layers, "I tuoi progetti")
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(projects, key = { it.id }) { p ->
                val req = rememberImgReq(p.asset_ids.firstNotNullOfOrNull { urls[it] }, loader)
                        Surface(
                            shape = RoundedCornerShape(16.dp), color = Card, border = BorderStroke(1.dp, CardBorder),
                            onClick = { onAsset("project/${p.id}") }
                        ) {
                            Box(Modifier.size(140.dp, 112.dp)) {
                                if (req != null && loader != null) {
                                    AsyncImage(
                                        model = req, imageLoader = loader!!, contentDescription = p.name,
                                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2A1B4E), Color(0xFF141428)))))
                                }
                                Box(Modifier.fillMaxSize().background(Scrim))
                                Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Filled.Folder, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(p.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text("${p.asset_ids.size} elementi", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp), color = Color.Transparent,
                            border = BorderStroke(1.dp, AccentV.copy(alpha = 0.5f)), onClick = { showNewProject = true }
                        ) {
                            Column(Modifier.size(100.dp, 112.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Icon(Icons.Filled.Add, null, tint = AccentV, modifier = Modifier.size(26.dp))
                                Text("Nuova\nraccolta", color = AccentV, fontSize = 12.sp, lineHeight = 15.sp)
                            }
                        }
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            SectionHeader(Icons.Filled.History, "Generazioni (${visible.size})")
        }
        if (visible.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    if (filter == "Preferiti") "Nessun preferito: tocca il cuore su un elemento."
                    else "Nessun elemento qui.",
                    color = Muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 24.dp)
                )
            }
        }
            items(visible, key = { it.id }) { a ->
                val req = rememberImgReq(urls[a.id], loader)
                val isFav = favIds.contains(a.id)
                Box(
                    Modifier.aspectRatio(0.72f).clip(RoundedCornerShape(14.dp)).background(Card)
                        .clickable { onAsset("asset/${a.id}") }
                ) {
                    if (req != null && loader != null) {
                        AsyncImage(
                            model = req, imageLoader = loader!!, contentDescription = a.id,
                            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                        )
                    }
                    Box(Modifier.fillMaxSize().background(Scrim))
                    Surface(
                        shape = CircleShape, color = Color.Black.copy(alpha = 0.45f),
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                    ) {
                        IconButton(onClick = { toggleFav(a) }, modifier = Modifier.size(30.dp)) {
                            Icon(
                                if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                "Preferito", tint = if (isFav) Color(0xFFFF6EA9) else Color.White,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                    if (a.kind == "video") {
                        Surface(shape = RoundedCornerShape(8.dp), color = Color.Black.copy(alpha = 0.55f), modifier = Modifier.align(Alignment.TopStart).padding(6.dp)) {
                            Row(Modifier.padding(horizontal = 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(13.dp))
                                formatDuration(a.duration)?.let { d ->
                                    Spacer(Modifier.width(3.dp))
                                    Text(d, color = Color.White, fontSize = 11.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                    Column(Modifier.align(Alignment.BottomStart).padding(7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (a.kind == "video") Icons.Filled.Videocam else Icons.Filled.Image, null, tint = Color.White, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                assetTitle(a),
                                color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            if (a.width != null && a.height != null) "${a.width} × ${a.height}" else a.kind,
                            color = Color.White.copy(alpha = 0.7f), fontSize = 10.sp, maxLines = 1
                        )
                    }
                    if (a.job_id != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp), color = Color.Black.copy(alpha = 0.45f),
                            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        ) {
                            IconButton(onClick = { reuse(a) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Filled.ContentCopy, "Riusa", tint = Color.White, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
        }
    if (showNewProject) {
        AlertDialog(
            onDismissRequest = { showNewProject = false; newProjectName = "" },
            title = { Text("Nuova raccolta") },
            text = {
                OutlinedTextField(
                    value = newProjectName, onValueChange = { newProjectName = it },
                    placeholder = { Text("Nome raccolta") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        try {
                            if (newProjectName.isNotBlank()) repo.api().createProject(ProjectCreate(newProjectName.trim()))
                            reload()
                        } catch (_: Exception) {}
                    }
                    showNewProject = false; newProjectName = ""
                }) { Text("Crea", color = AccentV) }
            },
            dismissButton = { TextButton(onClick = { showNewProject = false; newProjectName = "" }) { Text("Annulla", color = Muted) } }
        )
    }
}

// ---------- Dettaglio progetto ----------

@Composable
fun ProjectDetailScreen(repo: StudioRepo, projectId: String, onAsset: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var project by remember { mutableStateOf<Project?>(null) }
    var assets by remember { mutableStateOf<List<Asset>>(emptyList()) }
    var urls by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var loader by remember { mutableStateOf<coil.ImageLoader?>(null) }
    var err by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(projectId) {
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val p = repo.api().projects().firstOrNull { it.id == projectId }
                project = p
                loader = repo.imageLoader()
                val ids = p?.asset_ids?.toSet().orEmpty()
                val selected = repo.api().assets().filter { it.id in ids }
                assets = selected
                urls = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    selected.associate { a -> a.id to (repo.assetUrl(a, true) ?: repo.assetUrl(a, false)) }
                }
                err = null
            } catch (e: Exception) {
                err = e.message
            }
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(project?.name ?: "Progetto", fontWeight = FontWeight.Bold, fontSize = 26.sp)
                Text("${assets.size} elementi", color = Muted, fontSize = 13.sp)
                err?.let { Text("Errore: $it", color = Warn, fontSize = 13.sp) }
            }
        }
        if (assets.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text("Nessun elemento in questo progetto.", color = Muted, fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 24.dp))
            }
        }
        items(assets, key = { it.id }) { a ->
            val req = rememberImgReq(urls[a.id], loader)
            Box(
                Modifier.aspectRatio(0.72f).clip(RoundedCornerShape(14.dp)).background(Card)
                    .clickable { onAsset("asset/${a.id}") }
            ) {
                if (req != null && loader != null) {
                    AsyncImage(
                        model = req, imageLoader = loader!!, contentDescription = assetTitle(a),
                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                    )
                }
                Box(Modifier.fillMaxSize().background(Scrim))
                Text(
                    assetTitle(a), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                )
            }
        }
    }
}

// ---------- Impostazioni ----------

@Composable
fun SettingsScreen(repo: StudioRepo, updater: AppUpdateManager) {
    val scope = rememberCoroutineScope()
    var base by remember { mutableStateOf("") }
    var tok by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var tokenVisible by rememberSaveable { mutableStateOf(false) }
    var showPruneConfirm by rememberSaveable { mutableStateOf(false) }
    var storage by remember { mutableStateOf<StorageOut?>(null) }
    var queueLen by remember { mutableStateOf<Int?>(null) }
    var gpus by remember { mutableStateOf<List<GpuInfo>>(emptyList()) }
    var gpuErr by remember { mutableStateOf<String?>(null) }
    var gpuLive by remember { mutableStateOf(false) }
    val updateState by updater.state.collectAsState()
    val ctx = LocalContext.current
    val notifLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) {}
    suspend fun refreshSystem(includeStorage: Boolean = true) {
        if (includeStorage) {
            try {
                val s = repo.api().status()
                storage = s.storage; queueLen = s.queue_length
            } catch (_: Exception) {}
        }
        try {
            gpus = repo.api().gpu()
            gpuErr = null
            gpuLive = true
        } catch (e: Exception) { gpuErr = e.message; gpuLive = false }
    }
    LaunchedEffect(Unit) {
        base = repo.baseUrl(); tok = repo.token()
        scope.launch { refreshSystem() }
        scope.launch { updater.checkForUpdates() }
    }
    // GPU live: refresh ogni 5s finché Impostazioni è visibile (perf: 1 call leggera).
    var gpuFails by remember { mutableStateOf(0) }
    LaunchedEffectResumed(Unit) {
        while (true) {
            ensureActive()
            // Backoff su errori: non spammare rete/batteria se il server è giù.
            kotlinx.coroutines.delay(5000L * (1 shl minOf(gpuFails, 3)))
            try {
                val fresh = repo.api().gpu()
                if (fresh != gpus) gpus = fresh
                if (gpuErr != null) gpuErr = null
                if (!gpuLive) gpuLive = true
                gpuFails = 0
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                gpuErr = e.message; gpuLive = false; gpuFails++
            }
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp).imePadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)
    ) {
        item { Text("Impostazioni", fontWeight = FontWeight.Bold, fontSize = 28.sp) }
        item {
            Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, CardBorder)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(Icons.Filled.Cloud, "Connessione server")
                    OutlinedTextField(
                        base, { base = it }, label = { Text("Indirizzo backend privato") },
                        placeholder = { Text("http://hermes.tail85940c.ts.net:8650/") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true
                    )
                    OutlinedTextField(
                        tok, { tok = it }, label = { Text("Token di pairing") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        visualTransformation = if (tokenVisible)
                            androidx.compose.ui.text.input.VisualTransformation.None
                        else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { tokenVisible = !tokenVisible }) {
                                Icon(
                                    if (tokenVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (tokenVisible) "Nascondi token" else "Mostra token",
                                    tint = Muted
                                )
                            }
                        }
                    )
                    GradientButton("Salva e testa", Icons.Filled.Check, onClick = {
                        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            try {
                                val b = base.trim()
                                if (b.startsWith("http://")) {
                                    val host = runCatching { java.net.URI(b).host?.lowercase() }.getOrNull()
                                    val allowed = host == "localhost" || host == "127.0.0.1" ||
                                        (host?.endsWith("tail85940c.ts.net") == true)
                                    if (!allowed) {
                                        msg = "HTTP in chiaro consentito solo per localhost o *.tail85940c.ts.net. Usa https:// o il nome tailnet."
                                        return@launch
                                    }
                                }
                                val normalized = repo.testConnection(base, tok)
                                repo.save(normalized, tok)
                                refreshSystem()
                                msg = "Connessione OK (capabilities autenticate) su $normalized."
                            } catch (e: Exception) { msg = "Errore: ${e.message}" }
                        }
                    })
                    if (msg.isNotBlank()) Text(msg, color = Muted, fontSize = 13.sp)
                    storage?.let {
                        Text(
                            "Spazio server: ${"%.1f".format(it.free_gb)} GB liberi su ${"%.0f".format(it.total_gb)} GB" +
                                (queueLen?.let { q -> " · $q job in coda" } ?: ""),
                            color = Muted, fontSize = 13.sp
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showPruneConfirm = true }, contentPadding = PaddingValues(0.dp)) {
                            Icon(Icons.Filled.DeleteSweep, null, tint = AccentV, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pulisci cronologia (falliti >30gg, upload >7gg)", color = AccentV, fontSize = 13.sp)
                        }
                    }
                    Text(
                        "Nessuna porta pubblica, nessuna telemetria esterna, nessun cloud. Solo tailnet privata + bearer.",
                        color = Muted, fontSize = 12.sp
                    )
                }
            }
        }
        item {
            Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, CardBorder)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SectionHeader(Icons.Filled.Memory, "GPU server") }
                        if (gpuLive) Text("· Live", color = Good, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        IconButton(onClick = { scope.launch(kotlinx.coroutines.Dispatchers.IO) { refreshSystem(false) } }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Filled.Refresh, "Aggiorna GPU", tint = AccentV, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (gpuErr != null) {
                        Text("GPU non leggibili: $gpuErr", color = Warn, fontSize = 13.sp)
                    } else if (gpus.isEmpty()) {
                        Text("Lettura GPU in corso…", color = Muted, fontSize = 13.sp)
                    }
                    gpus.forEach { g ->
                        Surface(shape = RoundedCornerShape(14.dp), color = Bg, border = BorderStroke(1.dp, CardBorder)) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("GPU ${g.index}", fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1)
                                    if (g.temp_c != null) Text("${g.temp_c.toInt()}°C", color = if (g.temp_c >= 80) Warn else Good, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Text(g.name.ifBlank { "—" }, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val used = g.mem_used_mb ?: 0.0
                                val total = g.mem_total_mb ?: 0.0
                                val frac = if (total > 0) (used / total).toFloat().coerceIn(0f, 1f) else 0f
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    LinearProgressIndicator(
                                        progress = { frac },
                                        modifier = Modifier.weight(1f).height(6.dp).clip(CircleShape),
                                        color = AccentB, trackColor = Color.White.copy(alpha = 0.12f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        if (total > 0) "${"%.1f".format(used / 1024)} / ${"%.0f".format(total / 1024)} GB" else "—",
                                        color = Muted, fontSize = 12.sp, maxLines = 1
                                    )
                                }
                                val u = g.util_pct
                                Text(
                                    if (u != null) "Computazione: ${u.toInt()}%" else "Computazione: —",
                                    color = Muted, fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, CardBorder)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(Icons.Filled.Refresh, "Aggiornamenti app")
                    Text(
                        "Versione installata ${updateState.currentVersionName} (${updateState.currentVersionCode})",
                        color = Muted, fontSize = 13.sp
                    )
                    Text(
                        updateState.statusMessage, fontSize = 13.sp,
                        color = if (updateState.signatureBlocked || updateState.lastError != null) Warn else Muted
                    )
                    if (updateState.isDownloading) {
                        LinearProgressIndicator(
                            progress = { updateState.downloadProgress },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                            color = AccentV, trackColor = Color.White.copy(alpha = 0.12f)
                        )
                        if (updateState.downloadLabel.isNotBlank()) Text(updateState.downloadLabel, color = Muted, fontSize = 12.sp)
                    }
                    updateState.lastError?.let { Text(it, color = Warn, fontSize = 13.sp) }
                    updateState.availableRelease?.let { r ->
                        Text("Release: ${r.versionName} (${r.versionCode})", color = AccentB, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        r.notes.take(3).forEach { n -> Text("• $n", color = Muted, fontSize = 13.sp) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { scope.launch { updater.checkForUpdates(force = true) } }, enabled = !updateState.isChecking && !updateState.isDownloading) {
                            Text(if (updateState.isChecking) "Controllo..." else "Controlla ora", color = AccentV, fontSize = 13.sp)
                        }
                        if (updateState.availableRelease != null && updateState.downloadedApkPath == null) {
                            TextButton(onClick = { scope.launch { updater.downloadAvailableUpdate() } }, enabled = !updateState.isDownloading) {
                                Text("Scarica update", color = AccentV, fontSize = 13.sp)
                            }
                        }
                        if (updateState.availableRelease != null && updateState.downloadedApkPath != null) {
                            TextButton(onClick = { updater.installDownloadedUpdate() }) { Text("Installa", color = AccentV, fontSize = 13.sp) }
                        }
                        updateState.rollbackVersionCode?.let { v ->
                            if (updateState.rollbackApkPath != null) {
                                TextButton(onClick = { updater.installRollbackUpdate() }) { Text("Torna a $v", color = AccentV, fontSize = 13.sp) }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Controllo automatico", modifier = Modifier.weight(1f), fontSize = 14.sp)
                        Switch(checked = updateState.autoCheckEnabled, onCheckedChange = { updater.setAutoCheckEnabled(it) })
                    }
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                        androidx.core.content.ContextCompat.checkSelfPermission(
                            ctx, android.Manifest.permission.POST_NOTIFICATIONS
                        ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) {
                        TextButton(onClick = { notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text("Abilita notifiche update", color = AccentV, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
    if (showPruneConfirm) {
        AlertDialog(
            onDismissRequest = { showPruneConfirm = false },
            title = { Text("Pulire la cronologia?") },
            text = { Text("Verranno eliminati i job falliti oltre 30 giorni e gli upload oltre 7 giorni. L'azione non può essere annullata.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        try {
                            val r = repo.api().prune(PruneBody())
                            msg = "Pulizia: ${r.deleted_jobs} job, ${r.deleted_uploads} file (${r.freed_bytes / 1024} KB)."
                            refreshSystem()
                        } catch (e: Exception) {
                            msg = "Pulizia fallita: ${e.message}"
                        }
                    }
                    showPruneConfirm = false
                }) { Text("Pulisci", color = Warn) }
            },
            dismissButton = {
                TextButton(onClick = { showPruneConfirm = false }) { Text("Annulla", color = Muted) }
            }
        )
    }
}

// ---------- Dettaglio asset (V2) ----------

@Composable
fun AssetDetailScreen(repo: StudioRepo, assetId: String, onReusePrompt: (String) -> Unit, onDeleted: () -> Unit, onViewer: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var asset by remember { mutableStateOf<Asset?>(null) }
    var jobPrompt by remember { mutableStateOf<String?>(null) }
    var promptFull by remember { mutableStateOf(false) }
    var isFav by remember { mutableStateOf(false) }
    val detailFavMutex = remember { Mutex() }
    var msg by remember { mutableStateOf("") }
    var showDelete by remember { mutableStateOf(false) }
    var showProjects by remember { mutableStateOf(false) }
    var projects by remember { mutableStateOf<List<Project>>(emptyList()) }
    var loader by remember { mutableStateOf<coil.ImageLoader?>(null) }
    var imgUrl by remember { mutableStateOf<String?>(null) }
    val req = rememberImgReq(imgUrl, loader)

    fun saveGallery(a: Asset) {
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                repo.saveToGallery(a)
                msg = "Salvato in galleria."
            } catch (e: Exception) { msg = "Download fallito: ${e.message}" }
        }
    }
    // API 26-28: MediaStore richiede WRITE_EXTERNAL_STORAGE a runtime.
    val galleryPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val a = asset
        if (granted && a != null) saveGallery(a)
        else if (!granted) msg = "Permesso archivio negato: impossibile salvare in Galleria."
    }

    suspend fun load() {
        try {
            val a = repo.api().asset(assetId)
            asset = a
            loader = repo.imageLoader()
            imgUrl = repo.assetUrl(a, true) ?: repo.assetUrl(a, false)
            isFav = try { repo.api().assets(favorite = true).any { it.id == assetId } } catch (_: Exception) { isFav }
            jobPrompt = try { a.job_id?.let { repo.api().job(it).prompt } } catch (_: Exception) { null }
            projects = try { repo.api().projects() } catch (_: Exception) { emptyList() }
        } catch (e: Exception) { msg = "Errore: ${e.message}" }
    }
    LaunchedEffect(assetId) { scope.launch(kotlinx.coroutines.Dispatchers.IO) { load() } }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp).imePadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)
    ) {
        item { Text("Dettaglio", fontWeight = FontWeight.Bold, fontSize = 28.sp) }
        item {
            Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, CardBorder)) {
                val ar = asset?.let { a ->
                    if (a.width != null && a.height != null && a.height > 0) {
                        (a.width.toFloat() / a.height).coerceIn(0.4f, 2.5f)
                    } else 1f
                } ?: 1f
                Box(
                    Modifier.fillMaxWidth().aspectRatio(ar).clip(CardShape)
                        .background(Color(0xFF141428)).clickable {
                            // Solo immagini: i video si riproducono inline qui sotto.
                            asset?.takeIf { it.kind != "video" }?.let { onViewer("viewer/${it.id}") }
                        }
                ) {
                    if (asset?.kind == "video" && asset != null) {
                        VideoPlayerBox(repo, asset!!, Modifier.fillMaxSize(), onError = { msg = it })
                    } else if (req != null && loader != null && asset != null) {
                        AsyncImage(
                            model = req, imageLoader = loader!!, contentDescription = asset!!.id,
                            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                        )
                    }
                }
            }
        }
        asset?.let { a ->
            item {
                Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, CardBorder)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (a.kind == "video") "Video" else "Immagine", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                            StatusPill(if (isFav) "Preferito" else a.kind, isFav)
                        }
                        if (a.width != null && a.height != null) Text("Risoluzione: ${a.width} × ${a.height}", color = Muted, fontSize = 14.sp)
                        formatDuration(a.duration)?.let { Text("Durata: $it", color = Muted, fontSize = 14.sp) }
                        a.job_id?.let { Text("Job: $it", color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        jobPrompt?.let {
                            Text(it, fontSize = 14.sp, maxLines = if (promptFull) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = { promptFull = !promptFull }, contentPadding = PaddingValues(0.dp)) {
                                Text(if (promptFull) "Mostra meno" else "Mostra tutto", color = AccentV, fontSize = 13.sp)
                            }
                        }
                        if (msg.isNotBlank()) Text(msg, color = Warn, fontSize = 13.sp)
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) {
                            GradientButton("Scarica", Icons.Filled.Download, onClick = {
                                if (android.os.Build.VERSION.SDK_INT < 29 &&
                                    androidx.core.content.ContextCompat.checkSelfPermission(
                                        ctx, android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                ) {
                                    galleryPerm.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                } else {
                                    saveGallery(a)
                                }
                            })
                        }
                        Box(Modifier.weight(1f)) {
                            GradientButton("Condividi", Icons.Filled.Share, blue = true, onClick = {
                                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                    try {
                                        val f = repo.downloadToCache(a)
                                        // startActivity dal Main (niente NEW_TASK necessario così).
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                            ctx.startActivity(android.content.Intent.createChooser(repo.shareFile(f, a.kind), "Condividi"))
                                        }
                                    } catch (e: Exception) { msg = "Condivisione fallita: ${e.message}" }
                                }
                            })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) {
                            GradientButton(if (isFav) "Rimuovi preferito" else "Preferito", Icons.Filled.Favorite, onClick = {
                                val to = !isFav
                                isFav = to
                                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                    // Serializza come in Libreria: niente toggle persi su doppio tap.
                                    detailFavMutex.withLock {
                                        try { repo.api().favorite(a.id, to) } catch (_: Exception) { isFav = !to }
                                    }
                                }
                            })
                        }
                        Box(Modifier.weight(1f)) {
                            GradientButton("Progetto", Icons.Filled.Folder, blue = true, onClick = { showProjects = true })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        // Il prompt torna nel tab giusto: soggetto per immagini, movimento per video.
                        if (a.job_id != null) {
                            Box(Modifier.weight(1f)) {
                                GradientButton("Riusa prompt", Icons.Filled.ContentCopy, onClick = {
                                    val p = jobPrompt
                                    val tab = if (a.kind == "video") "video" else "image"
                                    onReusePrompt(if (p.isNullOrBlank()) "create?tab=$tab" else "create?tab=$tab&prompt=" + Uri.encode(p))
                                })
                            }
                        }
                        Box(Modifier.weight(1f)) {
                            GradientButton("Elimina", Icons.Filled.Delete, onClick = { showDelete = true })
                        }
                    }
                }
            }
        }
    }
    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Eliminare questo elemento?") },
            text = { Text("File, miniatura e riferimenti verranno rimossi dal server. L'azione è definitiva.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        try {
                            repo.deleteAsset(assetId)
                            // popBackStack sul Main, come ogni chiamata NavController.
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { onDeleted() }
                        } catch (e: Exception) { msg = "Eliminazione fallita: ${e.message}" }
                    }
                    showDelete = false
                }) { Text("Elimina", color = Warn) }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Annulla", color = Muted) } }
        )
    }
    if (showProjects && asset != null) {
        val aid = asset!!.id
        AlertDialog(
            onDismissRequest = { showProjects = false },
            title = { Text("Assegna a progetto") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (projects.isEmpty()) {
                        item { Text("Nessun progetto: crealo dalla Libreria.", color = Muted, fontSize = 14.sp) }
                    }
                    items(projects, key = { it.id }) { p ->
                        TextButton(onClick = {
                            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                try {
                                    repo.api().addToProject(p.id, aid)
                                    msg = "Aggiunto a ${p.name}."
                                } catch (e: Exception) { msg = "Errore: ${e.message}" }
                            }
                            showProjects = false
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text("${p.name} (${p.asset_ids.size})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {                         TextButton(onClick = { showProjects = false }) { Text("Chiudi", color = Muted) } }
        )
    }
}

// ---------- Dettaglio job (V2) ----------

@Composable
fun JobDetailScreen(repo: StudioRepo, jobId: String, onReusePrompt: (String) -> Unit, onOpenAsset: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var outAssets by remember { mutableStateOf<List<Asset>>(emptyList()) }
    var outUrls by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var msg by remember { mutableStateOf("") }
    var loader by remember { mutableStateOf<coil.ImageLoader?>(null) }

    suspend fun load() {
        try {
            val j = repo.api().job(jobId)
            job = j
            loader = repo.imageLoader()
            // Parallelo: N+1 sequenziale inchioda il dettaglio su job con molti output.
            val found = kotlinx.coroutines.coroutineScope {
                j.outputs.map { aid ->
                    async(kotlinx.coroutines.Dispatchers.IO) {
                        try { repo.api().asset(aid) } catch (_: Exception) { null }
                    }
                }.awaitAll().filterNotNull()
            }
            outAssets = found
            outUrls = found.associate { a -> a.id to ((repo.assetUrl(a, true) ?: repo.assetUrl(a, false))) }
        } catch (e: Exception) { msg = "Errore: ${e.message}" }
    }
    LaunchedEffectResumed(jobId) {
        while (true) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { load() }
            val st = job?.status
            if (st !in setOf("queued", "preparing", "running", "cancelling")) break
            kotlinx.coroutines.delay(2000)
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp).imePadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)
    ) {
        item { Text("Dettaglio job", fontWeight = FontWeight.Bold, fontSize = 28.sp) }
        job?.let { j ->
            item {
                Surface(shape = CardShape, color = Card, border = BorderStroke(1.dp, CardBorder)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(jobLabel(j.status), fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                            StatusPill(jobLabel(j.status), jobGood(j.status))
                        }
                        Text(j.prompt, fontSize = 14.sp)
                        Text(
                            buildString {
                                append("${j.engine} · ${j.model}")
                                if (j.width != null && j.height != null) append(" · ${j.width}×${j.height}")
                                j.steps?.let { append(" · $it step") }
                                j.seed?.let { append(" · seed $it") }
                            },
                            color = Muted, fontSize = 13.sp
                        )
                        val active = j.status in setOf("queued", "preparing", "running", "cancelling")
                        if (active) {
                            if (j.phase == "executing" || j.phase == "saving" || j.progress == null) {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                    color = AccentV, trackColor = Color.White.copy(alpha = 0.12f)
                                )
                                Text(phaseLabel(j), color = Muted, fontSize = 12.sp)
                            } else {
                                LinearProgressIndicator(
                                    progress = { ((j.progress ?: 0.0).toFloat()).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                    color = AccentV, trackColor = Color.White.copy(alpha = 0.12f)
                                )
                            }
                        }
                        if (!j.error.isNullOrBlank()) Text(j.error!!.take(300), color = Warn, fontSize = 13.sp)
                        if (msg.isNotBlank()) Text(msg, color = Warn, fontSize = 13.sp)
                    }
                }
            }
            if (j.status in listOf("queued", "running", "preparing")) {
                item {
                    GradientButton("Annulla job", Icons.Filled.Close, onClick = {
                        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            try {
                                job = repo.api().cancel(j.id)
                            } catch (e: Exception) { msg = "Errore: ${e.message}" }
                        }
                    })
                }
            }
            if (outAssets.isNotEmpty()) {
                item {
                    SectionHeader(Icons.Filled.Image, "Risultati (${outAssets.size})")
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(outAssets, key = { it.id }) { a ->
                            val req = rememberImgReq(outUrls[a.id], loader)
                            Surface(shape = RoundedCornerShape(14.dp), color = Card, border = BorderStroke(1.dp, CardBorder), onClick = { onOpenAsset("asset/${a.id}") }) {
                                Box(Modifier.size(140.dp, 160.dp).clip(RoundedCornerShape(14.dp))) {
                                    if (req != null && loader != null) {
                                        AsyncImage(
                                            model = req, imageLoader = loader!!, contentDescription = a.id,
                                            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item {
                val reuseTab = if (j.taskType == "video") "video" else "image"
                GradientButton("Riusa prompt", Icons.Filled.ContentCopy, onClick = {
                    onReusePrompt("create?tab=$reuseTab&prompt=" + Uri.encode(j.prompt))
                })
            }
        } ?: item {
            if (msg.isNotBlank()) Text(msg, color = Warn, fontSize = 13.sp)
            else Text("Caricamento job…", color = Muted, fontSize = 14.sp)
        }
    }
}

// ---------- Visore a tutto schermo con zoom ----------

@Composable
fun FullscreenViewerScreen(repo: StudioRepo, assetId: String, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf<String?>(null) }
    var loader by remember { mutableStateOf<coil.ImageLoader?>(null) }
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val req = rememberImgReq(url, loader)
    val ts = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 5f)
        offset = if (scale <= 1f) Offset.Zero else offset + pan
    }
    LaunchedEffect(assetId) {
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val a = repo.api().asset(assetId)
                loader = repo.imageLoader()
                url = repo.assetUrl(a, false) ?: repo.assetUrl(a, true)
            } catch (_: Exception) {}
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (req != null && loader != null) {
            AsyncImage(
                model = req, imageLoader = loader!!, contentDescription = assetId,
                modifier = Modifier.fillMaxSize().transformable(ts)
                    .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
                contentScale = ContentScale.Fit
            )
        }
        Surface(
            shape = CircleShape, color = Color.Black.copy(alpha = 0.55f),
            modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
            onClick = onClose
        ) {
            Icon(Icons.Filled.Close, "Chiudi", tint = Color.White, modifier = Modifier.padding(10.dp).size(22.dp))
        }
        if (scale > 1f) {
            Surface(
                shape = RoundedCornerShape(8.dp), color = Color.Black.copy(alpha = 0.55f),
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                onClick = { scale = 1f; offset = Offset.Zero }
            ) {
                Text("Tocca per ripristinare", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            }
        }
    }
}


// ---------- Player video in-app (ExoPlayer, niente app esterne) ----------

@Composable
fun VideoPlayerBox(repo: StudioRepo, asset: Asset, modifier: Modifier = Modifier, onError: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var player by remember { mutableStateOf<androidx.media3.exoplayer.ExoPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    var posMs by remember { mutableStateOf(0L) }
    var durMs by remember { mutableStateOf(0L) }
    var ready by remember { mutableStateOf(false) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(asset.id) {
        var p: androidx.media3.exoplayer.ExoPlayer? = null
        // Pausa quando l'app va in background: niente audio fantasma.
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) p?.pause()
        }
        lifecycle.addObserver(obs)
        val job = scope.launch {
            try {
                val url = repo.assetUrl(asset, false) ?: repo.assetUrl(asset, true)
                    ?: throw IllegalStateException("URL video mancante")
                val tok = repo.token()
                val dsf = androidx.media3.datasource.DefaultHttpDataSource.Factory()
                    .setConnectTimeoutMs(15000).setReadTimeoutMs(60000)
                if (tok.isNotBlank()) dsf.setDefaultRequestProperties(mapOf("Authorization" to "Bearer $tok"))
                val source = androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(dsf)
                    .createMediaSource(androidx.media3.common.MediaItem.fromUri(url))
                p = androidx.media3.exoplayer.ExoPlayer.Builder(ctx).build().also { exo ->
                    exo.addListener(object : androidx.media3.common.Player.Listener {
                        override fun onIsPlayingChanged(v: Boolean) { playing = v }
                        override fun onPlaybackStateChanged(s: Int) {
                            ready = s == androidx.media3.common.Player.STATE_READY
                            ended = s == androidx.media3.common.Player.STATE_ENDED
                            if (s == androidx.media3.common.Player.STATE_READY) {
                                durMs = exo.duration.coerceAtLeast(0L)
                            }
                        }
                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                            onError("Riproduzione fallita: ${error.errorCodeName}")
                        }
                    })
                    exo.setMediaSource(source)
                    exo.prepare()
                    exo.playWhenReady = true
                    player = exo
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                onError("Riproduzione fallita: ${e.message}")
            }
        }
        onDispose {
            job.cancel()
            lifecycle.removeObserver(obs)
            try { p?.release() } catch (_: Exception) {}
            if (player === p) player = null
        }
    }
    // Avanzamento tempo mentre riproduce (sospeso durante lo scrub).
    var seeking by remember { mutableStateOf(false) }
    LaunchedEffect(playing, player) {
        while (playing) {
            ensureActive()
            kotlinx.coroutines.delay(500)
            if (!seeking) {
                player?.let { posMs = it.currentPosition.coerceAtLeast(0L) }
            }
        }
    }
    val current = player
    Box(modifier.background(Color.Black)) {
        if (current != null) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { c ->
                    androidx.media3.ui.PlayerView(c).apply {
                        this.player = current
                        useController = false
                    }
                },
                update = { view -> view.player = current },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(Modifier.fillMaxSize().background(Color(0xFF141428)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AccentV, modifier = Modifier.size(40.dp))
            }
        }
        // Controller nostro: solo controlli veri (play/pausa + seek + tempi).
        if (current != null && (ready || ended)) {
            Surface(
                shape = CircleShape, color = Color.Black.copy(alpha = 0.55f),
                modifier = Modifier.align(Alignment.Center),
                onClick = {
                    if (ended) current.seekTo(0)
                    if (playing) current.pause() else current.play()
                }
            ) {
                Icon(
                    if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    if (playing) "Pausa" else "Riproduci",
                    tint = Color.White, modifier = Modifier.padding(14.dp).size(34.dp)
                )
            }
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                if (durMs > 0) {
                    // Frazione 0..1: niente perdita di precisione Float sui ms.
                    val frac = (posMs.toDouble() / durMs).toFloat().coerceIn(0f, 1f)
                    Slider(
                        value = frac,
                        onValueChange = {
                            seeking = true
                            posMs = (it * durMs).toLong()
                        },
                        onValueChangeFinished = {
                            current.seekTo(posMs)
                            seeking = false
                        },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(thumbColor = AccentV, activeTrackColor = AccentV)
                    )
                }
                Text(
                    "${fmtMs(posMs)} / ${fmtMs(durMs)}",
                    color = Color.White, fontSize = 12.sp, maxLines = 1
                )
            }
        }
    }
}

private fun fmtMs(ms: Long): String {
    if (ms < 0) return "0:00"
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}