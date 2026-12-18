#!/usr/bin/env python3
"""
Web UI kiểm thử Offline Translator PoC (100% Offline, không cần cài thêm thư viện).
Giao diện Mobile Dark Theme mô phỏng ứng dụng Android thực tế.
Chạy:
  .venv/bin/python src/web_ui.py --port 8765
Mở trình duyệt: http://localhost:8765
"""

import argparse
import json
import os
import subprocess
import tempfile
import threading
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

os.environ["HF_HUB_OFFLINE"] = "1"

from dictionary import OfflineDictionary
from stt import OfflineSTT
from translator import OfflineTranslator
from tts import OfflineTTS

ROOT_DIR = Path(__file__).resolve().parent.parent
OUT_DIR = ROOT_DIR / "outputs"
OUT_DIR.mkdir(parents=True, exist_ok=True)

_LOCK = threading.Lock()
_DICTIONARY = OfflineDictionary()
_TRANSLATORS: dict[str, OfflineTranslator] = {}
_TTS_ENGINES: dict[str, OfflineTTS] = {}
_STT_ENGINES: dict[str, OfflineSTT] = {}


def get_translator(model_id: str) -> OfflineTranslator:
    with _LOCK:
        if model_id not in _TRANSLATORS:
            _TRANSLATORS[model_id] = OfflineTranslator(model_id)
        return _TRANSLATORS[model_id]


def get_tts(lang: str) -> OfflineTTS:
    with _LOCK:
        if lang not in _TTS_ENGINES:
            _TTS_ENGINES[lang] = OfflineTTS(lang)
        return _TTS_ENGINES[lang]


def get_stt(lang: str, model_id: str = "auto") -> OfflineSTT:
    key = f"{model_id}:{lang}"
    with _LOCK:
        if key not in _STT_ENGINES:
            _STT_ENGINES[key] = OfflineSTT(lang, model_id=model_id)
        return _STT_ENGINES[key]


