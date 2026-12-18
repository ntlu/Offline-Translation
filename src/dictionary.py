#!/usr/bin/env python3
"""
Module Từ điển & Phrasebook Offline dùng SQLite.
Tra cứu siêu nhanh (<1 ms) cho từ đơn, câu chào hỏi thông dụng và thuật ngữ chuyên ngành
trước khi đẩy qua AI model (giải quyết lỗi dịch câu ngắn của NLLB-200 / M2M100).
"""

import re
import sqlite3
import time
from pathlib import Path
from typing import Dict, List, Optional, Tuple

ROOT_DIR = Path(__file__).resolve().parent.parent
DB_PATH = ROOT_DIR / "data" / "dictionary.db"

VALID_LANGS = ("vi", "en", "zh", "km")

# Bộ cụm câu giao tiếp & nhà máy chuẩn hóa ban đầu (VI / EN / ZH / KM)
SEED_PHRASES = [
    # Chào hỏi & giao tiếp cơ bản
    ("Xin chào", "Hello", "你好", "សួស្តី", "Giao tiếp"),
    ("Chào buổi sáng", "Good morning", "早上好", "អរុណសួស្តី", "Giao tiếp"),
    ("Chào buổi chiều", "Good afternoon", "下午好", "ទិវាសួស្តី", "Giao tiếp"),
    ("Chào buổi tối", "Good evening", "晚上好", "សាយ័ណ្ហសួស្តី", "Giao tiếp"),
    ("Tạm biệt", "Goodbye", "再见", "លាហើយ", "Giao tiếp"),
    ("Hẹn gặp lại", "See you again", "再见", "ជួបគ្នាពេលក្រោយ", "Giao tiếp"),
    ("Cảm ơn", "Thank you", "谢谢", "អរគុណ", "Giao tiếp"),
    ("Cảm ơn rất nhiều", "Thank you very much", "非常感谢", "អរគុណច្រើន", "Giao tiếp"),
    ("Không có gì", "You're welcome", "不客气", "មិនអីទេ", "Giao tiếp"),
    ("Xin lỗi", "Sorry", "对不起", "សូមទោស", "Giao tiếp"),
    ("Vâng", "Yes", "是的", "បាទ / ចាស", "Giao tiếp"),
    ("Không", "No", "不是", "ទេ", "Giao tiếp"),
    ("Tốt", "Good", "好", "ល្អ", "Giao tiếp"),
    ("Rất tốt", "Very good", "很好", "ល្អណាស់", "Giao tiếp"),
    ("Bạn khỏe không?", "How are you?", "你好吗？", "តើអ្នកសុខសប្បាយទេ?", "Giao tiếp"),
    ("Hôm nay bạn khỏe không?", "How are you today?", "你今天好吗？", "ថ្ងៃនេះអ្នកសុខសប្បាយទេ?", "Giao tiếp"),
    ("Bạn có thể giúp tôi không?", "Can you help me?", "你能帮我吗？", "តើអ្នកអាចជួយខ្ញុំបានទេ?", "Giao tiếp"),
    ("Tôi khỏe, cảm ơn", "I am fine, thank you", "我很好，谢谢", "ខ្ញុំសុខសប្បាយទេ អរគុណ", "Giao tiếp"),
    ("Rất vui được gặp bạn", "Nice to meet you", "很高兴见到你", "រីករាយដែលបានជួបអ្នក", "Giao tiếp"),
    ("Xin chào! Rất vui được gặp bạn.", "Hello! Nice to meet you.", "你好！很高兴见到你。", "សួស្តី! រីករាយដែលបានជួបអ្នក។", "Giao tiếp"),
    ("Tôi không hiểu", "I don't understand", "我不明白", "ខ្ញុំមិនយល់ទេ", "Giao tiếp"),
    ("Vui lòng nói chậm lại", "Please speak slowly", "请说慢一点", "សូមនិយាយយឺតៗ", "Giao tiếp"),
    ("Đợi một chút", "Wait a moment", "请等一下", "សូមរង់ចាំបន្តិច", "Giao tiếp"),
    ("Mời vào", "Please come in", "请进", "សូមអញ្ជើញចូល", "Giao tiếp"),
    ("Mời ngồi", "Please sit down", "请坐", "សូមអញ្ជើញអង្គុយ", "Giao tiếp"),
    ("Tên bạn là gì?", "What is your name?", "你叫什么名字？", "តើអ្នកឈ្មោះអ្វី?", "Giao tiếp"),
    ("Giúp tôi với", "Help me", "帮帮我", "សូមជួយខ្ញុំផង", "Giao tiếp"),
    # Bảo vệ & Đăng ký khách
    ("Cổng bảo vệ", "Security gate", "保安门岗", "ច្រកសន្តិសុខ", "Bảo vệ"),
    ("Thẻ khách", "Visitor badge", "访客证", "ប័ណ្ណភ្ញៀវ", "Bảo vệ"),
    ("Giấy tờ tùy thân", "ID card", "身份证件", "អត្តសញ្ញាណប័ណ្ណ", "Bảo vệ"),
    ("Vui lòng xuất trình giấy tờ tùy thân", "Please show your ID card", "请出示身份证件", "សូមបង្ហាញអត្តសញ្ញាណប័ណ្ណរបស់អ្នក", "Bảo vệ"),
    ("Vui lòng đăng ký tại cổng bảo vệ", "Please register at the security gate", "请在保安室登记", "សូមចុះឈ្មោះនៅច្រកសន្តិសុខ", "Bảo vệ"),
    ("Vui lòng kiểm tra lại thông tin đăng ký của khách", "Please check the visitor registration information again", "请再次确认访客登记信息", "សូមពិនិត្យមើលព័ត៌មានចុះឈ្មោះភ្ញៀវម្តងទៀត", "Bảo vệ"),
    # Nhà máy & Sản xuất
    ("Nhà máy", "Factory", "工厂", "រោងចក្រ", "Nhà máy"),
    ("Khu vực sản xuất", "Production area", "生产区", "តំបន់ផលិតកម្ម", "Nhà máy"),
    ("Mũ bảo hộ", "Safety helmet", "安全帽", "មួកសុវត្ថិភាព", "Nhà máy"),
    ("Giày bảo hộ", "Safety shoes", "安全鞋", "ស្បែកជើងសុវត្ថិភាព", "Nhà máy"),
    ("Vui lòng đội mũ bảo hộ", "Please wear a safety helmet", "请戴安全帽", "សូមពាក់មួកសុវត្ថិភាព", "Nhà máy"),
    ("Cấm hút thuốc", "No smoking", "禁止吸烟", "ហាមជក់បារី", "Nhà máy"),
    ("Cấm chụp ảnh", "No photography", "禁止拍照", "ហាមថតរូប", "Nhà máy"),
    ("Nguy hiểm", "Danger", "危险", "គ្រោះថ្នាក់", "Nhà máy"),
    ("Lối thoát hiểm", "Emergency exit", "安全出口", "ច្រកចេញសង្គ្រោះបន្ទាន់", "Nhà máy"),
    ("An toàn lao động", "Occupational safety", "劳动安全", "សុវត្ថិភាពការងារ", "Nhà máy"),
    # Nhân sự & Hành chính
    ("Phòng nhân sự", "Human Resources department", "人事部", "ផ្នែកធនធានមនុស្ស", "Nhân sự"),
    ("Chấm công", "Attendance check-in", "考勤打卡", "កត់ត្រាវត្តមាន", "Nhân sự"),
    ("Tăng ca", "Overtime", "加班", "ធ្វើការបន្ថែមម៉ោង", "Nhân sự"),
    ("Nghỉ phép", "Leave of absence", "请假", "សុំច្បាប់ឈប់សម្រាក", "Nhân sự"),
    ("Giờ nghỉ trưa", "Lunch break", "午休时间", "ម៉ោងសម្រាកថ្ងៃត្រង់", "Nhân sự"),
]


