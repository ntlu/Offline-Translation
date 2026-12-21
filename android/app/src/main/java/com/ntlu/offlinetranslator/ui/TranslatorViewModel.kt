package com.ntlu.offlinetranslator.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ntlu.offlinetranslator.BuildConfig
import com.ntlu.offlinetranslator.ai.AppReleaseInfo
import com.ntlu.offlinetranslator.ai.AppUpdater
import com.ntlu.offlinetranslator.ai.HybridTranslationEngine
import com.ntlu.offlinetranslator.ai.LocalTtsEngine
import com.ntlu.offlinetranslator.ai.ModelManager
import com.ntlu.offlinetranslator.ai.NllbOnnxTranslator
import com.ntlu.offlinetranslator.ai.PcmAudioRecorder
import com.ntlu.offlinetranslator.ai.SherpaSttEngine
import com.ntlu.offlinetranslator.ai.SherpaTtsEngine
import com.ntlu.offlinetranslator.data.DictionaryDbHelper
import com.ntlu.offlinetranslator.model.DictionaryEntry
import com.ntlu.offlinetranslator.model.DownloadStatus
import com.ntlu.offlinetranslator.model.HistoryItem
import com.ntlu.offlinetranslator.model.Language
import com.ntlu.offlinetranslator.model.ModelInstallState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiState(
    val srcLang: Language = Language.VI,
    val tgtLang: Language = Language.KM,
    val inputText: String = "Xin chào! Rất vui được gặp bạn.",
    val outputText: String = "សួស្តី! រីករាយដែលបានជួបអ្នក។",
    val outputSource: String = "dictionary",
    val outputMeta: String = "Sẵn sàng dịch offline",
    val isTranslating: Boolean = false,
    val useDictionaryFirst: Boolean = true,
    val isRecording: Boolean = false,
    val sttHint: String = "",
    val manifestUrl: String = ModelManager.DEFAULT_MANIFEST_URL,
    val models: List<ModelInstallState> = emptyList(),
    val isLoadingManifest: Boolean = false,
    val manifestError: String? = null,
    val totalInstalledMb: Double = 0.0,
    val dictEntries: List<DictionaryEntry> = emptyList(),
    val dictQuery: String = "",
    val history: List<HistoryItem> = emptyList(),
    val toastMessage: String? = null,
    val appVersion: String = BuildConfig.VERSION_NAME,
    val isCheckingUpdate: Boolean = false,
    val updateStatusText: String = "",
    val latestRelease: AppReleaseInfo? = null,
    val isDownloadingApk: Boolean = false,
    val apkDownloadProgress: Float = 0f,
)

class TranslatorViewModel(app: Application) : AndroidViewModel(app) {