HTML_PAGE = """<!DOCTYPE html>
<html lang="vi">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>Translator — Offline Translation</title>
  <style>
    :root {
      --bg-page: #050507;
      --bg-shell: #141417;
      --bg-card: #1c1c21;
      --bg-input: #232329;
      --bg-output: #000000;
      --border: #2c2c34;
      --text: #f4f4f5;
      --muted: #a1a1aa;
      --green: #22c55e;
      --green-bg: rgba(34, 197, 94, 0.16);
      --orange: #f59e0b;
      --red: #ef4444;
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      min-height: 100vh;
      background: var(--bg-page);
      color: var(--text);
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
      display: flex;
      justify-content: center;
      padding: 12px 10px;
    }
    .phone-shell {
      width: 100%;
      max-width: 440px;
      background: var(--bg-shell);
      border: 1px solid #26262e;
      border-radius: 22px;
      overflow: hidden;
      display: flex;
      flex-direction: column;
      box-shadow: 0 24px 60px rgba(0, 0, 0, 0.65);
    }

    /* Header */
    .app-header {
      background: linear-gradient(180deg, #16324f 0%, #142840 100%);
      padding: 16px 18px 14px;
      border-bottom: 1px solid rgba(255, 255, 255, 0.06);
    }
    .header-top {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 10px;
    }
    .brand {
      display: flex;
      align-items: center;
      gap: 12px;
    }
    .brand-icon {
      width: 40px;
      height: 40px;
      border-radius: 12px;
      background: rgba(255, 255, 255, 0.12);
      display: flex;
      align-items: center;
      justify-content: center;
      color: #fff;
    }
    .brand-title {
      font-size: 20px;
      font-weight: 700;
      line-height: 1.15;
      color: #fff;
    }
    .brand-sub {
      font-size: 12px;
      color: #b6c7dc;
      margin-top: 2px;
    }
    .offline-pill {
      background: rgba(22, 163, 74, 0.25);
      color: #4ade80;
      border: 1px solid rgba(74, 222, 128, 0.35);
      font-size: 11px;
      font-weight: 700;
      letter-spacing: 0.4px;
      padding: 4px 10px;
      border-radius: 999px;
    }
    .header-desc {
      margin-top: 10px;
      font-size: 12.5px;
      color: #c5d5e8;
    }

    /* Main content */
    .content {
      flex: 1;
      padding: 16px 16px 14px;
      overflow-y: auto;
    }
    .tab-pane { display: none; }
    .tab-pane.active { display: block; }

    .section-title {
      font-size: 15px;
      font-weight: 700;
      margin: 0 0 10px 0;
      color: var(--text);
    }

    /* Language Selector Row with centered swap icon */
    .lang-grid {
      display: grid;
      grid-template-columns: 1fr auto 1fr;
      gap: 8px;
      align-items: end;
      margin-bottom: 14px;
    }
    .lang-col label {
      display: block;
      font-size: 12px;
      color: var(--muted);
      margin-bottom: 6px;
    }
    .lang-select {
      width: 100%;
      background: var(--bg-card);
      color: var(--text);
      border: 1px solid var(--border);
      border-radius: 999px;
      padding: 10px 12px;
      font-size: 13.5px;
      font-weight: 500;
      outline: none;
      cursor: pointer;
    }
    .lang-select:focus { border-color: #52525b; }
    .swap-btn {
      width: 38px;
      height: 38px;
      border-radius: 999px;
      background: #23232b;
      border: 1px solid #383844;
      color: var(--text);
      display: flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      transition: background 0.15s, transform 0.15s;
      margin-bottom: 1px;
    }
    .swap-btn:hover { background: #2f2f3a; }
    .swap-btn:active { transform: rotate(180deg); }

    /* Cards */
    .card {
      background: var(--bg-card);
      border: 1px solid var(--border);
      border-radius: 16px;
      padding: 14px;
      margin-bottom: 12px;
    }
    .card-dark {
      background: #0b0b0e;
      border: 1px solid #24242b;
    }
    .card-head {
      display: flex;
      align-items: center;
      justify-content: space-between;
      margin-bottom: 10px;
    }
    .card-title {
      font-size: 15px;
      font-weight: 700;
      display: flex;
      align-items: center;
      gap: 7px;
    }
    .pill {
      font-size: 11px;
      font-weight: 600;
      padding: 3px 10px;
      border-radius: 999px;
    }
    .pill-gray { background: #2c2c34; color: #d4d4d8; }
    .pill-green { background: var(--green-bg); color: #4ade80; }
    .pill-blue { background: rgba(56, 189, 248, 0.16); color: #7dd3fc; }

    textarea {
      width: 100%;
      min-height: 92px;
      background: var(--bg-input);
      color: var(--text);
      border: 1px solid #33333d;
      border-radius: 12px;
      padding: 12px;
      font-size: 15px;
      line-height: 1.45;
      font-family: inherit;
      resize: vertical;
      outline: none;
    }
    textarea:focus { border-color: #52525b; }
    .output-box {
      width: 100%;
      min-height: 86px;
      background: var(--bg-output);
      color: #ffffff;
      border: 1px solid #222228;
      border-radius: 12px;
      padding: 12px;
      font-size: 16px;
      line-height: 1.5;
      white-space: pre-wrap;
      word-break: break-word;
    }

    .card-foot {
      display: flex;
      align-items: center;
      justify-content: space-between;
      margin-top: 10px;
      gap: 8px;
    }
    .muted-sm { font-size: 12px; color: var(--muted); }
    .icon-action {
      background: transparent;
      border: none;
      color: var(--muted);
      font-size: 13px;
      display: inline-flex;
      align-items: center;
      gap: 5px;
      cursor: pointer;
      padding: 4px 6px;
      border-radius: 8px;
    }
    .icon-action:hover { color: var(--text); background: rgba(255,255,255,0.06); }

    /* Primary DỊCH button */
    .btn-primary-pill {
      width: 100%;
      background: #f4f4f5;
      color: #09090b;
      border: none;
      border-radius: 999px;
      padding: 12px 16px;
      font-size: 14.5px;
      font-weight: 700;
      letter-spacing: 0.3px;
      display: flex;
      align-items: center;
      justify-content: center;
      gap: 8px;
      cursor: pointer;
      margin-bottom: 12px;
      transition: opacity 0.15s;
    }
    .btn-primary-pill:hover { opacity: 0.92; }
    .btn-primary-pill:disabled { opacity: 0.5; cursor: not-allowed; }

    /* Output action buttons */
    .btn-group { display: flex; gap: 8px; }
    .btn-outline-pill {
      background: #18181d;
      color: var(--text);
      border: 1px solid #353540;
      border-radius: 999px;
      padding: 6px 12px;
      font-size: 12.5px;
      font-weight: 600;
      display: inline-flex;
      align-items: center;
      gap: 5px;
      cursor: pointer;
    }
    .btn-outline-pill:hover { background: #26262e; }
    .btn-white-pill {
      background: #f4f4f5;
      color: #09090b;
      border: none;
      border-radius: 999px;
      padding: 6px 13px;
      font-size: 12.5px;
      font-weight: 700;
      display: inline-flex;
      align-items: center;
      gap: 5px;
      cursor: pointer;
    }
    .btn-white-pill:hover { opacity: 0.9; }

    /* Inline Mic button inside Input card */
    .btn-mic-pill {
      background: #23232b;
      color: #f4f4f5;
      border: 1px solid #383844;
      border-radius: 999px;
      padding: 6px 12px;
      font-size: 12.5px;
      font-weight: 600;
      display: inline-flex;
      align-items: center;
      gap: 6px;
      cursor: pointer;
      transition: all 0.15s;
    }
    .btn-mic-pill:hover { background: #2f2f3b; border-color: #52525b; }
    .btn-mic-pill.recording {
      background: rgba(239, 68, 68, 0.22);
      border-color: var(--red);
      color: #fecaca;
      animation: pulse-rec 1.2s infinite;
    }
    @keyframes pulse-rec {
      0%, 100% { box-shadow: 0 0 0 0 rgba(239, 68, 68, 0.45); }
      50% { box-shadow: 0 0 0 6px rgba(239, 68, 68, 0); }
    }
    .stt-hint {
      font-size: 11.5px;
      color: #7dd3fc;
      margin-top: 6px;
      min-height: 0;
    }

    /* Bottom Navigation */
    .bottom-nav {
      display: grid;
      grid-template-columns: repeat(4, 1fr);
      background: #101013;
      border-top: 1px solid #24242c;
      padding: 8px 4px 10px;
    }
    .nav-item {
      background: transparent;
      border: none;
      color: #8b8b96;
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 4px;
      font-size: 11px;
      font-weight: 500;
      cursor: pointer;
      padding: 4px 0;
    }
    .nav-item.active { color: #ffffff; font-weight: 600; }

    /* Secondary tabs styling */
    .field-input {
      width: 100%;
      background: var(--bg-input);
      color: var(--text);
      border: 1px solid var(--border);
      border-radius: 10px;
      padding: 9px 10px;
      font-size: 13.5px;
      margin-bottom: 8px;
      outline: none;
    }
    .dict-item {
      border-bottom: 1px solid #282830;
      padding: 8px 0;
      font-size: 12.5px;
      display: flex;
      justify-content: space-between;
      gap: 8px;
      align-items: flex-start;
    }
    .dict-item:last-child { border-bottom: none; }
    audio { width: 100%; height: 34px; margin-top: 8px; }
    .toast {
      position: fixed;
      bottom: 24px;
      left: 50%;
      transform: translateX(-50%);
      background: #27272a;
      color: #fff;
      padding: 8px 16px;
      border-radius: 999px;
      font-size: 12.5px;
      border: 1px solid #3f3f46;
      opacity: 0;
      pointer-events: none;
      transition: opacity 0.2s;
      z-index: 99;
    }
    .toast.show { opacity: 1; }
  </style>
</head>
<body>
<div class="phone-shell">
  <!-- Header -->
  <div class="app-header">
    <div class="header-top">
      <div class="brand">
        <div class="brand-icon">
          <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
            <path d="m5 8 6 6"/><path d="m4 14 6-6 2-3"/><path d="M2 5h12"/><path d="M7 2h1"/>
            <path d="m22 22-5-10-5 10"/><path d="M14 18h6"/>
          </svg>
        </div>
        <div>
          <div class="brand-title">Translator</div>
          <div class="brand-sub">Offline Translation</div>
        </div>
      </div>
      <span class="offline-pill">OFFLINE</span>
    </div>
    <div class="header-desc">Dịch thuật mọi lúc, mọi nơi – không cần Internet.</div>
  </div>

  <!-- Body -->
  <div class="content">
    <!-- TAB 1: TRANSLATE -->
    <div id="tab-translate" class="tab-pane active">
      <div class="section-title">Ngôn ngữ dịch</div>
      <div class="lang-grid">
        <div class="lang-col">
          <label for="srcLang">Ngôn ngữ nguồn</label>
          <select id="srcLang" class="lang-select">
            <option value="vi" selected>🇻🇳 Tiếng Việt</option>
            <option value="en">🇺🇸 English</option>
            <option value="zh">🇨🇳 中文</option>
            <option value="km">🇰🇭 ភាសាខ្មែរ</option>
          </select>
        </div>
        <button class="swap-btn" onclick="swapLangs()" title="Đảo ngôn ngữ" aria-label="Đảo ngôn ngữ">
          <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
            <path d="m17 2 4 4-4 4"/><path d="M3 11v-1a4 4 0 0 1 4-4h14"/>
            <path d="m7 22-4-4 4-4"/><path d="M21 13v1a4 4 0 0 1-4 4H3"/>
          </svg>
        </button>
        <div class="lang-col">
          <label for="tgtLang">Ngôn ngữ đích</label>
          <select id="tgtLang" class="lang-select">
            <option value="vi">🇻🇳 Tiếng Việt</option>
            <option value="en">🇺🇸 English</option>
            <option value="zh">🇨🇳 中文</option>
            <option value="km" selected>🇰🇭 ភាសាខ្មែរ</option>
          </select>
        </div>
      </div>

      <!-- Input Card -->
      <div class="card">
        <div class="card-head">
          <div class="card-title">Nội dung cần dịch</div>
          <span class="pill pill-gray">Input</span>
        </div>
        <textarea id="srcText" placeholder="Nhập hoặc bấm Mic để nói..." oninput="updateCharCount()">Xin chào! Rất vui được gặp bạn.</textarea>
        <div id="sttStatus" class="stt-hint"></div>
        <div class="card-foot">
          <span id="charCount" class="muted-sm">31 ký tự</span>
          <div style="display:flex; align-items:center; gap:6px">
            <button id="btnRec" class="btn-mic-pill" onclick="toggleRecord()" title="Ghi âm giọng nói thành văn bản">
              <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2"><path d="M12 2a3 3 0 0 0-3 3v7a3 3 0 0 0 6 0V5a3 3 0 0 0-3-3Z"/><path d="M19 10v2a7 7 0 0 1-14 0v-2"/><line x1="12" x2="12" y1="19" y2="22"/></svg>
              <span id="micLabel">Mic</span>
            </button>
            <button class="icon-action" onclick="doTTS('src')" title="Đọc văn bản gốc">
              <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/></svg>
              Đọc
            </button>
            <button class="icon-action" onclick="clearInput()">
              <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polyline points="3 6 5 6 21 6"/><path d="M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6"/><path d="M10 11v6"/><path d="M14 11v6"/></svg>
              Xóa
            </button>
          </div>
        </div>
      </div>

      <!-- Primary Translate Button -->
      <button id="btnTranslate" class="btn-primary-pill" onclick="doTranslate()">
        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round">
          <path d="m5 8 6 6"/><path d="m4 14 6-6 2-3"/><path d="M2 5h12"/><path d="M7 2h1"/>
          <path d="m22 22-5-10-5 10"/><path d="M14 18h6"/>
        </svg>
        DỊCH
      </button>

      <!-- Output Card -->
      <div class="card">
        <div class="card-head">
          <div class="card-title">Kết quả dịch</div>
          <span id="outputBadge" class="pill pill-green">Output</span>
        </div>
        <div id="tgtText" class="output-box">សួស្តី! រីករាយដែលបានជួបអ្នក។</div>
        <div class="card-foot">
          <span id="transMeta" class="muted-sm">Sẵn sàng dịch offline</span>
          <div class="btn-group">
            <button class="btn-outline-pill" onclick="copyOutput()">
              <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="9" y="9" width="13" height="13" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/></svg>
              Copy
            </button>
            <button id="btnTtsTgt" class="btn-white-pill" onclick="doTTS('tgt')">
              <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2"><polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/><path d="M19.07 4.93a10 10 0 0 1 0 14.14"/></svg>
              <span id="ttsTgtLabel">Loa đọc</span>
            </button>
          </div>
        </div>
      </div>
    </div>

    <!-- TAB 2: VOICE -->
    <div id="tab-voice" class="tab-pane">
      <div class="section-title">Voice &amp; Audio Offline</div>
      <div class="card">
        <div class="card-head">
          <div class="card-title">Nhận diện file âm thanh (STT)</div>
          <span class="pill pill-blue">Whisper Base</span>
        </div>
        <div class="muted-sm" style="margin-bottom:10px">Chọn file .wav / .mp3 (dùng Ngôn ngữ nguồn đã chọn ở tab Translate).</div>
        <input type="file" id="audioFile" accept="audio/*" class="field-input" />
        <button class="btn-primary-pill" style="margin-bottom:0" onclick="uploadAndTranscribe()">Nhận diện &amp; Dịch</button>
      </div>
      <div class="card">
        <div class="card-head">
          <div class="card-title">Nghe thử 4 giọng TTS offline</div>
          <span class="pill pill-green">Sherpa-ONNX</span>
        </div>
        <div class="muted-sm">🇻🇳 Tiếng Việt (Piper)</div>
        <audio controls src="/outputs/sample_vi.wav"></audio>
        <div class="muted-sm" style="margin-top:8px">🇺🇸 English (Piper)</div>
        <audio controls src="/outputs/sample_en.wav"></audio>
        <div class="muted-sm" style="margin-top:8px">🇨🇳 中文 (Piper)</div>
        <audio controls src="/outputs/sample_zh.wav"></audio>
        <div class="muted-sm" style="margin-top:8px">🇰🇭 ភាសាខ្មែរ (Meta MMS-TTS)</div>
        <audio controls src="/outputs/sample_km.wav"></audio>
      </div>
    </div>

    <!-- TAB 3: HISTORY & DICTIONARY -->
    <div id="tab-history" class="tab-pane">
      <div class="section-title">Từ điển SQLite &amp; Lịch sử</div>
      <div class="card">
        <div class="card-head">
          <div class="card-title">Thêm từ / câu chuẩn vào SQLite</div>
          <span class="pill pill-green">Offline DB</span>
        </div>
        <input type="text" id="addVi" class="field-input" placeholder="Tiếng Việt (vd: Tăng ca)" />
        <input type="text" id="addKm" class="field-input" placeholder="ភាសាខ្មែរ (vd: ធ្វើការបន្ថែមម៉ោង)" />
        <div style="display:grid; grid-template-columns:1fr 1fr; gap:8px">
          <input type="text" id="addEn" class="field-input" placeholder="English" />
          <input type="text" id="addZh" class="field-input" placeholder="中文" />
        </div>
        <button class="btn-primary-pill" style="margin-bottom:0" onclick="addDictEntry()">+ Lưu vào Từ điển</button>
      </div>

      <div class="card">
        <div class="card-head">
          <div class="card-title">Danh sách Từ điển (<span id="dictCount">0</span>)</div>
        </div>
        <input type="text" id="dictSearch" class="field-input" placeholder="Tìm nhanh trong từ điển..." oninput="loadDict()" />
        <div id="dictList" style="max-height:260px; overflow-y:auto"></div>
      </div>

      <div class="card">
        <div class="card-head">
          <div class="card-title">Lịch sử dịch gần đây</div>
          <button class="icon-action" onclick="clearHistory()">Xóa</button>
        </div>
        <div id="historyList" class="muted-sm">Chưa có lịch sử dịch.</div>
      </div>
    </div>

    <!-- TAB 4: SETTINGS -->
    <div id="tab-settings" class="tab-pane">
      <div class="section-title">Cài đặt Engine Offline</div>
      <div class="card">
        <div class="card-head">
          <div class="card-title">Model dịch thuật</div>
          <span class="pill pill-blue">CTranslate2 INT8</span>
        </div>
        <select id="modelId" class="field-input" style="margin-bottom:12px">
          <option value="nllb-200-600m-int8" selected>NLLB-200 600M INT8 (Chất lượng cao · CC-BY-NC)</option>
          <option value="m2m100-418m-int8">M2M100 418M INT8 (MIT · Thương mại)</option>
        </select>
        <label style="display:flex; align-items:center; gap:10px; font-size:13.5px; cursor:pointer">
          <input type="checkbox" id="useDict" checked style="width:17px; height:17px" />
          <span>Ưu tiên tra <b>Từ điển SQLite</b> trước khi gọi AI</span>
        </label>
      </div>
      <div class="card">
        <div class="card-head">
          <div class="card-title">Model nhận diện giọng nói (STT)</div>
          <span class="pill pill-blue">Sherpa-ONNX</span>
        </div>
        <select id="sttModelId" class="field-input" style="margin-bottom:0">
          <option value="auto" selected>Tự động (Zipformer VI 6000h · Whisper Small EN/ZH)</option>
          <option value="whisper-small-onnx">Whisper Small INT8 (Đa ngôn ngữ)</option>
          <option value="whisper-base-onnx">Whisper Base INT8 (Nhanh &amp; nhẹ)</option>
        </select>
      </div>
      <div class="card">
        <div class="card-head">
          <div class="card-title">Thông tin gói Offline</div>
          <span class="pill pill-green">100% Local</span>
        </div>
        <div class="muted-sm" style="line-height:1.65">
          • Translation: NLLB-200 (617 MB) / M2M100 (476 MB)<br/>
          • TTS: Piper VI/EN/ZH + MMS Khmer (Sherpa-ONNX)<br/>
          • STT: Whisper Base ONNX (Sherpa-ONNX)<br/>
          • Dictionary: SQLite local (<code>data/dictionary.db</code>)
        </div>
      </div>
    </div>
  </div>

  <!-- Bottom Navigation -->
  <nav class="bottom-nav">
    <button class="nav-item active" data-tab="translate" onclick="switchTab('translate', this)">
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="m5 8 6 6"/><path d="m4 14 6-6 2-3"/><path d="M2 5h12"/><path d="M7 2h1"/><path d="m22 22-5-10-5 10"/><path d="M14 18h6"/></svg>
      <span>Translate</span>
    </button>
    <button class="nav-item" data-tab="voice" onclick="switchTab('voice', this)">
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M12 2a3 3 0 0 0-3 3v7a3 3 0 0 0 6 0V5a3 3 0 0 0-3-3Z"/><path d="M19 10v2a7 7 0 0 1-14 0v-2"/><line x1="12" x2="12" y1="19" y2="22"/></svg>
      <span>Voice</span>
    </button>
    <button class="nav-item" data-tab="history" onclick="switchTab('history', this)">
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="10"/><polyline points="12 6 12 12 16 14"/></svg>
      <span>History</span>
    </button>
    <button class="nav-item" data-tab="settings" onclick="switchTab('settings', this)">
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9c.26.6.85 1 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z"/></svg>
      <span>Settings</span>
    </button>
  </nav>
</div>

<div id="toast" class="toast"></div>

<script>
  let historyItems = JSON.parse(localStorage.getItem('offline_trans_history') || '[]');

  function showToast(msg) {
    const t = document.getElementById('toast');
    t.textContent = msg;
    t.classList.add('show');
    setTimeout(() => t.classList.remove('show'), 1800);
  }

  function switchTab(name, btn) {
    document.querySelectorAll('.tab-pane').forEach(p => p.classList.remove('active'));
    document.querySelectorAll('.nav-item').forEach(b => b.classList.remove('active'));
    document.getElementById('tab-' + name).classList.add('active');
    if (btn) btn.classList.add('active');
    if (name === 'history') { loadDict(); renderHistory(); }
  }

  function updateCharCount() {
    const len = document.getElementById('srcText').value.length;
    document.getElementById('charCount').textContent = len + ' ký tự';
  }

  function clearInput() {
    document.getElementById('srcText').value = '';
    document.getElementById('tgtText').textContent = '';
    updateCharCount();
  }

  function swapLangs() {
    const s = document.getElementById('srcLang');
    const t = document.getElementById('tgtLang');
    const tmp = s.value; s.value = t.value; t.value = tmp;
    const outText = document.getElementById('tgtText').textContent.trim();
    if (outText) {
      document.getElementById('srcText').value = outText;
      document.getElementById('tgtText').textContent = '';
      updateCharCount();
    }
  }

  async function doTranslate() {
    const text = document.getElementById('srcText').value.trim();
    if (!text) return;
    const src = document.getElementById('srcLang').value;
    const tgt = document.getElementById('tgtLang').value;
    const model = document.getElementById('modelId').value;
    const use_dict = document.getElementById('useDict').checked;
    const btn = document.getElementById('btnTranslate');
    const meta = document.getElementById('transMeta');

    btn.disabled = true;
    meta.textContent = 'Đang dịch offline...';
    try {
      const res = await fetch('/api/translate', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ text, src, tgt, model, use_dict })
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.error || 'Lỗi dịch');
      document.getElementById('tgtText').textContent = data.translated;
      const badge = document.getElementById('outputBadge');
      if (data.source === 'dictionary') {
        badge.textContent = 'Từ điển';
        badge.className = 'pill pill-green';
        meta.textContent = `SQLite (${data.category || 'Chuẩn'}) · ${data.ms} ms`;
      } else {
        badge.textContent = 'AI Output';
        badge.className = 'pill pill-blue';
        meta.textContent = `${model.includes('nllb') ? 'NLLB-200' : 'M2M100'} · ${data.ms} ms`;
      }
      historyItems.unshift({ src, tgt, text, translated: data.translated, source: data.source });
      historyItems = historyItems.slice(0, 30);
      localStorage.setItem('offline_trans_history', JSON.stringify(historyItems));
    } catch (e) {
      meta.textContent = 'Lỗi: ' + e.message;
    } finally {
      btn.disabled = false;
    }
  }

  function copyOutput() {
    const txt = document.getElementById('tgtText').textContent.trim();
    if (!txt) return;
    navigator.clipboard.writeText(txt).then(() => showToast('Đã sao chép bản dịch'));
  }

  let currentAudio = null;

  async function doTTS(which) {
    const lbl = document.getElementById('ttsTgtLabel');
    if (currentAudio && !currentAudio.paused) {
      currentAudio.pause();
      currentAudio = null;
      if (lbl) lbl.textContent = 'Loa đọc';
      return;
    }
    const text = which === 'src'
      ? document.getElementById('srcText').value.trim()
      : document.getElementById('tgtText').textContent.trim();
    const lang = document.getElementById(which === 'src' ? 'srcLang' : 'tgtLang').value;
    if (!text) return;
    showToast('Đang đọc (' + lang.toUpperCase() + ')...');
    try {
      const res = await fetch('/api/tts', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ text, lang })
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.error || 'Lỗi TTS');
      currentAudio = new Audio(data.audio_url + '?t=' + Date.now());
      if (which === 'tgt' && lbl) lbl.textContent = 'Dừng đọc';
      currentAudio.onended = () => {
        currentAudio = null;
        if (lbl) lbl.textContent = 'Loa đọc';
      };
      currentAudio.onerror = () => {
        currentAudio = null;
        if (lbl) lbl.textContent = 'Loa đọc';
      };
      await currentAudio.play();
    } catch (e) {
      showToast('Lỗi TTS: ' + e.message);
      if (lbl) lbl.textContent = 'Loa đọc';
    }
  }

  let mediaRecorder = null;
  let chunks = [];
  let recTimer = null;
  let recSec = 0;

  function formatSec(s) {
    const m = String(Math.floor(s / 60)).padStart(2, '0');
    const r = String(s % 60).padStart(2, '0');
    return `${m}:${r}`;
  }

  async function toggleRecord() {
    const btn = document.getElementById('btnRec');
    const lbl = document.getElementById('micLabel');
    const sttStatus = document.getElementById('sttStatus');
    if (mediaRecorder && mediaRecorder.state === 'recording') {
      mediaRecorder.stop();
      clearInterval(recTimer);
      btn.classList.remove('recording');
      lbl.textContent = 'Mic';
      return;
    }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        audio: {
          channelCount: 1,
          echoCancellation: true,
          noiseSuppression: true,
          autoGainControl: true,
        }
      });
      chunks = [];
      const mimeType = MediaRecorder.isTypeSupported('audio/webm;codecs=opus')
        ? 'audio/webm;codecs=opus' : '';
      mediaRecorder = mimeType
        ? new MediaRecorder(stream, { mimeType, audioBitsPerSecond: 128000 })
        : new MediaRecorder(stream);
      mediaRecorder.ondataavailable = e => { if (e.data.size > 0) chunks.push(e.data); };
      mediaRecorder.onstop = async () => {
        stream.getTracks().forEach(t => t.stop());
        if (!chunks.length) { sttStatus.textContent = ''; return; }
        await sendAudioForSTT(new Blob(chunks, { type: mimeType || 'audio/webm' }));
      };
      mediaRecorder.start(250);
      recSec = 0;
      btn.classList.add('recording');
      lbl.textContent = 'Dừng 00:00';
      recTimer = setInterval(() => {
        recSec += 1;
        lbl.textContent = 'Dừng ' + formatSec(recSec);
      }, 1000);
      sttStatus.textContent = 'Đang thu âm (lọc nhiễu bật)... Bấm lại nút Mic để dừng.';
    } catch (e) {
      sttStatus.textContent = 'Không mở được micro: ' + e.message;
    }
  }

  async function uploadAndTranscribe() {
    const f = document.getElementById('audioFile').files[0];
    if (!f) { showToast('Hãy chọn file audio'); return; }
    switchTab('translate', document.querySelector('[data-tab="translate"]'));
    await sendAudioForSTT(f);
  }

  async function sendAudioForSTT(blob) {
    const lang = document.getElementById('srcLang').value;
    const sttModel = document.getElementById('sttModelId').value;
    const sttStatus = document.getElementById('sttStatus');
    sttStatus.textContent = `Đang lọc nhiễu & nhận diện (${lang.toUpperCase()})...`;
    try {
      const url = '/api/stt?lang=' + encodeURIComponent(lang) + '&model=' + encodeURIComponent(sttModel);
      const res = await fetch(url, {
        method: 'POST',
        headers: { 'Content-Type': 'application/octet-stream' },
        body: blob
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.error || 'Lỗi STT');
      document.getElementById('srcText').value = data.text;
      updateCharCount();
      sttStatus.textContent = `Nhận diện xong (${data.model}, ${data.ms} ms).`;
      if (data.text) doTranslate();
    } catch (e) {
      sttStatus.textContent = 'Lỗi STT: ' + e.message;
    }
  }

  async function loadDict() {
    const q = document.getElementById('dictSearch').value.trim();
    const res = await fetch('/api/dict?q=' + encodeURIComponent(q));
    const data = await res.json();
    document.getElementById('dictCount').textContent = data.entries.length;
    const list = document.getElementById('dictList');
    list.innerHTML = data.entries.map(e => `
      <div class="dict-item">
        <div>
          <div style="font-weight:600; color:#fff">${escapeHtml(e.vi)} → ${escapeHtml(e.km)}</div>
          <div class="muted-sm">${escapeHtml(e.en)} · ${escapeHtml(e.zh)}</div>
        </div>
        <button class="icon-action" onclick="deleteDictEntry(${e.id})">Xóa</button>
      </div>
    `).join('');
  }

  async function addDictEntry() {
    const vi = document.getElementById('addVi').value.trim();
    const km = document.getElementById('addKm').value.trim();
    const en = document.getElementById('addEn').value.trim();
    const zh = document.getElementById('addZh').value.trim();
    if (!vi && !km && !en && !zh) return;
    await fetch('/api/dict', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ vi, en, zh, km, category: 'Tùy chỉnh' })
    });
    ['addVi','addEn','addZh','addKm'].forEach(id => document.getElementById(id).value = '');
    showToast('Đã lưu vào Từ điển SQLite');
    loadDict();
  }

  async function deleteDictEntry(id) {
    await fetch('/api/dict?id=' + id, { method: 'DELETE' });
    loadDict();
  }

  function renderHistory() {
    const box = document.getElementById('historyList');
    if (!historyItems.length) { box.textContent = 'Chưa có lịch sử dịch.'; return; }
    box.innerHTML = historyItems.map(h => `
      <div class="dict-item">
        <div>
          <div style="color:#fff">${escapeHtml(h.text)}</div>
          <div style="color:#4ade80">${escapeHtml(h.translated)}</div>
        </div>
        <span class="muted-sm">${h.src.toUpperCase()}→${h.tgt.toUpperCase()}</span>
      </div>
    `).join('');
  }

  function clearHistory() {
    historyItems = [];
    localStorage.removeItem('offline_trans_history');
    renderHistory();
  }

  function escapeHtml(s) {
    return (s || '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  }

  updateCharCount();
</script>
</body>
</html>
"""


