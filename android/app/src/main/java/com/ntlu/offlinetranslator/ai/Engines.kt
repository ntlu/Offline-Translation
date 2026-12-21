package com.ntlu.offlinetranslator.ai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.speech.tts.TextToSpeech
import com.ntlu.offlinetranslator.data.DictionaryDbHelper
import com.ntlu.offlinetranslator.model.Language
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

data class TranslationOutput(
    val translatedText: String,
    val source: String, // "dictionary" | "ai" | "info"
    val label: String,
    val elapsedMs: Double,
)

interface TranslationEngine {
    suspend fun translate(text: String, src: Language, tgt: Language, useDictionary: Boolean): TranslationOutput
}

/**
 * Kiến trúc Hybrid v1.1.1:
 * 1) Tra Từ điển SQLite offline trước cho cả đoạn hoặc từng câu (<1 ms).
 * 2) Tách đoạn nhiều câu theo dấu (. ! ? ។ \n) để không bị sót vế.
 * 3) Với cặp VI <-> KM chưa có trong từ điển, tự động dịch bắc cầu qua tiếng Anh (VI -> EN -> KM / KM -> EN -> VI)
 *    bằng cùng 1 model NLLB-200 ONNX giúp tăng độ chính xác rõ rệt mà không tốn thêm dung lượng.
 */
class HybridTranslationEngine(
    private val dictionary: DictionaryDbHelper,
    private val nllbOnnx: NllbOnnxTranslator,
) : TranslationEngine {

    private val sentenceSplitRegex = Regex("(?<=[.!?。！？។\\n])\\s+")

    override suspend fun translate(
        text: String,
        src: Language,
        tgt: Language,
        useDictionary: Boolean,
    ): TranslationOutput = withContext(Dispatchers.IO) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) {
            return@withContext TranslationOutput("", "info", "", 0.0)
        }
        if (src == tgt) {
            return@withContext TranslationOutput(cleaned, "info", "Cùng ngôn ngữ", 0.0)
        }

        // 1. Thử khớp toàn bộ đoạn trong Từ điển SQLite trước
        if (useDictionary) {
            val hit = dictionary.lookup(cleaned, src.code, tgt.code)
            if (hit != null) {
                return@withContext TranslationOutput(
                    translatedText = hit.translated,
                    source = "dictionary",
                    label = "SQLite (${hit.category})",
                    elapsedMs = hit.elapsedMs,
                )
            }
        }

        if (!nllbOnnx.isInstalled()) {
            return@withContext TranslationOutput(
                translatedText = "[Chưa tải gói AI NLLB-200 Mobile]\nVào tab Models → tải 'translation-nllb-onnx-mobile' (627 MB) để dịch câu tự do 100% offline.",
                source = "info",
                label = "Cần tải model AI",
                elapsedMs = 0.0,
            )
        }

        try {
            val parts = cleaned.split(sentenceSplitRegex).map { it.trim() }.filter { it.isNotEmpty() }
            val usePivotEn = (src == Language.VI && tgt == Language.KM) || (src == Language.KM && tgt == Language.VI)
            val translatedParts = ArrayList<String>(parts.size)
            var totalMs = 0.0
            var usedAi = false

            for (part in parts) {
                if (useDictionary) {
                    val partHit = dictionary.lookup(part, src.code, tgt.code)
                    if (partHit != null) {
                        translatedParts.add(partHit.translated)
                        totalMs += partHit.elapsedMs
                        continue
                    }
                }
                usedAi = true
                if (usePivotEn) {
                    val (enText, ms1) = nllbOnnx.translate(part, src, Language.EN)
                    val (finalText, ms2) = nllbOnnx.translate(enText, Language.EN, tgt)
                    translatedParts.add(finalText)
                    totalMs += (ms1 + ms2)
                } else {
                    val (finalText, ms) = nllbOnnx.translate(part, src, tgt)
                    translatedParts.add(finalText)
                    totalMs += ms
                }
            }

            val joined = translatedParts.joinToString(" ").trim()
            TranslationOutput(
                translatedText = joined,
                source = if (usedAi) "ai" else "dictionary",
                label = when {
                    !usedAi -> "SQLite"
                    usePivotEn -> "NLLB-200 (EN-Pivot)"
                    else -> "NLLB-200 ONNX"
                },
                elapsedMs = totalMs,
            )
        } catch (e: Exception) {
            TranslationOutput(
                translatedText = "[Lỗi dịch AI]: ${e.message}",
                source = "info",
                label = "Lỗi suy luận",
                elapsedMs = 0.0,
            )
        }
    }
}

/**
 * TTS Provider: sử dụng Android TextToSpeech offline mặc định làm fallback chạy ngay,
 * sẵn sàng cắm Sherpa-ONNX TTS (Piper VI/EN/ZH + MMS Khmer) khi gói tts-* được cài.
 */
class LocalTtsEngine(context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = (status == TextToSpeech.SUCCESS)
        }
    }

    fun speak(text: String, language: Language, onError: (String) -> Unit = {}) {
        val engine = tts
        if (!ready || engine == null) {
            onError("TTS chưa sẵn sàng")
            return
        }
        val locale = Locale.forLanguageTag(language.localeTag)
        val res = engine.setLanguage(locale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            onError("Máy chưa cài gói giọng ${language.displayName}. Hãy tải gói TTS trong tab Models (Sherpa-ONNX).")
            return
        }
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "utterance_${System.currentTimeMillis()}")
    }

    fun stop() {
        tts?.stop()
    }

    fun release() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}

/**
 * Ghi âm chuẩn 16kHz Mono PCM 16-bit (định dạng đầu vào trực tiếp cho Zipformer / Whisper / Sherpa-ONNX).
 */
class PcmAudioRecorder(private val context: Context) {
    private var audioRecord: AudioRecord? = null
    @Volatile private var recording = false
    private var recordThread: Thread? = null
    private val pcmBuffer = ByteArrayOutputStream()

    val isRecording: Boolean get() = recording

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return false

        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return false
        }

        pcmBuffer.reset()
        audioRecord = rec
        recording = true
        rec.startRecording()

        recordThread = Thread {
            val buf = ByteArray(minBuf)
            while (recording) {
                val read = rec.read(buf, 0, buf.size)
                if (read > 0) {
                    synchronized(pcmBuffer) { pcmBuffer.write(buf, 0, read) }
                }
            }
        }.apply { start() }
        return true
    }

    fun stopAndSaveWav(): File? {
        recording = false
        try {
            recordThread?.join(500)
        } catch (_: InterruptedException) {}
        audioRecord?.apply {
            try { stop() } catch (_: Exception) {}
            release()
        }
        audioRecord = null

        val pcmData = synchronized(pcmBuffer) { pcmBuffer.toByteArray() }
        if (pcmData.isEmpty()) return null

        val wavFile = File(context.cacheDir, "mic_16k.wav")
        writeWav(wavFile, pcmData, 16000, 1, 16)
        return wavFile
    }

    private fun writeWav(file: File, pcm: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int) {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + pcm.size)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1) // PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * bitsPerSample / 8).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray())
            putInt(pcm.size)
        }
        FileOutputStream(file).use {
            it.write(header.array())
            it.write(pcm)
        }
    }
}
