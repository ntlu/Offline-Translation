package com.ntlu.offlinetranslator.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.ntlu.offlinetranslator.model.Language
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * BPE Tokenizer thuần Kotlin đọc tokenizer.json của NLLB-200 (SentencePiece BPE).
 */
class NllbBpeTokenizer(tokenizerFile: File) {
    private val tokenToId = HashMap<String, Int>(260_000)
    private val idToToken = arrayOfNulls<String>(260_000)
    private val mergeRanks = HashMap<String, Int>(520_000)

    companion object {
        const val EOS_ID = 2
        const val UNK_ID = 3
        private const val SPIECE_UNDERLINE = "\u2581"

        val LANG_TOKEN_MAP = mapOf(
            Language.VI to "vie_Latn",
            Language.EN to "eng_Latn",
            Language.ZH to "zho_Hans",
            Language.KM to "khm_Khmr",
        )
    }

    init {
        val root = JSONObject(tokenizerFile.readText(Charsets.UTF_8))
        val model = root.getJSONObject("model")
        val vocab = model.getJSONObject("vocab")
        val keys = vocab.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val id = vocab.getInt(k)
            tokenToId[k] = id
            if (id in idToToken.indices) idToToken[id] = k
        }
        val added = root.optJSONArray("added_tokens")
        if (added != null) {
            for (i in 0 until added.length()) {
                val obj = added.getJSONObject(i)
                val id = obj.getInt("id")
                val content = obj.getString("content")
                tokenToId[content] = id
                if (id in idToToken.indices) idToToken[id] = content
            }
        }
        val merges = model.optJSONArray("merges")
        if (merges != null) {
            for (i in 0 until merges.length()) {
                mergeRanks[merges.getString(i)] = i
            }
        }
    }

    fun getLangId(language: Language): Int {
        val code = LANG_TOKEN_MAP[language] ?: "eng_Latn"
        return tokenToId[code] ?: throw IllegalStateException("Không tìm thấy mã ngôn ngữ $code")
    }

    fun encode(text: String, srcLang: Language): LongArray {
        val normalized = SPIECE_UNDERLINE + text.trim().replace(Regex("\\s+"), SPIECE_UNDERLINE)
        val pieces = bpe(normalized)
        val ids = ArrayList<Long>(pieces.size + 2)
        ids.add(getLangId(srcLang).toLong())
        for (p in pieces) {
            ids.add((tokenToId[p] ?: UNK_ID).toLong())
        }
        ids.add(EOS_ID.toLong())
        return ids.toLongArray()
    }

    fun decode(ids: List<Int>): String {
        val sb = StringBuilder()
        for (id in ids) {
            if (id <= 3 || id >= 256000) continue
            val tok = idToToken.getOrNull(id) ?: continue
            sb.append(tok)
        }
        return sb.toString().replace(SPIECE_UNDERLINE, " ").trim()
    }

    private fun bpe(word: String): List<String> {
        if (word.isEmpty()) return emptyList()
        val symbols = ArrayList<String>(word.length)
        for (ch in word) symbols.add(ch.toString())

        while (symbols.size > 1) {
            var bestRank = Int.MAX_VALUE
            var bestIdx = -1
            for (i in 0 until symbols.size - 1) {
                val rank = mergeRanks["${symbols[i]} ${symbols[i + 1]}"]
                if (rank != null && rank < bestRank) {
                    bestRank = rank
                    bestIdx = i
                }
            }
            if (bestIdx == -1) break
            symbols[bestIdx] = symbols[bestIdx] + symbols[bestIdx + 1]
            symbols.removeAt(bestIdx + 1)
        }
        return symbols
    }
}

/**
 * Engine dịch NLLB-200 600M INT8 chạy thật 100% offline trên Android bằng ONNX Runtime
 * với gói tối ưu mobile `boat1603/nllb-200-distilled-600M-mobile`.
 */
class NllbOnnxTranslator(private val modelManager: ModelManager) {

    companion object {
        const val PACKAGE_ID = "translation-nllb-onnx-mobile"
        private const val NUM_LAYERS = 12
        private const val NUM_HEADS = 16
        private const val HEAD_DIM = 64
        private const val MAX_NEW_TOKENS = 160
    }

    private var env: OrtEnvironment? = null
    private var encoderSession: OrtSession? = null
    private var decoderSession: OrtSession? = null
    private var tokenizer: NllbBpeTokenizer? = null

    fun isInstalled(): Boolean = modelManager.isInstalled(PACKAGE_ID)