class Handler(BaseHTTPRequestHandler):
    def log_message(self, format, *args):
        pass

    def _send_json(self, code: int, payload: dict):
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        parsed = urllib.parse.urlparse(self.path)
        if parsed.path in ("/", "/index.html"):
            body = HTML_PAGE.encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return

        if parsed.path == "/api/dict":
            qs = urllib.parse.parse_qs(parsed.query)
            q = qs.get("q", [""])[0]
            self._send_json(200, {"entries": _DICTIONARY.list_entries(q)})
            return

        if parsed.path.startswith("/outputs/"):
            filename = Path(parsed.path).name
            file_path = OUT_DIR / filename
            if file_path.exists() and file_path.is_file():
                data = file_path.read_bytes()
                self.send_response(200)
                self.send_header("Content-Type", "audio/wav" if filename.endswith(".wav") else "application/octet-stream")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)
                return

        self.send_error(404, "Not Found")

    def do_DELETE(self):
        parsed = urllib.parse.urlparse(self.path)
        if parsed.path == "/api/dict":
            qs = urllib.parse.parse_qs(parsed.query)
            entry_id = int(qs.get("id", ["0"])[0])
            ok = _DICTIONARY.delete_entry(entry_id)
            self._send_json(200, {"deleted": ok})
            return
        self._send_json(404, {"error": "Not Found"})

    def do_POST(self):
        parsed = urllib.parse.urlparse(self.path)
        length = int(self.headers.get("Content-Length", "0"))
        raw = self.rfile.read(length)

        try:
            if parsed.path == "/api/dict":
                data = json.loads(raw.decode("utf-8"))
                new_id = _DICTIONARY.add_entry(
                    data.get("vi", ""),
                    data.get("en", ""),
                    data.get("zh", ""),
                    data.get("km", ""),
                    data.get("category", "Tùy chỉnh"),
                )
                self._send_json(200, {"id": new_id})
                return

            if parsed.path == "/api/translate":
                data = json.loads(raw.decode("utf-8"))
                use_dict = data.get("use_dict", True)
                if use_dict:
                    hit = _DICTIONARY.lookup(data["text"], data["src"], data["tgt"])
                    if hit:
                        translated, ms, category = hit
                        self._send_json(200, {
                            "translated": translated,
                            "ms": round(ms, 2),
                            "source": "dictionary",
                            "category": category,
                        })
                        return
                eng = get_translator(data.get("model", "nllb-200-600m-int8"))
                translated, ms = eng.translate(data["text"], data["src"], data["tgt"])
                self._send_json(200, {
                    "translated": translated,
                    "ms": round(ms),
                    "source": "ai",
                })
                return

            if parsed.path == "/api/tts":
                data = json.loads(raw.decode("utf-8"))
                lang = data["lang"]
                tts = get_tts(lang)
                out_name = f"ui_tts_{lang}.wav"
                _, ms, dur = tts.synthesize(data["text"], OUT_DIR / out_name)
                self._send_json(200, {"audio_url": f"/outputs/{out_name}", "ms": round(ms), "duration": round(dur, 2)})
                return

            if parsed.path == "/api/stt":
                qs = urllib.parse.parse_qs(parsed.query)
                lang = qs.get("lang", ["vi"])[0]
                stt_model = qs.get("model", ["auto"])[0]
                with tempfile.TemporaryDirectory() as td:
                    raw_path = Path(td) / "input_audio"
                    wav_path = Path(td) / "audio_16k.wav"
                    raw_path.write_bytes(raw)
                    # Lọc nhiễu tần số thấp/cao + chuẩn hóa âm lượng cho giọng nói 16kHz mono
                    subprocess.run(
                        [
                            "ffmpeg", "-y", "-i", str(raw_path),
                            "-af", "highpass=f=80,lowpass=f=7600,dynaudnorm=f=150:g=15",
                            "-ar", "16000", "-ac", "1", "-c:a", "pcm_s16le",
                            str(wav_path),
                        ],
                        stdout=subprocess.DEVNULL,
                        stderr=subprocess.DEVNULL,
                        check=True,
                    )
                    stt = get_stt(lang, model_id=stt_model)
                    text, ms = stt.transcribe(wav_path)
                self._send_json(200, {"text": text, "ms": round(ms), "model": stt.model_id})
                return

            self._send_json(404, {"error": "Endpoint không tồn tại"})
        except Exception as e:
            self._send_json(500, {"error": str(e)})


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8765)
    args = parser.parse_args()

    server = ThreadingHTTPServer((args.host, args.port), Handler)
    print(f"Offline Translator UI đang chạy tại http://{args.host}:{args.port}", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
