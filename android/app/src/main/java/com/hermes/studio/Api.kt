package com.hermes.studio

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import coil.ImageLoader
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

private val Context.store by preferencesDataStore("hermes_studio")
private val KEY_BASE = stringPreferencesKey("base_url")
private val KEY_TOKEN = stringPreferencesKey("bearer")

@JsonClass(generateAdapter = true)
data class StorageOut(val free_gb: Double = 0.0, val total_gb: Double = 0.0)

@JsonClass(generateAdapter = true)
data class StatusOut(
    val backend: String = "",
    val queue_length: Int = 0,
    val storage: StorageOut? = null,
    val manager_state: String? = null,
    val manager_desired: String? = null
)

interface StudioApi {
    @GET("api/v1/health") suspend fun health(): Health
    @GET("api/v1/capabilities") suspend fun capabilities(): Capabilities
    @GET("api/v1/status") suspend fun status(): StatusOut
    @GET("api/v1/gpu") suspend fun gpu(): List<GpuInfo>
    @GET("api/v1/jobs") suspend fun jobs(@Query("limit") limit: Int = 50): List<Job>
    @GET("api/v1/jobs/{id}") suspend fun job(@Path("id") id: String): Job
    @POST("api/v1/jobs") suspend fun createJob(@Body b: JobCreate): Job
    @POST("api/v1/jobs/{id}/cancel") suspend fun cancel(@Path("id") id: String): Job
    @GET("api/v1/assets")
    suspend fun assets(
        @Query("kind") kind: String? = null,
        @Query("favorite") favorite: Boolean? = null
    ): List<Asset>
    @GET("api/v1/assets/{id}") suspend fun asset(@Path("id") id: String): Asset
    @Multipart
    @POST("api/v1/assets/upload")
    suspend fun upload(@Part file: MultipartBody.Part): UploadOut
    @POST("api/v1/assets/{id}/favorite")
    suspend fun favorite(@Path("id") id: String, @Query("on") on: Boolean = true)
    @POST("api/v1/projects/{pid}/assets/{aid}")
    suspend fun addToProject(@Path("pid") pid: String, @Path("aid") aid: String)
    @DELETE("api/v1/assets/{id}") suspend fun deleteAsset(@Path("id") id: String)
    @POST("api/v1/maintenance/prune") suspend fun prune(@Body b: PruneBody): PruneOut
    @GET("api/v1/projects") suspend fun projects(): List<Project>
    @POST("api/v1/projects") suspend fun createProject(@Body b: ProjectCreate): Project
    @GET("api/v1/library") suspend fun library(@Query("path") path: String = ""): LibraryOut
    @POST("api/v1/library/import") suspend fun importLibrary(@Body b: LibraryImport): Asset
}

class StudioRepo(private val ctx: Context) {
    private val moshi: Moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()

    private var cachedBase = ""
    private var cachedApi: StudioApi? = null
    private var cachedToken = "__unset__"
    private var cachedLoader: ImageLoader? = null
    private var loaderToken = "__unset__"
    private var cachedClient: OkHttpClient? = null
    private var clientKey = ""
    @Volatile private var offlineUntil = 0L

    suspend fun baseUrl(): String =
        ctx.store.data.map { it[KEY_BASE] ?: "http://hermes.tail85940c.ts.net:8650/" }.first().let {
            if (it.endsWith("/")) it else "$it/"
        }

    suspend fun token(): String = ctx.store.data.map { it[KEY_TOKEN] ?: "" }.first()

    suspend fun save(base: String, token: String) {
        var b = base.trim()
        require(b.startsWith("http://") || b.startsWith("https://")) { "URL deve iniziare con http(s)://" }
        if (!b.endsWith("/")) b += "/"
        // Fail-fast su URL malformati invece di crash Retrofit/OkHttp dopo.
        b.toHttpUrl()
        ctx.store.edit { it[KEY_BASE] = b; it[KEY_TOKEN] = token.trim() }
        cachedApi = null; cachedLoader = null
        // Mai spegnere il client vecchio: loader/SSE già in volo lo stanno usando.
        // Si azzera il riferimento e i nuovi usi ne creano uno aggiornato.
        cachedClient = null; clientKey = ""
        memJobs = null; memAssets = null; memCaps = null
    }