    private val db = DictionaryDbHelper(app)
    val modelManager = ModelManager(app)
    private val nllbOnnx = NllbOnnxTranslator(modelManager)
    private val translator = HybridTranslationEngine(db, nllbOnnx)
    private val sherpaTts = SherpaTtsEngine(modelManager)
    private val sherpaStt = SherpaSttEngine(modelManager)
    private val fallbackTts = LocalTtsEngine(app)
    private val recorder = PcmAudioRecorder(app)
    private val updater = AppUpdater(app)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        refreshDictionary()
        refreshHistory()
        refreshStorageInfo()
    }

    fun clearToast() = _state.update { it.copy(toastMessage = null) }

    fun setSourceLang(lang: Language) = _state.update { it.copy(srcLang = lang) }
    fun setTargetLang(lang: Language) = _state.update { it.copy(tgtLang = lang) }
    fun setInputText(text: String) = _state.update { it.copy(inputText = text) }
    fun setUseDictionaryFirst(enabled: Boolean) = _state.update { it.copy(useDictionaryFirst = enabled) }

    fun swapLanguages() {
        _state.update { cur ->
            val newInput = cur.outputText.takeIf { it.isNotBlank() && !it.startsWith("[") } ?: cur.inputText
            cur.copy(
                srcLang = cur.tgtLang,
                tgtLang = cur.srcLang,
                inputText = newInput,
                outputText = "",
                outputMeta = "Đã đảo ngôn ngữ",
            )
        }
    }

    fun clearInput() = _state.update { it.copy(inputText = "", outputText = "", sttHint = "") }

    fun translate() {
        val cur = _state.value
        if (cur.inputText.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(isTranslating = true, outputMeta = "Đang dịch offline...") }
            val result = translator.translate(cur.inputText, cur.srcLang, cur.tgtLang, cur.useDictionaryFirst)
            val meta = if (result.elapsedMs > 0) {
                val msStr = if (result.elapsedMs < 10) "${"%.1f".format(result.elapsedMs)} ms" else "${result.elapsedMs.toInt()} ms"
                "${result.label} · $msStr"
            } else {
                result.label
            }
            _state.update {
                it.copy(
                    isTranslating = false,
                    outputText = result.translatedText,
                    outputSource = result.source,
                    outputMeta = meta,
                )
            }
            if (result.source != "info" && result.translatedText.isNotBlank()) {
                launch(Dispatchers.IO) {
                    db.addHistory(cur.srcLang.code, cur.tgtLang.code, cur.inputText.trim(), result.translatedText, result.source)
                    refreshHistory()
                }
            }
        }
    }

    fun speak(isTarget: Boolean) {
        val cur = _state.value
        val text = if (isTarget) cur.outputText else cur.inputText
        val lang = if (isTarget) cur.tgtLang else cur.srcLang
        if (text.isBlank()) return

        if (sherpaTts.isInstalledFor(lang)) {
            viewModelScope.launch {
                try {
                    sherpaTts.speak(text, lang)
                } catch (e: Exception) {
                    _state.update { it.copy(toastMessage = "Lỗi TTS Sherpa: ${e.message}") }
                }
            }
        } else {
            fallbackTts.speak(text, lang) { err ->
                _state.update { it.copy(toastMessage = err) }
            }
        }
    }

    fun stopSpeaking() {
        sherpaTts.stopPlayback()
        fallbackTts.stop()
    }

    fun toggleRecording() {
        if (recorder.isRecording) {
            val wav = recorder.stopAndSaveWav()
            _state.update { it.copy(isRecording = false, sttHint = "Đang nhận diện giọng nói offline...") }
            if (wav == null) {
                _state.update { it.copy(sttHint = "Không có dữ liệu âm thanh.") }
                return
            }
            val lang = _state.value.srcLang
            viewModelScope.launch {
                try {
                    val (recognized, ms) = sherpaStt.transcribeWav(wav, lang)
                    if (recognized.isNotBlank()) {
                        _state.update {
                            it.copy(
                                inputText = recognized,
                                sttHint = "Nhận diện xong (${"%.0f".format(ms)} ms)",
                            )
                        }
                        translate()
                    } else {
                        _state.update { it.copy(sttHint = "Không nghe rõ giọng nói, hãy thử lại.") }
                    }
                } catch (e: Exception) {
                    _state.update { it.copy(sttHint = e.message ?: "Lỗi STT") }
                }
            }
        } else {
            val ok = recorder.start()
            if (ok) {
                _state.update { it.copy(isRecording = true, sttHint = "Đang thu âm 16kHz... Bấm lại nút Mic để dừng.") }
            } else {
                _state.update { it.copy(toastMessage = "Không mở được micro. Hãy cấp quyền ghi âm.") }
            }
        }
    }

    fun checkAppUpdate() {
        viewModelScope.launch {
            _state.update { it.copy(isCheckingUpdate = true, updateStatusText = "Đang kiểm tra trên GitHub Releases...", latestRelease = null) }
            try {
                val rel = updater.checkLatestRelease()
                if (rel == null) {
                    _state.update {
                        it.copy(
                            isCheckingUpdate = false,
                            updateStatusText = "Chưa có bản phát hành APK nào trên GitHub Releases."
                        )
                    }
                } else if (rel.hasNewerVersion) {
                    _state.update {
                        it.copy(
                            isCheckingUpdate = false,
                            latestRelease = rel,
                            updateStatusText = "Có bản mới ${rel.tagName} (${"%.1f".format(rel.apkSizeMb)} MB)!"
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            isCheckingUpdate = false,
                            latestRelease = rel,
                            updateStatusText = "Bạn đang dùng bản mới nhất (v${BuildConfig.VERSION_NAME})."
                        )
                    }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(isCheckingUpdate = false, updateStatusText = "Lỗi kiểm tra: ${e.message}")
                }
            }
        }
    }

    fun downloadAndInstallUpdate() {
        val rel = _state.value.latestRelease ?: return
        viewModelScope.launch {
            _state.update { it.copy(isDownloadingApk = true, apkDownloadProgress = 0f, updateStatusText = "Đang tải ${rel.apkName}...") }
            try {
                val apkFile = updater.downloadApk(rel) { p ->
                    _state.update { it.copy(apkDownloadProgress = p) }
                }
                _state.update { it.copy(isDownloadingApk = false, apkDownloadProgress = 1f, updateStatusText = "Tải xong! Đang mở trình cài đặt...") }
                updater.launchInstaller(apkFile)
            } catch (e: Exception) {
                _state.update { it.copy(isDownloadingApk = false, updateStatusText = "Lỗi tải APK: ${e.message}") }
            }
        }
    }

    fun loadManifest() {
        viewModelScope.launch {
            _state.update { it.copy(isLoadingManifest = true, manifestError = null) }
            try {
                val pkgs = modelManager.fetchManifest(_state.value.manifestUrl)
                val states = pkgs.map { info ->
                    val installed = modelManager.isInstalled(info.id)
                    ModelInstallState(
                        info = info,
                        status = if (installed) DownloadStatus.INSTALLED else DownloadStatus.NOT_INSTALLED,
                        progress = if (installed) 1f else 0f,
                    )
                }
                _state.update { it.copy(models = states, isLoadingManifest = false) }
                refreshStorageInfo()
            } catch (e: Exception) {
                _state.update { it.copy(isLoadingManifest = false, manifestError = e.message ?: "Lỗi kết nối") }
            }
        }
    }

    fun downloadModel(packageId: String) {
        val target = _state.value.models.firstOrNull { it.info.id == packageId } ?: return
        viewModelScope.launch {
            updateModelState(packageId) { it.copy(status = DownloadStatus.DOWNLOADING, progress = 0f, errorMessage = null) }
            try {
                modelManager.downloadAndInstall(
                    pkg = target.info,
                    onProgress = { p -> updateModelState(packageId) { it.copy(progress = p) } },
                    onStage = { stage ->
                        val st = when (stage) {
                            "verifying" -> DownloadStatus.VERIFYING
                            "extracting" -> DownloadStatus.EXTRACTING
                            else -> DownloadStatus.DOWNLOADING
                        }
                        updateModelState(packageId) { it.copy(status = st) }
                    }
                )
                updateModelState(packageId) { it.copy(status = DownloadStatus.INSTALLED, progress = 1f) }
                refreshStorageInfo()
                _state.update { it.copy(toastMessage = "Đã cài đặt ${target.info.id}") }
            } catch (e: Exception) {
                updateModelState(packageId) {
                    it.copy(status = DownloadStatus.ERROR, errorMessage = e.message ?: "Lỗi tải gói")
                }
            }
        }
    }

    fun deleteModel(packageId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            modelManager.deleteModel(packageId)
            updateModelState(packageId) { it.copy(status = DownloadStatus.NOT_INSTALLED, progress = 0f, errorMessage = null) }
            refreshStorageInfo()
        }
    }

    private fun updateModelState(packageId: String, transform: (ModelInstallState) -> ModelInstallState) {
        _state.update { cur ->
            cur.copy(models = cur.models.map { if (it.info.id == packageId) transform(it) else it })
        }
    }

    fun refreshStorageInfo() {
        viewModelScope.launch(Dispatchers.IO) {
            val mb = modelManager.getTotalInstalledSizeMb()
            _state.update { it.copy(totalInstalledMb = mb) }
        }
    }

    fun searchDictionary(query: String) {
        _state.update { it.copy(dictQuery = query) }
        refreshDictionary(query)
    }

    fun refreshDictionary(query: String = _state.value.dictQuery) {
        viewModelScope.launch(Dispatchers.IO) {
            val list = db.listEntries(query)
            _state.update { it.copy(dictEntries = list) }
        }
    }

    fun addDictionaryEntry(vi: String, en: String, zh: String, km: String) {
        if (vi.isBlank() && en.isBlank() && zh.isBlank() && km.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            db.addEntry(vi, en, zh, km)
            refreshDictionary()
            _state.update { it.copy(toastMessage = "Đã lưu vào Từ điển SQLite") }
        }
    }

    fun deleteDictionaryEntry(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            db.deleteEntry(id)
            refreshDictionary()
        }
    }

    fun refreshHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            val list = db.listHistory()
            _state.update { it.copy(history = list) }
        }
    }

    fun clearHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            db.clearHistory()
            refreshHistory()
        }
    }

    override fun onCleared() {
        super.onCleared()
        sherpaTts.release()
        sherpaStt.release()
        nllbOnnx.release()
        fallbackTts.release()
    }
}