def normalize_text(text: str) -> str:
    """Chuẩn hóa văn bản để khớp từ điển: chữ thường, bỏ dấu câu thừa ở đầu/cuối, gộp khoảng trắng."""
    if not text:
        return ""
    s = text.strip().lower()
    # Bỏ các dấu câu phổ biến (Latin, Trung, Khmer)
    s = re.sub(r"[\s.,!?;:\"'()\[\]«»។៕៖?!。！？，、]+", " ", s)
    # Chuẩn hóa lỗi tách từ phổ biến từ STT tiếng Anh
    s = re.sub(r"\bto day\b", "today", s)
    return s.strip()


class OfflineDictionary:
    def __init__(self, db_path: Path = DB_PATH):
        self.db_path = db_path
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        self._init_db()

    def _connect(self) -> sqlite3.Connection:
        conn = sqlite3.connect(str(self.db_path))
        conn.row_factory = sqlite3.Row
        return conn

    def _init_db(self) -> None:
        with self._connect() as conn:
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS phrases (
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
                """
            )
            for lang in VALID_LANGS:
                conn.execute(f"CREATE INDEX IF NOT EXISTS idx_phrases_{lang}_norm ON phrases({lang}_norm)")

            count = conn.execute("SELECT COUNT(*) FROM phrases").fetchone()[0]
            if count == 0:
                rows = [
                    (vi, en, zh, km, cat, normalize_text(vi), normalize_text(en), normalize_text(zh), normalize_text(km))
                    for vi, en, zh, km, cat in SEED_PHRASES
                ]
                conn.executemany(
                    """
                    INSERT INTO phrases (vi, en, zh, km, category, vi_norm, en_norm, zh_norm, km_norm)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    rows,
                )
                conn.commit()

    def lookup(self, text: str, src_lang: str, tgt_lang: str) -> Optional[Tuple[str, float, str]]:
        """Tra cứu khớp chính xác (sau chuẩn hóa). Trả về (kết_quả, ms, category) hoặc None."""
        if src_lang not in VALID_LANGS or tgt_lang not in VALID_LANGS:
            return None
        norm = normalize_text(text)
        if not norm:
            return None

        t0 = time.perf_counter()
        with self._connect() as conn:
            row = conn.execute(
                f"SELECT {tgt_lang}, category FROM phrases WHERE {src_lang}_norm = ? AND {tgt_lang} != '' LIMIT 1",
                (norm,),
            ).fetchone()
        elapsed_ms = (time.perf_counter() - t0) * 1000
        if row:
            return row[tgt_lang], elapsed_ms, row["category"]
        return None

    def list_entries(self, query: str = "", limit: int = 200) -> List[Dict]:
        q = query.strip().lower()
        with self._connect() as conn:
            if q:
                like = f"%{q}%"
                rows = conn.execute(
                    """
                    SELECT id, vi, en, zh, km, category FROM phrases
                    WHERE lower(vi) LIKE ? OR lower(en) LIKE ? OR lower(zh) LIKE ? OR lower(km) LIKE ? OR lower(category) LIKE ?
                    ORDER BY id DESC LIMIT ?
                    """,
                    (like, like, like, like, like, limit),
                ).fetchall()
            else:
                rows = conn.execute(
                    "SELECT id, vi, en, zh, km, category FROM phrases ORDER BY id DESC LIMIT ?",
                    (limit,),
                ).fetchall()
        return [dict(r) for r in rows]

    def add_entry(self, vi: str, en: str, zh: str, km: str, category: str = "Tùy chỉnh") -> int:
        with self._connect() as conn:
            cur = conn.execute(
                """
                INSERT INTO phrases (vi, en, zh, km, category, vi_norm, en_norm, zh_norm, km_norm)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    vi.strip(), en.strip(), zh.strip(), km.strip(), category.strip() or "Tùy chỉnh",
                    normalize_text(vi), normalize_text(en), normalize_text(zh), normalize_text(km),
                ),
            )
            conn.commit()
            return int(cur.lastrowid)

    def delete_entry(self, entry_id: int) -> bool:
        with self._connect() as conn:
            cur = conn.execute("DELETE FROM phrases WHERE id = ?", (entry_id,))
            conn.commit()
            return cur.rowcount > 0