    private fun hasNetwork(): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun buildClient(tok: String): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            // Offline/DNS rotto: fallisci subito, non raddoppiare i tentativi.
            .retryOnConnectionFailure(false)
            .addInterceptor(Interceptor { c ->
                // Senza rete, o subito dopo un errore di trasporto, non tentare
                // nemmeno DNS/connect: offline il tap non deve aspettare.
                if (!hasNetwork() || System.currentTimeMillis() < offlineUntil) {
                    throw java.io.IOException("offline")
                }
                val r = c.request().newBuilder()
                if (tok.isNotBlank()) r.addHeader("Authorization", "Bearer $tok")
                try {
                    c.proceed(r.build()).also { offlineUntil = 0L }
                } catch (e: java.io.IOException) {
                    // Cooldown breve: evita una raffica di DNS timeout di 5s.
                    offlineUntil = System.currentTimeMillis() + 7000L
                    throw e
                }
            }).build()

    suspend fun api(): StudioApi {
        val base = baseUrl()
        val tok = token()
        if (cachedApi != null && base == cachedBase && tok == cachedToken) return cachedApi!!
        val cli = authedClient()
        val api = Retrofit.Builder().baseUrl(base).client(cli)
            .addConverterFactory(MoshiConverterFactory.create(moshi)).build()
            .create(StudioApi::class.java)
        cachedBase = base; cachedToken = tok; cachedApi = api
        return api
    }

    suspend fun absoluteUrl(relativeOrAbsolute: String?): String? {
        if (relativeOrAbsolute.isNullOrBlank()) return null
        if (relativeOrAbsolute.startsWith("http")) return relativeOrAbsolute
        val base = baseUrl().trimEnd('/')
        val rel = if (relativeOrAbsolute.startsWith("/")) relativeOrAbsolute else "/$relativeOrAbsolute"
        return base + rel
    }

    suspend fun assetUrl(a: Asset, thumb: Boolean): String? {
        val rel = if (thumb) a.thumb ?: a.path else a.path
        return absoluteUrl(rel)
    }

    suspend fun imageLoader(): ImageLoader {
        val tok = token()
        if (cachedLoader != null && tok == loaderToken) return cachedLoader!!
        val loader = ImageLoader.Builder(ctx).okHttpClient(authedClient()).crossfade(true).build()
        cachedLoader = loader; loaderToken = tok
        return loader
    }

    // Cache di sessione (stale-while-revalidate): le schermate mostrano subito
    // l'ultimo stato noto e aggiornano in background — niente spinner a ogni
    // navigazione. Solo memoria, mai disco: la verità resta sul server.
    @Volatile var memJobs: List<Job>? = null
    @Volatile var memAssets: List<Asset>? = null
    @Volatile var memCaps: Capabilities? = null

    suspend fun testConnection(): String {
        api().capabilities()
        return baseUrl()
    }

    /** Test di un candidato PRIMA di salvarlo: un URL rotto non sovrascrive la config buona. */
    suspend fun testConnection(candidateBase: String, candidateToken: String): String {
        var b = candidateBase.trim()
        if (!b.endsWith("/")) b += "/"
        b.toHttpUrl()
        val cli = buildClient(candidateToken.trim())
        try {
            val api = Retrofit.Builder().baseUrl(b).client(cli)
                .addConverterFactory(MoshiConverterFactory.create(moshi)).build()
                .create(StudioApi::class.java)
            api.capabilities()
            return b
        } finally {
            runCatching { cli.dispatcher.executorService.shutdown() }
            cli.connectionPool.evictAll()
        }
    }

    suspend fun authedClient(): OkHttpClient {
        val key = baseUrl() + "|" + token()
        cachedClient?.let { if (clientKey == key) return it }
        val cli = buildClient(token())
        cachedClient = cli; clientKey = key
        return cli
    }

    suspend fun deleteAsset(id: String) {
        api().deleteAsset(id)
    }

