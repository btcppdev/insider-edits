#!/bin/sh
# Run in a regular macOS Terminal; sdkmanager presents Google's license prompts.
set -eu
cd "$(dirname "$0")/.."
PROJECT_DIR=$(pwd -P)
SDK_DIR="$PROJECT_DIR/.tools/android-sdk"
TOOLS_DIR="$SDK_DIR/cmdline-tools/latest"
ARCHIVE="$PROJECT_DIR/.tools/android-commandlinetools.zip"

if [ "$(uname -s)" != Darwin ]; then
    echo 'This bootstrap downloads the macOS Android command-line tools.' >&2
    exit 1
fi
command -v java >/dev/null
command -v python3 >/dev/null
mkdir -p "$SDK_DIR/cmdline-tools"
if [ ! -f "$TOOLS_DIR/bin/sdkmanager" ]; then
    curl --fail --location --retry 2 \
        https://dl.google.com/android/repository/commandlinetools-mac_x86_64-16111833_latest.zip \
        --output "$ARCHIVE"
    python3 - "$ARCHIVE" "$SDK_DIR/cmdline-tools" <<'PY'
import hashlib
from pathlib import Path
import sys
import zipfile

archive, destination = map(Path, sys.argv[1:])
# Checksum published in Google's repository2-1.xml for this exact archive.
expected = '112cf9618794a997ff273537d55bee02c22abffe'
if hashlib.sha1(archive.read_bytes()).hexdigest() != expected:
    raise SystemExit('Android command-line tools checksum mismatch')
with zipfile.ZipFile(archive) as z:
    z.extractall(destination)
(destination / 'cmdline-tools').rename(destination / 'latest')
for executable in (destination / 'latest' / 'bin').iterdir():
    executable.chmod(0o755)
archive.unlink()
PY
fi

"$TOOLS_DIR/bin/sdkmanager" --sdk_root="$SDK_DIR" \
    'platform-tools' 'platforms;android-35' 'build-tools;36.0.0'

if [ ! -f "$SDK_DIR/platforms/android-35/android.jar" ] || \
   [ ! -f "$SDK_DIR/build-tools/36.0.0/aapt2" ]; then
    echo 'SDK installation is incomplete. Resolve any license or download errors and rerun.' >&2
    exit 1
fi

# Preserve any other local properties; escape the path for Java properties.
python3 - "$SDK_DIR" <<'PY'
from pathlib import Path
import sys

p = Path('local.properties')
lines = p.read_text().splitlines() if p.exists() else []
lines = [line for line in lines if not line.lstrip().startswith('sdk.dir=')]
sdk = sys.argv[1].replace('\\', '\\\\').replace(':', '\\:').replace(' ', '\\ ')
p.write_text('\n'.join(lines + ['sdk.dir=' + sdk]) + '\n')
PY
echo 'SDK configured. Build with: ./gradlew --no-daemon :app:assembleDebug'
