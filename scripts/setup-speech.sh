#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p .local/whisper-en .local/piper
python3 -m venv .local/speech-venv
.local/speech-venv/bin/python -m pip install 'faster-whisper==1.2.1' 'piper-tts==1.3.0'
if ! sha256sum -c scripts/whisper.sha256 --status 2>/dev/null; then
  for file in config.json model.bin tokenizer.json vocabulary.txt; do
    curl -fsSL --retry 3 "https://huggingface.co/Systran/faster-whisper-base.en/resolve/main/$file" -o ".local/whisper-en/$file"
  done
  sha256sum -c scripts/whisper.sha256
fi
if ! sha256sum -c scripts/piper.sha256 --status 2>/dev/null; then
  for file in en_US-ljspeech-medium.onnx{,.json}; do
    curl -fsSL --retry 3 "https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/ljspeech/medium/$file" -o ".local/piper/$file"
  done
  sha256sum -c scripts/piper.sha256
fi
OLLAMA_HOST=http://127.0.0.1:11434 ollama pull qwen2.5:1.5b
