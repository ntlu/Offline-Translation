package com.ntlu.offlinetranslator.ai

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.ntlu.offlinetranslator.model.Language
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * STT offline chạy thật bằng Sherpa-ONNX AAR:
 * - Tiếng Việt (VI): dùng Zipformer VI 30M (6000h, 33MB, cực nhanh & chuẩn dấu thanh).
 * - Tiếng Anh / Trung (EN / ZH): dùng Whisper Base INT8.
 */
class SherpaSttEngine(private val modelManager: ModelManager) {
    private var currentKey: String? = null
    private var recognizer: OfflineRecognizer? = null

    suspend fun transcribeWav(wavFile: File, language: Language): Pair<String, Double> =
        withContext(Dispatchers.IO) {
            val useZipformer = (language == Language.VI && modelManager.isInstalled("stt-vi-zipformer"))
            val pkgId = if (useZipformer) "stt-vi-zipformer" else "stt-en-zh-whisper-base"
            if (!modelManager.isInstalled(pkgId)) {
                throw IllegalStateException("Chưa tải gói STT '$pkgId'. Hãy vào tab Models để tải về.")
            }

            val key = "$pkgId:${language.code}"
            if (currentKey != key || recognizer == null) {
                release()
                val dir = modelManager.getModelDir(pkgId)
                val modelConfig = if (useZipformer) {
                    OfflineModelConfig(
                        transducer = OfflineTransducerModelConfig(
                            encoder = File(dir, "encoder.int8.onnx").absolutePath,
                            decoder = File(dir, "decoder.onnx").absolutePath,
                            joiner = File(dir, "joiner.int8.onnx").absolutePath,
                        ),
                        tokens = File(dir, "tokens.txt").absolutePath,
                        numThreads = 4,
                        provider = "cpu",
                    )
                } else {
                    OfflineModelConfig(
                        whisper = OfflineWhisperModelConfig(
                            encoder = File(dir, "base-encoder.int8.onnx").absolutePath,
                            decoder = File(dir, "base-decoder.int8.onnx").absolutePath,
                            language = language.code,
                            task = "transcribe",
                            tailPaddings = 1000,
                        ),
                        tokens = File(dir, "base-tokens.txt").absolutePath,
                        numThreads = 4,
                        provider = "cpu",
                    )
                }
                recognizer = OfflineRecognizer(
                    assetManager = null,
                    config = OfflineRecognizerConfig(modelConfig = modelConfig)
                )
                currentKey = key
            }

            val samples = readPcm16WavAsFloats(wavFile, padSilence = !useZipformer)
            val t0 = System.nanoTime()
            val rec = recognizer!!
            val stream = rec.createStream()
            stream.acceptWaveform(samples, 16000)
            rec.decode(stream)
            var text = rec.getResult(stream).text.trim()
            stream.release()
            val ms = (System.nanoTime() - t0) / 1_000_000.0

            // Zipformer VI trả chữ IN HOA -> chuẩn hóa viết hoa chữ cái đầu
            if (useZipformer && text.isNotEmpty() && text == text.uppercase()) {
                text = text.lowercase().replaceFirstChar { it.uppercase() }
            }
            text to ms
        }

    private fun readPcm16WavAsFloats(wavFile: File, padSilence: Boolean): FloatArray {
        val bytes = wavFile.readBytes()
        val dataOffset = if (bytes.size > 44) 44 else 0
        val count = (bytes.size - dataOffset) / 2
        val leadPad = if (padSilence) 3200 else 0 // 0.2s
        val tailPad = if (padSilence) 8000 else 0 // 0.5s
        val out = FloatArray(leadPad + count + tailPad)
        val bb = ByteBuffer.wrap(bytes, dataOffset, count * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until count) {
            out[leadPad + i] = bb.short / 32768.0f
        }
        return out
    }

    fun release() {
        recognizer?.release()
        recognizer = null
        currentKey = null
    }
}

/**
 * TTS offline chạy thật bằng Sherpa-ONNX AAR (Piper VI/EN/ZH + Meta MMS Khmer),
 * phát trực tiếp qua Android AudioTrack (không cần lưu file tạm).
 */
class SherpaTtsEngine(private val modelManager: ModelManager) {
    private var currentLang: Language? = null
    private var tts: OfflineTts? = null
    private var audioTrack: AudioTrack? = null

    fun isInstalledFor(language: Language): Boolean = modelManager.isInstalled("tts-${language.code}")

    suspend fun speak(text: String, language: Language): Double = withContext(Dispatchers.IO) {
        val pkgId = "tts-${language.code}"
        if (!modelManager.isInstalled(pkgId)) {
            throw IllegalStateException("Chưa cài gói TTS '$pkgId'")
        }

        if (currentLang != language || tts == null) {
            releaseEngine()
            val dir = modelManager.getModelDir(pkgId)
            val modelDir = if (language == Language.KM && File(dir, "khm/model.onnx").exists()) {
                File(dir, "khm")
            } else {
                dir
            }
            val onnxFile = modelDir.listFiles()?.firstOrNull { it.name.endsWith(".onnx") }
                ?: throw IllegalStateException("Không tìm thấy file .onnx trong $pkgId")
            val tokensFile = File(modelDir, "tokens.txt")
            val espeakDir = File(modelDir, "espeak-ng-data")

            val vitsConfig = OfflineTtsVitsModelConfig(
                model = onnxFile.absolutePath,
                tokens = tokensFile.absolutePath,
                dataDir = if (espeakDir.exists()) espeakDir.absolutePath else "",
            )
            val config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = vitsConfig,
                    numThreads = 4,
                    provider = "cpu",
                )
            )
            tts = OfflineTts(assetManager = null, config = config)
            currentLang = language
        }

        val t0 = System.nanoTime()
        val audio = tts!!.generate(text = text, sid = 0, speed = 1.0f)
        val ms = (System.nanoTime() - t0) / 1_000_000.0
        if (audio.samples.isEmpty()) {
            throw IllegalStateException("Không tổng hợp được giọng đọc cho ngôn ngữ ${language.code}")
        }
        playPcmFloat(audio.samples, audio.sampleRate)
        ms
    }

    private fun playPcmFloat(samples: FloatArray, sampleRate: Int) {
        stopPlayback()
        val pcm16 = ShortArray(samples.size) { i ->
            (samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufSize = maxOf(minBuf, pcm16.size * 2)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufSize)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        audioTrack = track
        track.write(pcm16, 0, pcm16.size)
        track.play()
    }

    fun stopPlayback() {
        audioTrack?.apply {
            try { stop() } catch (_: Exception) {}
            release()
        }
        audioTrack = null
    }

    private fun releaseEngine() {
        tts?.release()
        tts = null
        currentLang = null
    }

    fun release() {
        stopPlayback()
        releaseEngine()
    }
}
