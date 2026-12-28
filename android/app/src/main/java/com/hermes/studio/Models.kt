package com.hermes.studio

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class Health(val status: String = "", val backend_version: String = "", val api_version: String = "")

@JsonClass(generateAdapter = true)
data class CapTask(
    val task: String = "",
    val engine: String = "",
    val model: String = "",
    val enabled: Boolean = false,
    val disabled_reason: String? = null,
    val max_width: Int? = null,
    val max_height: Int? = null,
    val supports_reference: Boolean = false,
    val notes: String = ""
)

@JsonClass(generateAdapter = true)
data class Capabilities(val image: List<CapTask> = emptyList(), val video: List<CapTask> = emptyList())

@JsonClass(generateAdapter = true)
data class Project(
    val id: String = "",
    val name: String = "",
    val created_at: String = "",
    val asset_ids: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class ProjectCreate(val name: String)

@JsonClass(generateAdapter = true)
data class GpuInfo(
    val index: Int = 0,
    val name: String = "",
    val temp_c: Double? = null,
    val util_pct: Double? = null,
    val mem_used_mb: Double? = null,
    val mem_total_mb: Double? = null
)

@JsonClass(generateAdapter = true)
data class JobCreate(
    val taskType: String,
    val prompt: String,
    val engine: String? = null,
    val model: String? = null,
    val negative_prompt: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val steps: Int? = null,
    val seed: Long? = null,
    val duration: Double? = null,
    val style_preset: String? = null,
    val asset_ids: List<String> = emptyList(),
    val idempotency_key: String? = null,
    val video_mode: String? = null,
    val input_video_asset_id: String? = null,
    val use_custom_negative_prompt: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class Job(
    val id: String = "",
    val taskType: String = "",
    val status: String = "",
    val engine: String = "",
    val model: String = "",
    val prompt: String = "",
    val width: Int? = null,
    val height: Int? = null,
    val steps: Int? = null,
    val seed: Long? = null,
    val duration: Double? = null,
    val video_mode: String? = null,
    val asset_ids: List<String> = emptyList(),
    val comfy_prompt_id: String? = null,
    val progress: Double? = null,
    val phase: String? = null,
    val error: String? = null,
    val outputs: List<String> = emptyList(),
    val created_at: String = "",
    val updated_at: String = ""
)

@JsonClass(generateAdapter = true)
data class UploadOut(
    val asset_upload_id: String = "",
    val asset_id: String = "",
    val path: String = "",
    val bytes: Long = 0L
)

@JsonClass(generateAdapter = true)
data class PruneBody(
    val older_than_days: Double = 30.0,
    val include_completed: Boolean = false,
    val prune_uploads_older_than_days: Double = 7.0,
    val limit: Int = 500
)

@JsonClass(generateAdapter = true)
data class PruneOut(
    val deleted_jobs: Int = 0,
    val deleted_uploads: Int = 0,
    val freed_bytes: Long = 0L
)

@JsonClass(generateAdapter = true)
data class LibraryEntry(
    val name: String = "",
    val kind: String = "",
    val path: String = "",
    val size_bytes: Long = 0L,
    val modified_at: Double = 0.0
)

@JsonClass(generateAdapter = true)
data class LibraryOut(
    val root: String = "",
    val path: String = "",
    val parent: String? = null,
    val dirs: List<LibraryEntry> = emptyList(),
    val files: List<LibraryEntry> = emptyList()
)

@JsonClass(generateAdapter = true)
data class LibraryImport(val path: String)

@JsonClass(generateAdapter = true)
data class Asset(
    val id: String = "",
    val kind: String = "",
    val path: String = "",
    val thumb: String? = null,
    val job_id: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val duration: Double? = null,
    val created_at: String = "",
    val prompt: String = ""
)
