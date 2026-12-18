package com.ntlu.offlinetranslator.model

enum class Language(val code: String, val flag: String, val displayName: String, val localeTag: String) {
    VI("vi", "🇻🇳", "Tiếng Việt", "vi-VN"),
    EN("en", "🇺🇸", "English", "en-US"),
    ZH("zh", "🇨🇳", "中文", "zh-CN"),
    KM("km", "🇰🇭", "ភាសាខ្មែរ", "km-KH");

    companion object {
        fun fromCode(code: String): Language = entries.firstOrNull { it.code == code } ?: VI
    }
}

data class ModelPackageInfo(
    val id: String,
    val type: String,
    val languages: List<String>,
    val license: String,
    val filename: String,
    val url: String,
    val sizeBytes: Long,
    val sizeMb: Double,
    val sha256: String,
)

enum class DownloadStatus { NOT_INSTALLED, DOWNLOADING, VERIFYING, EXTRACTING, INSTALLED, ERROR }

data class ModelInstallState(
    val info: ModelPackageInfo,
    val status: DownloadStatus = DownloadStatus.NOT_INSTALLED,
    val progress: Float = 0f,
    val errorMessage: String? = null,
)

data class DictionaryEntry(
    val id: Long,
    val vi: String,
    val en: String,
    val zh: String,
    val km: String,
    val category: String,
)

data class HistoryItem(
    val id: Long,
    val srcLang: String,
    val tgtLang: String,
    val sourceText: String,
    val translatedText: String,
    val sourceEngine: String,
    val createdAt: Long,
)
