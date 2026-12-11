package com.pdfku.app.model

data class RecentFile(
    val uriString: String,
    val displayName: String,
    val lastPage: Int,
    val pageCount: Int,
    val lastOpenedAt: Long
)

enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

enum class ReadingMode {
    NORMAL,
    DARK_INVERT,
    SEPIA
}

