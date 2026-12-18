#!/usr/bin/env python3
"""
Kịch bản chạy kiểm thử tổng hợp (PoC) 100% Offline:
1. So sánh dịch văn bản VI <-> EN, VI <-> ZH, VI <-> KM giữa NLLB-200 (CC-BY-NC) và M2M100 (MIT).
2. Kiểm thử TTS cho cả 4 ngôn ngữ (VI, EN, ZH, KM) -> lưu file .wav trong outputs/.
3. Kiểm thử STT (Sherpa-ONNX Whisper Base) đọc lại các file .wav vừa tạo.
4. Xuất báo cáo markdown ra outputs/poc_report.md.
"""

import os
from pathlib import Path

from stt import OfflineSTT
from translator import OfflineTranslator
from tts import OfflineTTS

ROOT_DIR = Path(__file__).resolve().parent.parent
OUT_DIR = ROOT_DIR / "outputs"
OUT_DIR.mkdir(parents=True, exist_ok=True)

TEST_SENTENCES_VI = [
    "Xin chào! Rất vui được gặp bạn.",
    "Vui lòng kiểm tra lại thông tin đăng ký của khách.",
    "Bạn có thể cho tôi biết đường đến nhà máy không?",
    "Vui lòng đội mũ bảo hộ trước khi vào khu vực sản xuất.",
]

REVERSE_SAMPLES = {
    "en": "Please check the visitor registration information again.",
    "zh": "请再次确认访客登记信息。",
    "km": "សូមពិនិត្យមើលព័ត៌មានចុះឈ្មោះភ្ញៀវម្តងទៀត។",
}


def dir_size_mb(path: Path) -> float:
    if not path.exists():
        return 0.0
    total = sum(f.stat().st_size for f in path.rglob("*") if f.is_file())
    return total / (1024 * 1024)


def run_translation_benchmark():
    print("\n================ 1. KIỂM THỬ DỊCH VĂN BẢN (OFFLINE) ================")
    models = ["nllb-200-600m-int8", "m2m100-418m-int8"]
    engines = {}
    for m in models:
        try:
            engines[m] = OfflineTranslator(m)
            print(f"Loaded {m} trong {engines[m].load_time_ms:.0f} ms")
        except FileNotFoundError as e:
            print(f"[BỎ QUA] {e}")

    report_lines = ["# Báo cáo kiểm thử PoC Offline Translator\n"]
    report_lines.append("## 1. Dung lượng model thực tế trên đĩa\n")
    pkg_dir = ROOT_DIR / "model-packages"
    for sub in sorted(pkg_dir.glob("*/*")):
        if sub.is_dir():
            report_lines.append(f"- `{sub.relative_to(ROOT_DIR)}`: **{dir_size_mb(sub):.1f} MB**")
    report_lines.append(f"- **Tổng cộng `model-packages/`**: **{dir_size_mb(pkg_dir):.1f} MB**\n")

    report_lines.append("## 2. So sánh dịch thuật: VI → EN / ZH / KM\n")
    sample_outputs = {"vi": TEST_SENTENCES_VI[1]}

    for tgt in ["en", "zh", "km"]:
        print(f"\n--- Chiều VI -> {tgt.upper()} ---")
        report_lines.append(f"### Chiều VI → {tgt.upper()}\n")
        report_lines.append("| Câu gốc (VI) | NLLB-200 (CC-BY-NC) | M2M100 (MIT) |")
        report_lines.append("| :--- | :--- | :--- |")
        for idx, sent in enumerate(TEST_SENTENCES_VI):
            row = {}
            for m, eng in engines.items():
                out, ms = eng.translate(sent, "vi", tgt)
                row[m] = f"{out} *({ms:.0f}ms)*"
                print(f"  [{m}] {out} ({ms:.0f} ms)")
                if idx == 1 and m == "nllb-200-600m-int8":
                    sample_outputs[tgt] = out
            report_lines.append(
                f"| {sent} | {row.get('nllb-200-600m-int8', 'N/A')} | {row.get('m2m100-418m-int8', 'N/A')} |"
            )
        report_lines.append("")

    report_lines.append("## 3. So sánh dịch ngược: EN / ZH / KM → VI\n")
    report_lines.append("| Chiều | Câu gốc | NLLB-200 (CC-BY-NC) | M2M100 (MIT) |")
    report_lines.append("| :--- | :--- | :--- | :--- |")
    for src, text in REVERSE_SAMPLES.items():
        print(f"\n--- Chiều {src.upper()} -> VI ---")
        row = {}
        for m, eng in engines.items():
            out, ms = eng.translate(text, src, "vi")
            row[m] = f"{out} *({ms:.0f}ms)*"
            print(f"  [{m}] {out} ({ms:.0f} ms)")
        report_lines.append(
            f"| {src.upper()} → VI | {text} | {row.get('nllb-200-600m-int8', 'N/A')} | {row.get('m2m100-418m-int8', 'N/A')} |"
        )
    report_lines.append("")
    return report_lines, sample_outputs


def run_tts_and_stt_benchmark(report_lines, sample_texts):
    print("\n================ 2. KIỂM THỬ TTS & STT (OFFLINE) ================")
    report_lines.append("## 4. Kiểm thử TTS → STT (Vòng tròn âm thanh Offline)\n")
    report_lines.append("| Ngôn ngữ | Văn bản đầu vào (TTS) | File WAV | Thời gian TTS | Kết quả STT (Whisper Base) |")
    report_lines.append("| :--- | :--- | :--- | :--- | :--- |")

    for lang in ["vi", "en", "zh", "km"]:
        text = sample_texts.get(lang, REVERSE_SAMPLES.get(lang, ""))
        wav_path = OUT_DIR / f"sample_{lang}.wav"
        try:
            tts = OfflineTTS(lang)
            _, tts_ms, dur = tts.synthesize(text, wav_path)
            print(f"[TTS {lang}] {wav_path.name} ({dur:.2f}s, {tts_ms:.0f} ms)")
        except Exception as e:
            print(f"[TTS {lang} LỖI] {e}")
            report_lines.append(f"| {lang.upper()} | {text} | Lỗi TTS: {e} | - | - |")
            continue

        try:
            stt = OfflineSTT(lang)
            recognized, stt_ms = stt.transcribe(wav_path)
            print(f"[STT {lang}] ({stt_ms:.0f} ms) -> {recognized}")
            report_lines.append(
                f"| {lang.upper()} | {text} | `{wav_path.name}` ({dur:.1f}s) | {tts_ms:.0f} ms | {recognized} *({stt_ms:.0f}ms)* |"
            )
        except Exception as e:
            print(f"[STT {lang} LỖI] {e}")
            report_lines.append(
                f"| {lang.upper()} | {text} | `{wav_path.name}` ({dur:.1f}s) | {tts_ms:.0f} ms | Lỗi STT: {e} |"
            )

    report_path = OUT_DIR / "poc_report.md"
    report_path.write_text("\n".join(report_lines), encoding="utf-8")
    print(f"\n[DONE] Đã xuất báo cáo chi tiết tại: {report_path}")


if __name__ == "__main__":
    # Ép chế độ offline cho huggingface sau khi đã tải model
    os.environ["HF_HUB_OFFLINE"] = "1"
    lines, samples = run_translation_benchmark()
    run_tts_and_stt_benchmark(lines, samples)
