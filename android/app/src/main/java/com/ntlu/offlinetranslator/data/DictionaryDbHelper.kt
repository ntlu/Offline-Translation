package com.ntlu.offlinetranslator.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.ntlu.offlinetranslator.model.DictionaryEntry
import com.ntlu.offlinetranslator.model.HistoryItem

data class LookupResult(
    val translated: String,
    val category: String,
    val elapsedMs: Double,
)

class DictionaryDbHelper(context: Context) : SQLiteOpenHelper(context, "offline_translator.db", null, 1) {

    companion object {
        private val PUNCT_REGEX = Regex("[\\s.,!?;:\"'()\\[\\]«»។៕៖?!。！？，、]+")
        private val TODAY_REGEX = Regex("\\bto day\\b")

        fun normalize(text: String): String {
            var s = text.trim().lowercase()
            s = PUNCT_REGEX.replace(s, " ")
            s = TODAY_REGEX.replace(s, "today")
            return s.trim()
        }

        private val SEED_PHRASES = listOf(
            arrayOf("Xin chào", "Hello", "你好", "សួស្តី", "Giao tiếp"),
            arrayOf("Chào buổi sáng", "Good morning", "早上好", "អរុណសួស្តី", "Giao tiếp"),
            arrayOf("Chào buổi chiều", "Good afternoon", "下午好", "ទិវាសួស្តី", "Giao tiếp"),
            arrayOf("Chào buổi tối", "Good evening", "晚上好", "សាយ័ណ្ហសួស្តី", "Giao tiếp"),
            arrayOf("Tạm biệt", "Goodbye", "再见", "លាហើយ", "Giao tiếp"),
            arrayOf("Hẹn gặp lại", "See you again", "再见", "ជួបគ្នាពេលក្រោយ", "Giao tiếp"),
            arrayOf("Cảm ơn", "Thank you", "谢谢", "អរគុណ", "Giao tiếp"),
            arrayOf("Cảm ơn rất nhiều", "Thank you very much", "非常感谢", "អរគុណច្រើន", "Giao tiếp"),
            arrayOf("Không có gì", "You're welcome", "不客气", "មិនអីទេ", "Giao tiếp"),
            arrayOf("Xin lỗi", "Sorry", "对不起", "សូមទោស", "Giao tiếp"),
            arrayOf("Vâng", "Yes", "是的", "បាទ / ចាស", "Giao tiếp"),
            arrayOf("Không", "No", "不是", "ទេ", "Giao tiếp"),
            arrayOf("Tốt", "Good", "好", "ល្អ", "Giao tiếp"),
            arrayOf("Rất tốt", "Very good", "很好", "ល្អណាស់", "Giao tiếp"),
            arrayOf("Bạn khỏe không?", "How are you?", "你好吗？", "តើអ្នកសុខសប្បាយទេ?", "Giao tiếp"),
            arrayOf("Hôm nay bạn khỏe không?", "How are you today?", "你今天好吗？", "ថ្ងៃនេះអ្នកសុខសប្បាយទេ?", "Giao tiếp"),
            arrayOf("Tôi khỏe, cảm ơn", "I am fine, thank you", "我很好，谢谢", "ខ្ញុំសុខសប្បាយទេ អរគុណ", "Giao tiếp"),
            arrayOf("Rất vui được gặp bạn", "Nice to meet you", "很高兴见到你", "រីករាយដែលបានជួបអ្នក", "Giao tiếp"),
            arrayOf("Xin chào! Rất vui được gặp bạn.", "Hello! Nice to meet you.", "你好！很高兴见到你。", "សួស្តី! រីករាយដែលបានជួបអ្នក។", "Giao tiếp"),
            arrayOf("Tôi không hiểu", "I don't understand", "我不明白", "ខ្ញុំមិនយល់ទេ", "Giao tiếp"),
            arrayOf("Vui lòng nói chậm lại", "Please speak slowly", "请说慢一点", "សូមនិយាយយឺតៗ", "Giao tiếp"),
            arrayOf("Đợi một chút", "Wait a moment", "请等一下", "សូមរង់ចាំបន្តិច", "Giao tiếp"),
            arrayOf("Mời vào", "Please come in", "请进", "សូមអញ្ជើញចូល", "Giao tiếp"),
            arrayOf("Mời ngồi", "Please sit down", "请坐", "សូមអញ្ជើញអង្គុយ", "Giao tiếp"),
            arrayOf("Tên bạn là gì?", "What is your name?", "你叫什么名字？", "តើអ្នកឈ្មោះអ្វី?", "Giao tiếp"),
            arrayOf("Giúp tôi với", "Help me", "帮帮我", "សូមជួយខ្ញុំផង", "Giao tiếp"),
            arrayOf("Bạn có thể giúp tôi không?", "Can you help me?", "你能帮我吗？", "តើអ្នកអាចជួយខ្ញុំបានទេ?", "Giao tiếp"),
            arrayOf("Hôm nay là thứ mấy?", "What day is today?", "今天星期几？", "ថ្ងៃនេះជាថ្ងៃអ្វី?", "Giao tiếp"),
            arrayOf("Nhà vệ sinh ở đâu?", "Where is the restroom?", "洗手间在哪里？", "តើបន្ទប់ទឹកនៅឯណា?", "Giao tiếp"),
            arrayOf("Tôi muốn đi vệ sinh", "I want to go to the restroom", "我想去洗手间", "ខ្ញុំចង់ទៅបន្ទប់ទឹក", "Giao tiếp"),
            arrayOf("Cổng bảo vệ", "Security gate", "保安门岗", "ច្រកសន្តិសុខ", "Bảo vệ"),
            arrayOf("Thẻ khách", "Visitor badge", "访客证", "ប័ណ្ណភ្ញៀវ", "Bảo vệ"),
            arrayOf("Giấy tờ tùy thân", "ID card", "身份证件", "អត្តសញ្ញាណប័ណ្ណ", "Bảo vệ"),
            arrayOf("Vui lòng xuất trình giấy tờ tùy thân", "Please show your ID card", "请出示身份证件", "សូមបង្ហាញអត្តសញ្ញាណប័ណ្ណរបស់អ្នក", "Bảo vệ"),
            arrayOf("Vui lòng đăng ký tại cổng bảo vệ", "Please register at the security gate", "请在保安室登记", "សូមចុះឈ្មោះនៅច្រកសន្តិសុខ", "Bảo vệ"),
            arrayOf("Vui lòng kiểm tra lại thông tin đăng ký của khách", "Please check the visitor registration information again", "请再次确认访客登记信息", "សូមពិនិត្យមើលព័ត៌មានចុះឈ្មោះភ្ញៀវម្តងទៀត", "Bảo vệ"),
            arrayOf("Nhà máy", "Factory", "工厂", "រោងចក្រ", "Nhà máy"),
            arrayOf("Khu vực sản xuất", "Production area", "生产区", "តំបន់ផលិតកម្ម", "Nhà máy"),
            arrayOf("Mũ bảo hộ", "Safety helmet", "安全帽", "មួកសុវត្ថិភាព", "Nhà máy"),
            arrayOf("Giày bảo hộ", "Safety shoes", "安全鞋", "ស្បែកជើងសុវត្ថិភាព", "Nhà máy"),
            arrayOf("Vui lòng đội mũ bảo hộ", "Please wear a safety helmet", "请戴安全帽", "សូមពាក់មួកសុវត្ថិភាព", "Nhà máy"),
            arrayOf("Cấm hút thuốc", "No smoking", "禁止吸烟", "ហាមជក់បារី", "Nhà máy"),
            arrayOf("Cấm chụp ảnh", "No photography", "禁止拍照", "ហាមថតរូប", "Nhà máy"),
            arrayOf("Nguy hiểm", "Danger", "危险", "គ្រោះថ្នាក់", "Nhà máy"),
            arrayOf("Lối thoát hiểm", "Emergency exit", "安全出口", "ច្រកចេញសង្គ្រោះបន្ទាន់", "Nhà máy"),
            arrayOf("An toàn lao động", "Occupational safety", "劳动安全", "សុវត្ថិភាពការងារ", "Nhà máy"),
            arrayOf("Phòng nhân sự", "Human Resources department", "人事部", "ផ្នែកធនធានមនុស្ស", "Nhân sự"),
            arrayOf("Chấm công", "Attendance check-in", "考勤打卡", "កត់ត្រាវត្តមាន", "Nhân sự"),
            arrayOf("Tăng ca", "Overtime", "加班", "ធ្វើការបន្ថែមម៉ោង", "Nhân sự"),
            arrayOf("Nghỉ phép", "Leave of absence", "请假", "សុំច្បាប់ឈប់សម្រាក", "Nhân sự"),
            arrayOf("Giờ nghỉ trưa", "Lunch break", "午休时间", "ម៉ោងសម្រាកថ្ងៃត្រង់", "Nhân sự"),
        )
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE phrases (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                vi TEXT NOT NULL DEFAULT '',
                en TEXT NOT NULL DEFAULT '',
                zh TEXT NOT NULL DEFAULT '',
                km TEXT NOT NULL DEFAULT '',
                category TEXT NOT NULL DEFAULT 'Chung',
                vi_norm TEXT NOT NULL DEFAULT '',
                en_norm TEXT NOT NULL DEFAULT '',
                zh_norm TEXT NOT NULL DEFAULT '',
                km_norm TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        listOf("vi", "en", "zh", "km").forEach { lang ->
            db.execSQL("CREATE INDEX idx_phrases_${lang}_norm ON phrases(${lang}_norm)")
        }

        db.execSQL(
            """
            CREATE TABLE history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                src_lang TEXT NOT NULL,
                tgt_lang TEXT NOT NULL,
                source_text TEXT NOT NULL,
                translated_text TEXT NOT NULL,
                source_engine TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.beginTransaction()
        try {
            for (row in SEED_PHRASES) {
                val cv = ContentValues().apply {
                    put("vi", row[0])
                    put("en", row[1])
                    put("zh", row[2])
                    put("km", row[3])
                    put("category", row[4])
                    put("vi_norm", normalize(row[0]))
                    put("en_norm", normalize(row[1]))
                    put("zh_norm", normalize(row[2]))
                    put("km_norm", normalize(row[3]))
                }
                db.insert("phrases", null, cv)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun lookup(text: String, srcLang: String, tgtLang: String): LookupResult? {
        val valid = setOf("vi", "en", "zh", "km")
        if (srcLang !in valid || tgtLang !in valid) return null
        val norm = normalize(text)
        if (norm.isEmpty()) return null

        val t0 = System.nanoTime()
        val cursor = readableDatabase.rawQuery(
            "SELECT $tgtLang, category FROM phrases WHERE ${srcLang}_norm = ? AND $tgtLang != '' LIMIT 1",
            arrayOf(norm)
        )
        cursor.use {
            if (it.moveToFirst()) {
                val ms = (System.nanoTime() - t0) / 1_000_000.0
                return LookupResult(it.getString(0), it.getString(1), ms)
            }
        }
        return null
    }

    fun listEntries(query: String = "", limit: Int = 200): List<DictionaryEntry> {
        val q = query.trim().lowercase()
        val cursor = if (q.isNotEmpty()) {
            val like = "%$q%"
            readableDatabase.rawQuery(
                """
                SELECT id, vi, en, zh, km, category FROM phrases
                WHERE lower(vi) LIKE ? OR lower(en) LIKE ? OR lower(zh) LIKE ? OR lower(km) LIKE ? OR lower(category) LIKE ?
                ORDER BY id DESC LIMIT ?
                """.trimIndent(),
                arrayOf(like, like, like, like, like, limit.toString())
            )
        } else {
            readableDatabase.rawQuery(
                "SELECT id, vi, en, zh, km, category FROM phrases ORDER BY id DESC LIMIT ?",
                arrayOf(limit.toString())
            )
        }
        val results = mutableListOf<DictionaryEntry>()
        cursor.use {
            while (it.moveToNext()) {
                results.add(
                    DictionaryEntry(
                        id = it.getLong(0),
                        vi = it.getString(1),
                        en = it.getString(2),
                        zh = it.getString(3),
                        km = it.getString(4),
                        category = it.getString(5),
                    )
                )
            }
        }
        return results
    }

    fun addEntry(vi: String, en: String, zh: String, km: String, category: String = "Tùy chỉnh"): Long {
        val cv = ContentValues().apply {
            put("vi", vi.trim())
            put("en", en.trim())
            put("zh", zh.trim())
            put("km", km.trim())
            put("category", category.trim().ifEmpty { "Tùy chỉnh" })
            put("vi_norm", normalize(vi))
            put("en_norm", normalize(en))
            put("zh_norm", normalize(zh))
            put("km_norm", normalize(km))
        }
        return writableDatabase.insert("phrases", null, cv)
    }

    fun deleteEntry(id: Long): Boolean {
        return writableDatabase.delete("phrases", "id = ?", arrayOf(id.toString())) > 0
    }

    fun addHistory(srcLang: String, tgtLang: String, sourceText: String, translatedText: String, engine: String) {
        val cv = ContentValues().apply {
            put("src_lang", srcLang)
            put("tgt_lang", tgtLang)
            put("source_text", sourceText)
            put("translated_text", translatedText)
            put("source_engine", engine)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insert("history", null, cv)
    }

    fun listHistory(limit: Int = 50): List<HistoryItem> {
        val cursor = readableDatabase.rawQuery(
            "SELECT id, src_lang, tgt_lang, source_text, translated_text, source_engine, created_at FROM history ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString())
        )
        val list = mutableListOf<HistoryItem>()
        cursor.use {
            while (it.moveToNext()) {
                list.add(
                    HistoryItem(
                        id = it.getLong(0),
                        srcLang = it.getString(1),
                        tgtLang = it.getString(2),
                        sourceText = it.getString(3),
                        translatedText = it.getString(4),
                        sourceEngine = it.getString(5),
                        createdAt = it.getLong(6),
                    )
                )
            }
        }
        return list
    }

    fun clearHistory() {
        writableDatabase.delete("history", null, null)
    }
}
