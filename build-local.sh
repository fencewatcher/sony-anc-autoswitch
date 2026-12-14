#!/usr/bin/env bash
# Local build wrapper. Picks up a Homebrew JDK 17 / Android SDK when present;
# anything already exported (JAVA_HOME, ANDROID_HOME) wins.
set -euo pipefail
if [[ -z "${JAVA_HOME:-}" ]]; then
  for j in /opt/homebrew/opt/openjdk@17 /usr/local/opt/openjdk@17 /home/linuxbrew/.linuxbrew/opt/openjdk@17; do
    [[ -d "$j" ]] && export JAVA_HOME="$j" && break
  done
fi
if [[ -z "${ANDROID_HOME:-}" ]]; then
  for s in /opt/homebrew/share/android-commandlinetools "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do
    [[ -d "$s" ]] && export ANDROID_HOME="$s" && break
  done
fi
export ANDROID_SDK_ROOT="${ANDROID_HOME:-}"
cd "$(dirname "$0")"
exec ./gradlew --console=plain "$@"