    @Synchronized
    private fun ensureLoaded() {
        if (encoderSession != null && decoderSession != null && tokenizer != null) return
        val dir = modelManager.getModelDir(PACKAGE_ID)
        val encFile = File(dir, "encoder.onnx")
        val decFile = File(dir, "decoder.onnx")
        val tokFile = File(dir, "tokenizer.json")
        if (!encFile.exists() || !decFile.exists() || !tokFile.exists()) {
            throw IllegalStateException("Thiếu file trong gói $PACKAGE_ID. Hãy tải lại trong tab Models.")
        }

        val ortEnv = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
        }
        tokenizer = NllbBpeTokenizer(tokFile)
        encoderSession = ortEnv.createSession(encFile.absolutePath, opts)
        decoderSession = ortEnv.createSession(decFile.absolutePath, opts)
        env = ortEnv
    }

    suspend fun translate(text: String, src: Language, tgt: Language): Pair<String, Double> =
        withContext(Dispatchers.IO) {
            ensureLoaded()
            val t0 = System.nanoTime()
            val ortEnv = env!!
            val enc = encoderSession!!
            val dec = decoderSession!!
            val tok = tokenizer!!

            val inputIds = tok.encode(text, src)
            val seqLen = inputIds.size.toLong()
            val attnMask = LongArray(inputIds.size) { 1L }

            val inputIdsTensor = OnnxTensor.createTensor(ortEnv, LongBuffer.wrap(inputIds), longArrayOf(1L, seqLen))
            val attnMaskTensor = OnnxTensor.createTensor(ortEnv, LongBuffer.wrap(attnMask), longArrayOf(1L, seqLen))

            val encOutputs = enc.run(
                mapOf(
                    "input_ids" to inputIdsTensor,
                    "attention_mask" to attnMaskTensor,
                )
            )
            val encoderHiddenTensor = encOutputs.get("last_hidden_state").get() as OnnxTensor

            val generatedIds = ArrayList<Int>()
            val tgtLangId = tok.getLangId(tgt).toLong()

            // Khởi tạo past_key_values rỗng [1, 16, 0, 64] cho bước đầu tiên
            val emptyPastShape = longArrayOf(1L, NUM_HEADS.toLong(), 0L, HEAD_DIM.toLong())
            val emptyKvTensors = ArrayList<OnnxTensor>()
            val pastDecoderK = arrayOfNulls<OnnxTensor>(NUM_LAYERS)
            val pastDecoderV = arrayOfNulls<OnnxTensor>(NUM_LAYERS)
            val pastEncoderK = arrayOfNulls<OnnxTensor>(NUM_LAYERS)
            val pastEncoderV = arrayOfNulls<OnnxTensor>(NUM_LAYERS)

            fun makeEmptyTensor(): OnnxTensor {
                val t = OnnxTensor.createTensor(ortEnv, FloatBuffer.allocate(0), emptyPastShape)
                emptyKvTensors.add(t)
                return t
            }

            for (i in 0 until NUM_LAYERS) {
                pastDecoderK[i] = makeEmptyTensor()
                pastDecoderV[i] = makeEmptyTensor()
                pastEncoderK[i] = makeEmptyTensor()
                pastEncoderV[i] = makeEmptyTensor()
            }

            var currentInputIds = longArrayOf(NllbBpeTokenizer.EOS_ID.toLong(), tgtLangId)
            var previousResultToClose: OrtSession.Result? = null
            var step0ResultToKeep: OrtSession.Result? = null

            try {
                for (step in 0 until MAX_NEW_TOKENS) {
                    val useCache = step > 0
                    val decInTensor = OnnxTensor.createTensor(
                        ortEnv,
                        LongBuffer.wrap(currentInputIds),
                        longArrayOf(1L, currentInputIds.size.toLong())
                    )
                    val useCacheTensor = OnnxTensor.createTensor(ortEnv, booleanArrayOf(useCache))

                    val feeds = HashMap<String, OnnxTensor>(4 + NUM_LAYERS * 4)
                    feeds["input_ids"] = decInTensor
                    feeds["encoder_hidden_states"] = encoderHiddenTensor
                    feeds["encoder_attention_mask"] = attnMaskTensor
                    feeds["use_cache_branch"] = useCacheTensor
                    for (i in 0 until NUM_LAYERS) {
                        feeds["past_key_values.$i.decoder.key"] = pastDecoderK[i]!!
                        feeds["past_key_values.$i.decoder.value"] = pastDecoderV[i]!!
                        feeds["past_key_values.$i.encoder.key"] = pastEncoderK[i]!!
                        feeds["past_key_values.$i.encoder.value"] = pastEncoderV[i]!!
                    }

                    val decResult = dec.run(feeds)
                    decInTensor.close()
                    useCacheTensor.close()

                    // Lấy next_token (int64[1, seq]) từ output đầu tiên
                    val nextTokVal = decResult.get("next_token").get().value
                    val nextTokenId: Int = when (nextTokVal) {
                        is Array<*> -> {
                            val row = nextTokVal[0] as LongArray
                            row[row.size - 1].toInt()
                        }
                        is LongArray -> nextTokVal[nextTokVal.size - 1].toInt()
                        else -> NllbBpeTokenizer.EOS_ID
                    }

                    if (nextTokenId == NllbBpeTokenizer.EOS_ID) {
                        decResult.close()
                        break
                    }
                    generatedIds.add(nextTokenId)
                    currentInputIds = longArrayOf(nextTokenId.toLong())

                    // Cập nhật KV cache cho bước tiếp theo
                    for (i in 0 until NUM_LAYERS) {
                        pastDecoderK[i] = decResult.get("present.$i.decoder.key").get() as OnnxTensor
                        pastDecoderV[i] = decResult.get("present.$i.decoder.value").get() as OnnxTensor
                        if (step == 0) {
                            pastEncoderK[i] = decResult.get("present.$i.encoder.key").get() as OnnxTensor
                            pastEncoderV[i] = decResult.get("present.$i.encoder.value").get() as OnnxTensor
                        }
                    }

                    // Đóng kết quả decoder cũ để không rò rỉ RAM (giữ step0ResultToKeep vì chứa encoder KV cache)
                    if (step == 0) {
                        step0ResultToKeep = decResult
                    } else {
                        previousResultToClose?.close()
                        previousResultToClose = decResult
                    }
                }
            } finally {
                previousResultToClose?.close()
                step0ResultToKeep?.close()
                emptyKvTensors.forEach { it.close() }
                encOutputs.close()
                inputIdsTensor.close()
                attnMaskTensor.close()
            }

            val translated = tok.decode(generatedIds)
            val ms = (System.nanoTime() - t0) / 1_000_000.0
            translated to ms
        }

    @Synchronized
    fun release() {
        encoderSession?.close()
        decoderSession?.close()
        encoderSession = null
        decoderSession = null
        tokenizer = null
    }
}
