package com.pdfku.app.model

data class TextBox(
    val text: String,
    val rect: NormRect
)

data class SearchMatch(
    val pageIndex: Int,
    val rects: List<NormRect>,
    val snippet: String
)

