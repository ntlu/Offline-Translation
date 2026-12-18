#!/usr/bin/env python3
"""
Đóng gói các model trong model-packages/ thành từng file .zip gọn nhẹ (chỉ lấy file INT8 cần cho Android),
tính SHA-256 và xuất ra manifest.json sẵn sàng upload lên GitHub Releases.

Sử dụng:
  python src/package_release.py --repo ntlu/Offline-Translation --tag models-v1
"""

import argparse
import hashlib
import json
import zipfile
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent
PKG_DIR = ROOT_DIR / "model-packages"
OUT_DIR = ROOT_DIR / "release-packages"

PACKAGES = [
    {
        "id": "translation-nllb-int8",
        "filename": "nllb-200-int8.zip",
        "source_dir": "translation/nllb-200-600m-int8",
        "type": "translation",
        "languages": ["vi", "en", "zh", "km"],
        "license": "CC-BY-NC-4.0",
    },
    {
        "id": "stt-vi-zipformer",
        "filename": "stt-vi-zipformer.zip",
        "source_dir": "stt/sherpa-onnx-zipformer-vi-30M-int8-2026-02-09",
        "type": "stt",
        "languages": ["vi"],
        "license": "Apache-2.0 / MIT",
    },
    {
        "id": "stt-en-zh-whisper-base",
        "filename": "stt-en-zh-whisper-base.zip",
        "source_dir": "stt/sherpa-onnx-whisper-base",
        "only_files": ["base-encoder.int8.onnx", "base-decoder.int8.onnx", "base-tokens.txt"],
        "type": "stt",
        "languages": ["en", "zh"],
        "license": "MIT",
    },
    {
        "id": "tts-vi",
        "filename": "tts-vi.zip",
        "source_dir": "tts/vits-piper-vi_VN-vais1000-medium",
        "type": "tts",
        "languages": ["vi"],
        "license": "MIT / CC-BY",
    },
    {
        "id": "tts-en",
        "filename": "tts-en.zip",
        "source_dir": "tts/vits-piper-en_US-lessac-medium",
        "type": "tts",
        "languages": ["en"],
        "license": "MIT",
    },
    {
        "id": "tts-zh",
        "filename": "tts-zh.zip",
        "source_dir": "tts/vits-piper-zh_CN-huayan-medium",
        "type": "tts",
        "languages": ["zh"],
        "license": "MIT",
    },
    {
        "id": "tts-km",
        "filename": "tts-km.zip",
        "source_dir": "tts/mms-khm",
        "type": "tts",
        "languages": ["km"],
        "license": "CC-BY-NC-4.0",
    },
]


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def build_zip(pkg: dict) -> Path | None:
    src_dir = PKG_DIR / pkg["source_dir"]
    if not src_dir.exists():
        print(f"[BỎ QUA] Không tìm thấy {src_dir}")
        return None

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    zip_path = OUT_DIR / pkg["filename"]
    only_files = pkg.get("only_files")

    print(f"Đang đóng gói {pkg['filename']} ...")
    with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as zf:
        if only_files:
            for name in only_files:
                fp = src_dir / name
                if fp.exists():
                    zf.write(fp, arcname=name)
        else:
            for fp in sorted(src_dir.rglob("*")):
                if fp.is_file() and "test_wavs" not in fp.parts:
                    zf.write(fp, arcname=str(fp.relative_to(src_dir)))
    return zip_path


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo", default="ntlu/Offline-Translation")
    parser.add_argument("--tag", default="models-v1")
    args = parser.parse_args()

    manifest = {
        "version": args.tag,
        "base_url": f"https://github.com/{args.repo}/releases/download/{args.tag}",
        "packages": [],
    }

    for pkg in PACKAGES:
        zp = build_zip(pkg)
        if not zp:
            continue
        size_bytes = zp.stat().st_size
        checksum = sha256_file(zp)
        manifest["packages"].append(
            {
                "id": pkg["id"],
                "type": pkg["type"],
                "languages": pkg["languages"],
                "license": pkg["license"],
                "filename": pkg["filename"],
                "url": f"{manifest['base_url']}/{pkg['filename']}",
                "size_bytes": size_bytes,
                "size_mb": round(size_bytes / (1024 * 1024), 1),
                "sha256": checksum,
            }
        )
        print(f"  -> {zp.name}: {size_bytes / (1024*1024):.1f} MB | sha256={checksum[:12]}...")

    manifest_path = OUT_DIR / "manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"\n[DONE] Đã tạo {len(manifest['packages'])} gói và {manifest_path}")
    print(f"Upload toàn bộ file trong {OUT_DIR} lên GitHub Release tag '{args.tag}'.")


if __name__ == "__main__":
    main()
