#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${HOS_SDK_HOME:?Set HOS_SDK_HOME to the HarmonyOS CLT SDK}"
if [[ -z "${OHOS_BASE_SDK_HOME:-}" ]]; then
  sdk_layout=$(mktemp -d)
  trap 'rm -rf "$sdk_layout"' EXIT
  ln -s "$HOS_SDK_HOME/default/openharmony" "$sdk_layout/24"
  export OHOS_BASE_SDK_HOME="$sdk_layout"
fi
python3 ../android_uspevator/configure-watch.py --watch entry/src/main/js/default/common/distribution.js
ohpm install --all
hvigorw assembleApp --mode project -p product=default -p buildMode=release --no-daemon --accept-license
mkdir -p dist
cp build/outputs/default/*-unsigned.app dist/Uspevator-Fit3-0.2.1.app
python3 scripts/clean_config_in_app.py dist/Uspevator-Fit3-0.2.1.app
python3 scripts/check_package.py dist/Uspevator-Fit3-0.2.1.app dist/Uspevator-Fit3-0.2.1-unsigned.hap
bash scripts/test_snapshot.sh dist/Uspevator-Fit3-0.2.1-unsigned.hap
