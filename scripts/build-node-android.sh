#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "Usage: bash $0 <Linux Android NDK directory>" >&2
  exit 1
fi
ndk=$(realpath "$1")

project=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
node_version=24.22.3
source_hash=48ca3aa8a9b02133356922ef4fc80200e00598c80a4ef446f7c39a459222593d
recipe_commit=d4aedf536d035bf4eeab7a7a6e18b73d154d0ea5
work="${XDG_CACHE_HOME:-$HOME/.cache}/dshan-node/$node_version"
source_dir="$work/node-v$node_version"
source_archive="$source_dir.tar.xz"
recipe="$work/mobile-recipe"
mkdir -p "$work" "$project/vendor"

if [[ ! -f "$source_archive" ]]; then
  curl -fL --retry 2 -o "$source_archive.part" \
    "https://nodejs.org/dist/v$node_version/node-v$node_version.tar.xz"
  mv "$source_archive.part" "$source_archive"
fi
printf '%s  %s\n' "$source_hash" "$source_archive" | sha256sum --check

if [[ ! -f "$source_dir/.dshan-mobile-source" ]]; then
  if [[ -e "$source_dir" ]]; then
    echo "Remove the incomplete source tree at $source_dir and retry." >&2
    exit 1
  fi
  git init -q "$recipe"
  git -C "$recipe" fetch --depth=1 https://github.com/fogtape/nodejs-mobile.git "$recipe_commit"
  git -C "$recipe" checkout --detach "$recipe_commit"
  tar -xJf "$source_archive" -C "$work"
  while IFS= read -r patch; do
    case "$patch" in
      ''|\#*|ci-*|test-*|doc-*) continue ;;
    esac
    git -C "$source_dir" apply "$recipe/patches/$patch"
  done < "$recipe/patches/series"
  cp -a "$recipe/mobile-src/." "$source_dir/"
  touch "$source_dir/.dshan-mobile-source"
fi

if [[ ! -x "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" ]]; then
  echo "A Linux Android NDK installation is required (tested with r27d)." >&2
  exit 1
fi

cd "$source_dir"
# Keep the full runtime, including node:sqlite. Match Android's 16 KB alignment.
export NODEJS_MOBILE_FLAVOR=full
export LDFLAGS="-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"
./android-configure "$ndk" 24 arm64
make -C out BUILDTYPE=Release -j "${DSHAN_NODE_BUILD_JOBS:-4}" libnode
bash tools/copy_libnode_headers.sh android

mkdir -p out_android/bin/arm64-v8a
"$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-debug \
  -o out_android/bin/arm64-v8a/libnode.so out/Release/libnode.so
archive="$project/vendor/nodejs-mobile-android-$node_version-dshan.zip"
python3 - "$archive.part" <<'PY'
import sys
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

output = Path('out_android')
with ZipFile(sys.argv[1], 'w', ZIP_DEFLATED) as archive:
    library = 'bin/arm64-v8a/libnode.so'
    archive.write(output / library, library)
    headers = output / 'libnode'
    for header in sorted((headers / 'include/node').rglob('*.h')):
        archive.write(header, header.relative_to(headers))
PY
mv "$archive.part" "$archive"
printf 'Built %s\n' "$archive"
