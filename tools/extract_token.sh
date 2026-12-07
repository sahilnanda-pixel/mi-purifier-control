#!/bin/bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
VENV_DIR="$SCRIPT_DIR/.venv"
EXTRACTOR_DIR="$SCRIPT_DIR/token_extractor"

if ! command -v python3 >/dev/null 2>&1; then
  echo "Error: python3 is required."
  exit 1
fi

mkdir -p "$EXTRACTOR_DIR"

if [ ! -f "$EXTRACTOR_DIR/token_extractor.py" ]; then
  echo "Downloading Xiaomi Cloud Tokens Extractor..."
  curl -fsSL "https://raw.githubusercontent.com/PiotrMachowski/Xiaomi-cloud-tokens-extractor/master/token_extractor.py" \
    -o "$EXTRACTOR_DIR/token_extractor.py"
  curl -fsSL "https://raw.githubusercontent.com/PiotrMachowski/Xiaomi-cloud-tokens-extractor/master/requirements.txt" \
    -o "$EXTRACTOR_DIR/requirements.txt"
fi

if [ ! -d "$VENV_DIR" ]; then
  echo "Setting up Python virtual environment..."
  python3 -m venv "$VENV_DIR"
  "$VENV_DIR/bin/pip" install --quiet --upgrade pip
  "$VENV_DIR/bin/pip" install --quiet -r "$EXTRACTOR_DIR/requirements.txt"
fi

echo ""
echo "Tip: When prompted for login method, enter 'q' for QR code login,"
echo "then scan the QR code in the Xiaomi Home app (Profile -> Scan icon)."
echo ""

cd "$EXTRACTOR_DIR"
"$VENV_DIR/bin/python3" token_extractor.py