    /** Upload foto dal telefono (Photo Picker): diventa subito elemento di libreria. */
    suspend fun uploadImage(uri: Uri): UploadOut = withContext(Dispatchers.IO) {
        val resolver = ctx.contentResolver
        val mime = (resolver.getType(uri) ?: "").lowercase()
        // Solo ciò che il backend accetta (sniff JPEG/PNG/WebP): niente heic/gif etichettati male.
        val ext = when {
            mime.contains("jpeg") || mime == "image/jpg" -> ".jpg"
            mime == "image/png" -> ".png"
            mime == "image/webp" -> ".webp"
            else -> throw IllegalStateException("Solo JPEG/PNG/WebP")
        }
        val tmp = java.io.File(ctx.cacheDir, "upload-${System.currentTimeMillis()}$ext")
        try {
            var total = 0L
            val input = resolver.openInputStream(uri) ?: throw IllegalStateException("File non leggibile")
            input.use { src ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        val n = src.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > 25L * 1024 * 1024) throw IllegalStateException("File oltre 25 MB")
                        out.write(buf, 0, n)
                    }
                }
            }
            if (total == 0L) throw IllegalStateException("File vuoto")
            val part = MultipartBody.Part.createFormData(
                "f", "upload$ext", tmp.asRequestBody(mime.toMediaType()))
            api().upload(part)
        } finally {
            tmp.delete()
        }
    }

    /** SSE live: sopra il client condiviso, senza read timeout (standard SSE). */
    suspend fun watchEvents(listener: EventSourceListener): EventSource {
        // newBuilder condivide dispatcher/pool: niente client nuovo a ogni connessione.
        val cli = authedClient().newBuilder()
            .readTimeout(0, TimeUnit.MINUTES)
            .build()
        val req = Request.Builder().url(baseUrl().trimEnd('/') + "/api/v1/events").build()
        return EventSources.createFactory(cli).newEventSource(req, listener)
    }

    /** Scarica l'originale in cache (per share/galleria). */
    suspend fun downloadToCache(a: Asset): java.io.File = withContext(Dispatchers.IO) {
        val url = absoluteUrl(a.path) ?: throw IllegalStateException("URL asset mancante")
        val dir = java.io.File(ctx.cacheDir, "hermes-share").apply { mkdirs() }
        // Nome provvisorio unico: share+save concorrenti non si pestano i piedi.
        val tmp = java.io.File(dir, "${a.id}-${System.nanoTime()}.bin")
        var ext = if (a.kind == "video") ".mp4" else ".jpg"
        try {
            authedClient().newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) throw IllegalStateException("Download fallito (${r.code})")
                ext = when {
                    (r.header("Content-Type") ?: "").contains("png") -> ".png"
                    (r.header("Content-Type") ?: "").contains("webp") -> ".webp"
                    (r.header("Content-Type") ?: "").contains("mp4") -> ".mp4"
                    (r.header("Content-Type") ?: "").contains("webm") -> ".webm"
                    a.kind == "video" -> ".mp4"
                    else -> ".jpg"
                }
                val body = r.body ?: throw IllegalStateException("Risposta vuota")
                body.byteStream().use { input ->
                    tmp.outputStream().use { input.copyTo(it) }
                }
            }
            val out = java.io.File(dir, a.id + ext)
            if (out.exists()) out.delete()
            if (!tmp.renameTo(out)) {
                // renameTo può fallire: fallback copia (stessi permessi cache).
                tmp.copyTo(out, overwrite = true)
                tmp.delete()
            }
            out
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    fun shareFile(file: java.io.File, kind: String): android.content.Intent {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        return android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = if (kind == "video") "video/*" else "image/*"
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Salva in Galleria via MediaStore. Ritorna Uri di sistema. */
    suspend fun saveToGallery(a: Asset): Uri = withContext(Dispatchers.IO) {
        val file = downloadToCache(a)
        // Estensione/MIME veri dal file scaricato, non presunti dal kind.
        val ext = "." + file.extension.ifBlank { if (a.kind == "video") "mp4" else "jpg" }
        val mime = when (ext.lowercase()) {
            ".png" -> "image/png"
            ".webp" -> "image/webp"
            ".mp4" -> "video/mp4"
            ".webm" -> "video/webm"
            else -> if (a.kind == "video") "video/*" else "image/jpeg"
        }
        val isVideo = mime.startsWith("video/")
        val resolver = ctx.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (isVideo) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "hermes_${a.id}$ext")
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, if (isVideo) "Movies/HermesStudio" else "Pictures/HermesStudio")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(collection, values) ?: throw IllegalStateException("MediaStore non disponibile")
        resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            ?: throw IllegalStateException("Scrittura galleria fallita")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        uri
    }
}
