# Offline Translation PoC (VI ↔ EN / ZH / KM)

Ứng dụng kiểm thử (PoC) dịch thuật **100% Offline** hỗ trợ **4 ngôn ngữ** (`Tiếng Việt`, `English`, `中文`, `ភាសាខ្មែរ`) gồm:
- **Text Translation (Hybrid):** Kết hợp **Từ điển SQLite** (tức thì `<1 ms`, chuẩn câu ngắn & thuật ngữ) + **AI Offline** (`NLLB-200 600M INT8` / `M2M100 418M INT8` qua `CTranslate2`).
- **Speech-to-Text (STT):**
  - Tiếng Việt: `Sherpa-ONNX Zipformer VI 30M` (6.000 giờ, 33 MB, ~25 ms).
  - Tiếng Anh / Trung: `Sherpa-ONNX Whisper Small / Base INT8`.
- **Text-to-Speech (TTS):** `Sherpa-ONNX` (`Piper` cho VI/EN/ZH + `Meta MMS-TTS` cho Khmer).
- **Web UI Mobile Dark Theme:** Giao diện kiểm thử trực tiếp trên trình duyệt (`src/web_ui.py`), không cần cài thêm framework web.

## Cấu trúc thư mục

- `models.json`: Danh mục toàn bộ model (nguồn tải, mã ngôn ngữ, giấy phép).
- `src/download_models.py`: Tự động tải các model offline vào `model-packages/`.
- `src/dictionary.py`: Từ điển & Phrasebook SQLite offline (`data/dictionary.db`).
- `src/translator.py`: Engine dịch offline (`CTranslate2 INT8`).
- `src/stt.py`: Engine nhận diện giọng nói offline (`Sherpa-ONNX`).
- `src/tts.py`: Engine đọc văn bản offline (`Sherpa-ONNX`).
- `src/web_ui.py`: Giao diện Web UI kiểm thử (Mobile Dark Theme).
- `src/run_poc.py`: Kịch bản benchmark toàn bộ 6 chiều dịch + TTS/STT.
- `src/package_release.py`: Nén các model trong `model-packages/` thành từng gói `.zip` + tạo `manifest.json` (SHA-256) sẵn sàng upload lên GitHub Releases.

## Cài đặt & chạy thử trên PC

```bash
# 1. Tạo môi trường ảo và cài thư viện
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt

# 2. Tải toàn bộ model offline (chỉ cần mạng lần đầu)
python src/download_models.py --id nllb-200-600m-int8 zipformer-vi-30m whisper-base-onnx piper-vi piper-en piper-zh mms-khm

# 3. Mở giao diện Web UI kiểm thử (100% Offline)
python src/web_ui.py --port 8765
# Truy cập: http://127.0.0.1:8765
```

## Đóng gói model để upload lên GitHub Releases

Các file model nặng không nằm trong Git commit (đã loại trừ trong `.gitignore`). Để nén thành từng gói `.zip` và tạo `manifest.json` upload lên mục **Releases** của repo này:

```bash
python src/package_release.py --repo ntlu/Offline-Translation --tag models-v1
```
