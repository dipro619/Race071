#!/usr/bin/env bash
# Recompiles materials/*.mat into app/src/main/assets/materials/*.filamat.
#
# The compiled .filamat files are committed to the repo, so CI and a normal
# ./gradlew build never need this script. Run it only after editing a .mat file.
# matc must be the same version as the filament-android dependency.
set -euo pipefail

FILAMENT_VERSION="${FILAMENT_VERSION:-1.57.1}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/app/src/main/assets/materials"
CACHE="$ROOT/tools/.matc"

case "$(uname -s)" in
  Linux)  PLATFORM=linux ;;
  Darwin) PLATFORM=mac ;;
  *) echo "Unsupported host. Download matc manually from the Filament releases page."; exit 1 ;;
esac

MATC="${MATC:-$CACHE/filament/bin/matc}"
if [ ! -x "$MATC" ]; then
  mkdir -p "$CACHE"
  URL="https://github.com/google/filament/releases/download/v$FILAMENT_VERSION/filament-v$FILAMENT_VERSION-$PLATFORM.tgz"
  echo "Downloading $URL"
  curl -L --fail -o "$CACHE/filament.tgz" "$URL"
  tar xzf "$CACHE/filament.tgz" -C "$CACHE"
fi

mkdir -p "$OUT"
for src in "$ROOT"/materials/*.mat; do
  name="$(basename "$src" .mat)"
  echo "matc $name"
  "$MATC" --platform mobile --api opengl --optimize-size -o "$OUT/$name.filamat" "$src"
done
echo "Done -> $OUT"
