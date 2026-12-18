#!/usr/bin/env python3
"""
Module dịch văn bản 100% Offline bằng CTranslate2 INT8.
Hỗ trợ so sánh trực tiếp giữa NLLB-200 (CC-BY-NC) và M2M100 (MIT)
cho 4 ngôn ngữ: vi, en, zh, km.
"""

import json
import time
from pathlib import Path
from typing import Tuple

import ctranslate2
import transformers

ROOT_DIR = Path(__file__).resolve().parent.parent
MODELS_CONFIG_PATH = ROOT_DIR / "models.json"


class OfflineTranslator:
    def __init__(self, model_id: str = "nllb-200-600m-int8", device: str = "cpu", threads: int = 4):
        with open(MODELS_CONFIG_PATH, "r", encoding="utf-8") as f:
            config = json.load(f)["translation"]

        if model_id not in config:
            raise ValueError(f"Model '{model_id}' không có trong models.json. Chọn: {list(config.keys())}")

        self.model_id = model_id
        self.cfg = config[model_id]
        self.model_dir = ROOT_DIR / self.cfg["local_dir"]
        if not (self.model_dir / "model.bin").exists():
            raise FileNotFoundError(
                f"Chưa tải model {model_id}. Hãy chạy: python src/download_models.py --id {model_id}"
            )

        self.lang_codes = self.cfg["lang_codes"]
        t0 = time.perf_counter()
        self.translator = ctranslate2.Translator(
            str(self.model_dir),
            device=device,
            intra_threads=threads,
        )
        if "m2m100" in self.model_id:
            self.tokenizer = transformers.M2M100Tokenizer.from_pretrained(
                str(self.model_dir),
                local_files_only=True,
            )
        else:
            self.tokenizer = transformers.AutoTokenizer.from_pretrained(
                str(self.model_dir),
                local_files_only=True,
            )
        self.load_time_ms = (time.perf_counter() - t0) * 1000

    def translate(self, text: str, src_lang: str, tgt_lang: str, beam_size: int = 4) -> Tuple[str, float]:
        if src_lang not in self.lang_codes or tgt_lang not in self.lang_codes:
            raise ValueError(f"Ngôn ngữ hỗ trợ: {list(self.lang_codes.keys())}")

        src_code = self.lang_codes[src_lang]
        tgt_code = self.lang_codes[tgt_lang]

        t0 = time.perf_counter()
        self.tokenizer.src_lang = src_code
        source_tokens = self.tokenizer.convert_ids_to_tokens(self.tokenizer.encode(text))

        if "m2m100" in self.model_id:
            target_prefix = [self.tokenizer.lang_code_to_token[tgt_code]]
        else:
            target_prefix = [tgt_code]

        results = self.translator.translate_batch(
            [source_tokens],
            target_prefix=[target_prefix],
            beam_size=beam_size,
            max_decoding_length=256,
        )
        output_tokens = results[0].hypotheses[0]
        # Bỏ token ngôn ngữ đích ở đầu
        if output_tokens and output_tokens[0] == target_prefix[0]:
            output_tokens = output_tokens[1:]

        translated = self.tokenizer.decode(
            self.tokenizer.convert_tokens_to_ids(output_tokens),
            skip_special_tokens=True,
        )
        elapsed_ms = (time.perf_counter() - t0) * 1000
        return translated.strip(), elapsed_ms


if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser(description="Dịch văn bản offline")
    parser.add_argument("--model", default="nllb-200-600m-int8", choices=["nllb-200-600m-int8", "m2m100-418m-int8"])
    parser.add_argument("--src", required=True, choices=["vi", "en", "zh", "km"])
    parser.add_argument("--tgt", required=True, choices=["vi", "en", "zh", "km"])
    parser.add_argument("--text", required=True)
    args = parser.parse_args()

    engine = OfflineTranslator(args.model)
    out, ms = engine.translate(args.text, args.src, args.tgt)
    print(f"[{args.model}] ({ms:.0f} ms) {args.src} -> {args.tgt}:\n{out}")
