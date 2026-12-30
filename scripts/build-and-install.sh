#!/usr/bin/env bash
# Build debug + instalação via ADB usando as ferramentas do ambiente.
# Uso: ./scripts/build-and-install.sh  (build debug + adb install -r + abre o app)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"

# Fallback opcional para ferramentas locais do repositório (ignoradas pelo Git).
if [ -z "${JAVA_HOME:-}" ] && [ -d "$ROOT/tools/jdk-21.0.5+11" ]; then
    export JAVA_HOME="$ROOT/tools/jdk-21.0.5+11"
fi
if [ -z "${ANDROID_HOME:-}" ] && [ -z "${ANDROID_SDK_ROOT:-}" ] && [ -d "$ROOT/tools/android-sdk" ]; then
    export ANDROID_HOME="$ROOT/tools/android-sdk"
fi

export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
export ANDROID_HOME="${ANDROID_HOME:-$ANDROID_SDK_ROOT}"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$ROOT/.gradle}"
if [ -n "${JAVA_HOME:-}" ]; then
    export PATH="$JAVA_HOME/bin:$PATH"
fi

if [ -z "${ANDROID_HOME:-}" ]; then
    echo "Erro: defina ANDROID_HOME ou ANDROID_SDK_ROOT (ou crie tools/android-sdk no repositório)." >&2
    exit 1
fi

if command -v adb >/dev/null 2>&1; then
    ADB="$(command -v adb)"
elif [ -x "$ANDROID_HOME/platform-tools/adb" ]; then
    ADB="$ANDROID_HOME/platform-tools/adb"
else
    echo "Erro: adb não encontrado no PATH nem em $ANDROID_HOME/platform-tools." >&2
    exit 1
fi

# local.properties (sdk.dir) — arquivo local, não versionar
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > "$ROOT/goanime-android/local.properties"

cd "$ROOT/goanime-android"
./gradlew --no-daemon assembleDebug

APK="$ROOT/goanime-android/app/build/outputs/apk/debug/app-debug.apk"
echo "APK: $APK"

# O mesmo aparelho pode aparecer 2x (USB + Wi-Fi): fixa o primeiro serial.
SERIAL="${ADB_SERIAL:-$("$ADB" devices | awk '$2=="device"{print $1; exit}')}"
if [ -z "$SERIAL" ]; then
    echo "Erro: nenhum dispositivo Android autorizado encontrado via ADB." >&2
    exit 1
fi
echo "Dispositivo: $SERIAL"
"$ADB" -s "$SERIAL" install -r "$APK"
"$ADB" -s "$SERIAL" shell am start -n com.jonas.goanime/.MainActivity
echo "OK: app instalado e aberto no aparelho."
