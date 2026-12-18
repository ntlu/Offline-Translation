#!/usr/bin/env python3
"""
Module Speech-to-Text (STT) 100% Offline bằng Sherpa-ONNX.
- Chế độ 'auto' (khuyên dùng):
  + Tiếng Việt (vi): dùng Zipformer VI 30M (6000h, 33MB, ~25ms, chuẩn dấu thanh).
  + Tiếng Anh/Trung (en/zh): dùng Whisper Small INT8.
"""

import json
import time
from pathlib import Path
from typing import Tuple

import numpy as np
import sherpa_onnx
import soundfile as sf

ROOT_DIR = Path(__file__).resolve().parent.parent
MODELS_CONFIG_PATH = ROOT_DIR / "models.json"


class OfflineSTT:
    def __init__(
        self,
        lang: str = "vi",
        model_id: str = "auto",
        num_threads: int = 4,
        use_int8: bool = True,
    ):
        with open(MODELS_CONFIG_PATH, "r", encoding="utf-8") as f:
            stt_cfg = json.load(f)["stt"]

        if model_id == "auto":
            if lang == "vi" and "zipformer-vi-30m" in stt_cfg:
                model_id = "zipformer-vi-30m"
            else:
                model_id = "whisper-small-onnx"

        if model_id not in stt_cfg:
            model_id = "whisper-base-onnx"

        cfg = stt_cfg[model_id]
        model_dir = ROOT_DIR / cfg["local_dir"] / cfg["extracted_folder"]
        if not model_dir.exists():
            # Fallback về whisper-base-onnx nếu model ưu tiên chưa tải
            model_id = "whisper-base-onnx"
            cfg = stt_cfg[model_id]
            model_dir = ROOT_DIR / cfg["local_dir"] / cfg["extracted_folder"]

        self.lang = lang
        self.model_id = model_id
        self.is_zipformer = "zipformer" in model_id

        if self.is_zipformer:
            encoder = model_dir / "encoder.int8.onnx"
            decoder = model_dir / "decoder.onnx"
            joiner = model_dir / "joiner.int8.onnx"
            tokens = model_dir / "tokens.txt"
            if not encoder.exists():
                raise FileNotFoundError(
                    f"Chưa tải model STT '{model_id}'. Hãy chạy: python src/download_models.py --id {model_id}"
                )
            self.recognizer = sherpa_onnx.OfflineRecognizer.from_transducer(
                encoder=str(encoder),
                decoder=str(decoder),
                joiner=str(joiner),
                tokens=str(tokens),
                num_threads=num_threads,
                provider="cpu",
            )
        else:
            prefix = "small" if "small" in model_id else "base"
            suffix = ".int8.onnx" if use_int8 else ".onnx"
            encoder = model_dir / f"{prefix}-encoder{suffix}"
            decoder = model_dir / f"{prefix}-decoder{suffix}"
            tokens = model_dir / f"{prefix}-tokens.txt"
            if not encoder.exists():
                encoder = model_dir / f"{prefix}-encoder.onnx"
                decoder = model_dir / f"{prefix}-decoder.onnx"
            if not encoder.exists():
                raise FileNotFoundError(
                    f"Chưa tải model STT '{model_id}'. Hãy chạy: python src/download_models.py --id {model_id}"
                )
            self.recognizer = sherpa_onnx.OfflineRecognizer.from_whisper(
                encoder=str(encoder),
                decoder=str(decoder),
                tokens=str(tokens),
                language=lang,
                task="transcribe",
                num_threads=num_threads,
                provider="cpu",
                tail_paddings=1000,
            )

    def transcribe(self, wav_path: Path) -> Tuple[str, float]:
        samples, sample_rate = sf.read(str(wav_path), dtype="float32")
        if samples.ndim > 1:
            samples = np.mean(samples, axis=1)

        if not self.is_zipformer:
            # Đệm khoảng lặng cho Whisper tránh cắt chữ cuối
            lead_pad = np.zeros(int(sample_rate * 0.2), dtype=np.float32)
            tail_pad = np.zeros(int(sample_rate * 0.5), dtype=np.float32)
            samples = np.concatenate([lead_pad, samples, tail_pad])

        t0 = time.perf_counter()
        stream = self.recognizer.create_stream()
        stream.accept_waveform(sample_rate, samples)
        self.recognizer.decode_stream(stream)
        text = stream.result.text.strip()
        elapsed_ms = (time.perf_counter() - t0) * 1000

        # Zipformer tiếng Việt trả về ALL CAPS -> chuẩn hóa về chữ thường viết hoa đầu câu
        if self.is_zipformer and text and text.isupper():
            text = text.lower()
            text = text[0].upper() + text[1:]

        return text, elapsed_ms


if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser(description="Nhận diện giọng nói (STT) offline")
    parser.add_argument("--lang", default="vi", choices=["vi", "en", "zh", "km"])
    parser.add_argument("--model", default="auto", choices=["auto", "zipformer-vi-30m", "whisper-small-onnx", "whisper-base-onnx"])
    parser.add_argument("--wav", required=True)
    args = parser.parse_args()

    stt = OfflineSTT(args.lang, model_id=args.model)
    text, ms = stt.transcribe(Path(args.wav))
    print(f"[STT {args.lang} / {stt.model_id}] ({ms:.0f} ms): {text}")
