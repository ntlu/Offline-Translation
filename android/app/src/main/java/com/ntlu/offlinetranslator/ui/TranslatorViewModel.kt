package com.ntlu.offlinetranslator.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ntlu.offlinetranslator.ai.HybridTranslationEngine
import com.ntlu.offlinetranslator.ai.LocalTtsEngine
import com.ntlu.offlinetranslator.ai.ModelManager
import com.ntlu.offlinetranslator.ai.PcmAudioRecorder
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
)

class TranslatorViewModel(app: Application) : AndroidViewModel(app) {

    private val db = DictionaryDbHelper(app)
    val modelManager = ModelManager(app)
    private val translator = HybridTranslationEngine(db, modelManager)
    private val tts = LocalTtsEngine(app)
    private val recorder = PcmAudioRecorder(app)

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
                "${result.label} · ${"%.2f".format(result.elapsedMs)} ms"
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
        tts.speak(text, lang) { err ->
            _state.update { it.copy(toastMessage = err) }
        }
    }

    fun stopSpeaking() = tts.stop()

    fun toggleRecording() {
        if (recorder.isRecording) {
            val wav = recorder.stopAndSaveWav()
            val hasSttVi = modelManager.isInstalled("stt-vi-zipformer")
            val msg = if (wav != null) {
                if (hasSttVi) {
                    "Đã thu ${wav.length() / 1024} KB (16kHz PCM). Gói Zipformer đã sẵn sàng để gắn Sherpa-ONNX AAR."
                } else {
                    "Đã thu ${wav.length() / 1024} KB. Hãy vào tab Models tải 'stt-vi-zipformer' để nhận diện offline."
                }
            } else {
                "Không có dữ liệu âm thanh."
            }
            _state.update { it.copy(isRecording = false, sttHint = msg) }
        } else {
            val ok = recorder.start()
            if (ok) {
                _state.update { it.copy(isRecording = true, sttHint = "Đang thu âm 16kHz... Bấm lại nút Mic để dừng.") }
            } else {
                _state.update { it.copy(toastMessage = "Không mở được micro. Hãy cấp quyền ghi âm.") }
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
        tts.release()
    }
}
