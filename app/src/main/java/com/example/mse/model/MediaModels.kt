package com.example.mse.model

enum class MediaKind(val title: String, val extension: String, val mime: String) {
    PHOTO_JPEG("Фото JPEG", "jpg", "image/jpeg"),
    PHOTO_PNG("Фото PNG", "png", "image/png"),
    PHOTO_WEBP("Фото WebP", "webp", "image/webp"),
    PDF("PDF", "pdf", "application/pdf"),
    DOCX("DOCX", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");

    val isPhoto get() = this == PHOTO_JPEG || this == PHOTO_PNG || this == PHOTO_WEBP
}

enum class MediaGroup(val title: String) { PHOTO("Фото"), PDF("PDF"), DOCX("DOCX") }

val MediaKind.group: MediaGroup
    get() = when {
        isPhoto -> MediaGroup.PHOTO
        this == MediaKind.PDF -> MediaGroup.PDF
        else -> MediaGroup.DOCX
    }

data class MediaItem(
    val id: String,
    val objectId: String,
    val displayName: String,
    val fileName: String,
    val kind: MediaKind,
    val sizeBytes: Long,
    val addedAtMs: Long,
    val width: Int? = null,
    val height: Int? = null
)

enum class MediaSort(val title: String) { DATE("Дата"), NAME("Назва"), TYPE("Тип"), SIZE("Розмір") }

data class MediaQuery(
    val groups: Set<MediaGroup> = emptySet(),
    val search: String = "",
    val sort: MediaSort = MediaSort.DATE,
    val descending: Boolean = true
)

class MediaRejectedException(message: String) : Exception(message)
