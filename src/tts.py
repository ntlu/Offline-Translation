#!/usr/bin/env python3
"""
Module Text-to-Speech (TTS) 100% Offline bằng Sherpa-ONNX.
Hỗ trợ 4 ngôn ngữ: vi (Piper), en (Piper), zh (Piper), km (Meta MMS-TTS ONNX).
"""

import json
import time
from pathlib import Path
from typing import Tuple

import sherpa_onnx
import soundfile as sf

ROOT_DIR = Path(__file__).resolve().parent.parent
MODELS_CONFIG_PATH = ROOT_DIR / "models.json"

LANG_TO_MODEL_ID = {
    "vi": "piper-vi",
    "en": "piper-en",
    "zh": "piper-zh",
    "km": "mms-khm",
}


class OfflineTTS:
    def __init__(self, lang: str, num_threads: int = 4):
        if lang not in LANG_TO_MODEL_ID:
            raise ValueError(f"Ngôn ngữ TTS hỗ trợ: {list(LANG_TO_MODEL_ID.keys())}")

        with open(MODELS_CONFIG_PATH, "r", encoding="utf-8") as f:
            config = json.load(f)["tts"]

        self.lang = lang
        self.model_id = LANG_TO_MODEL_ID[lang]
        self.cfg = config[self.model_id]

        model_dir = ROOT_DIR / self.cfg["local_dir"] / self.cfg["extracted_folder"]
        model_path = model_dir / self.cfg["model_file"]
        tokens_path = model_dir / "tokens.txt"
        data_dir = model_dir / "espeak-ng-data"

        if not model_path.exists():
            raise FileNotFoundError(
                f"Chưa tải model TTS '{self.model_id}'. Hãy chạy: python src/download_models.py --id {self.model_id}"
            )

        vits_config = sherpa_onnx.OfflineTtsVitsModelConfig(
            model=str(model_path),
            tokens=str(tokens_path),
            data_dir=str(data_dir) if data_dir.exists() else "",
        )
        tts_config = sherpa_onnx.OfflineTtsConfig(
            model=sherpa_onnx.OfflineTtsModelConfig(
                vits=vits_config,
                num_threads=num_threads,
                provider="cpu",
            )
        )
        if not tts_config.validate():
            raise RuntimeError(f"Cấu hình Sherpa-ONNX TTS không hợp lệ cho {self.model_id}")

        self.tts = sherpa_onnx.OfflineTts(tts_config)

    def synthesize(self, text: str, output_wav: Path, speed: float = 1.0) -> Tuple[Path, float, float]:
        t0 = time.perf_counter()
        audio = self.tts.generate(text, sid=0, speed=speed)
        elapsed_ms = (time.perf_counter() - t0) * 1000

        if not audio.samples:
            raise RuntimeError(f"Không tạo được audio cho văn bản ({self.lang}): {text}")

        output_wav.parent.mkdir(parents=True, exist_ok=True)
        sf.write(str(output_wav), audio.samples, samplerate=audio.sample_rate, subtype="PCM_16")
        duration_sec = len(audio.samples) / float(audio.sample_rate)
        return output_wav, elapsed_ms, duration_sec


if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser(description="Tổng hợp giọng nói (TTS) offline")
    parser.add_argument("--lang", required=True, choices=["vi", "en", "zh", "km"])
    parser.add_argument("--text", required=True)
    parser.add_argument("--out", default="outputs/tts_test.wav")
    args = parser.parse_args()

    tts = OfflineTTS(args.lang)
    path, ms, dur = tts.synthesize(args.text, ROOT_DIR / args.out)
    print(f"[TTS {args.lang}] Tạo xong {path} (audio {dur:.2f}s trong {ms:.0f} ms)")
