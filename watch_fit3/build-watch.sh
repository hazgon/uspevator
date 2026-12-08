#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${HOS_SDK_HOME:?Set HOS_SDK_HOME to the HarmonyOS CLT SDK}"
ohpm install --all
hvigorw assembleApp --mode project -p product=default -p buildMode=release --no-daemon --accept-license
mkdir -p dist
cp build/outputs/default/*-unsigned.app dist/Uspevator-Fit3-0.2.0.app
python3 scripts/clean_config_in_app.py dist/Uspevator-Fit3-0.2.0.app
python3 scripts/check_package.py dist/Uspevator-Fit3-0.2.0.app dist/Uspevator-Fit3-0.2.0-unsigned.hap
bash scripts/test_snapshot.sh dist/Uspevator-Fit3-0.2.0-unsigned.hap
