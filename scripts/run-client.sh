#!/usr/bin/env bash
set -euo pipefail

if [[ -n "${VG_CLIENT_CMD:-}" ]]; then
  eval "$VG_CLIENT_CMD"
  exit 0
fi

if command -v open >/dev/null 2>&1; then
  open "minecraft://" || open -a "Minecraft Launcher"
  exit 0
fi

if command -v xdg-open >/dev/null 2>&1; then
  xdg-open "minecraft://"
  exit 0
fi

echo "Could not auto-open Minecraft launcher. Set VG_CLIENT_CMD env var with your launcher command."
exit 1
