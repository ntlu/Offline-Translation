#!/usr/bin/env python3
"""
Tải và chuẩn bị các model offline theo cấu hình trong models.json.
Sử dụng:
  python src/download_models.py --list
  python src/download_models.py --group all
  python src/download_models.py --group translation
  python src/download_models.py --id nllb-200-600m-int8 mms-khm
"""

import argparse
import json
import os
import tarfile
import urllib.request
from pathlib import Path
from huggingface_hub import hf_hub_download, snapshot_download

ROOT_DIR = Path(__file__).resolve().parent.parent
MODELS_CONFIG_PATH = ROOT_DIR / "models.json"


def load_config() -> dict:
    with open(MODELS_CONFIG_PATH, "r", encoding="utf-8") as f:
        return json.load(f)


def download_file(url: str, dest: Path) -> None:
    dest.parent.mkdir(parents=True, exist_ok=True)
    print(f"  -> Đang tải {url}")
    urllib.request.urlretrieve(url, dest)


def download_model(model_id: str, cfg: dict) -> None:
    mtype = cfg["type"]
    local_dir = ROOT_DIR / cfg["local_dir"]

    print(f"\n[{model_id}] {cfg['name']}")
    print(f"  License: {cfg.get('license', 'N/A')} | Thương mại: {'Có' if cfg.get('commercial_ok') else 'Không'}")

    if mtype == "huggingface_snapshot":
        if (local_dir / "model.bin").exists():
            print(f"  [OK] Đã tồn tại tại {local_dir}")
            return
        local_dir.mkdir(parents=True, exist_ok=True)
        print(f"  -> Đang tải snapshot HuggingFace: {cfg['repo_id']}")
        snapshot_download(
            repo_id=cfg["repo_id"],
            local_dir=str(local_dir),
        )
        print(f"  [DONE] Đã lưu vào {local_dir}")

    elif mtype == "huggingface_files":
        local_dir.mkdir(parents=True, exist_ok=True)
        for filename in cfg["files"]:
            target = local_dir / filename
            if target.exists():
                print(f"  [OK] Đã tồn tại: {target.relative_to(ROOT_DIR)}")
                continue
            print(f"  -> Đang tải {cfg['repo_id']}/{filename}")
            hf_hub_download(
                repo_id=cfg["repo_id"],
                filename=filename,
                local_dir=str(local_dir),
            )
        print(f"  [DONE] Đã lưu vào {local_dir}")

    elif mtype == "tar_bz2":
        extracted_path = local_dir / cfg["extracted_folder"]
        if extracted_path.exists() and any(extracted_path.iterdir()):
            print(f"  [OK] Đã tồn tại tại {extracted_path}")
            return
        local_dir.mkdir(parents=True, exist_ok=True)
        archive_path = local_dir / f"{cfg['extracted_folder']}.tar.bz2"
        if not archive_path.exists():
            download_file(cfg["url"], archive_path)
        print(f"  -> Đang giải nén {archive_path.name} ...")
        with tarfile.open(archive_path, "r:bz2") as tar:
            tar.extractall(path=local_dir)
        archive_path.unlink(missing_ok=True)
        print(f"  [DONE] Đã giải nén vào {extracted_path}")
    else:
        raise ValueError(f"Không hỗ trợ loại model: {mtype}")


def main():
    parser = argparse.ArgumentParser(description="Quản lý & tải model Offline Translator PoC")
    parser.add_argument("--list", action="store_true", help="Liệt kê tất cả model trong models.json")
    parser.add_argument(
        "--group",
        choices=["all", "translation", "stt", "tts"],
        help="Tải theo nhóm chức năng",
    )
    parser.add_argument("--id", nargs="+", help="Tải theo danh sách model ID cụ thể")
    args = parser.parse_args()

    config = load_config()

    if args.list or (not args.group and not args.id):
        for group, items in config.items():
            print(f"\n=== {group.upper()} ===")
            for mid, cfg in items.items():
                comm = "MIT/Apache (OK thương mại)" if cfg.get("commercial_ok") else "Phi thương mại (NC)"
                print(f"  - {mid:<22} | {cfg['name']} | {comm}")
        return

    targets = []
    if args.group:
        groups = list(config.keys()) if args.group == "all" else [args.group]
        for g in groups:
            for mid, cfg in config[g].items():
                targets.append((mid, cfg))
    if args.id:
        flat = {mid: cfg for items in config.values() for mid, cfg in items.items()}
        for mid in args.id:
            if mid not in flat:
                raise SystemExit(f"Không tìm thấy model ID: {mid}")
            targets.append((mid, flat[mid]))

    for mid, cfg in targets:
        download_model(mid, cfg)


if __name__ == "__main__":
    main()
