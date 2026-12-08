#!/usr/bin/env bash
set -euo pipefail
: "${HOS_SDK_HOME:?HarmonyOS SDK path is required}"
hap=${1:?Unsigned HAP path is required}
bin_dir="$HOS_SDK_HOME/default/openharmony/js/build-tools/ace-loader/bin"
script_dir=$(cd "$(dirname "$0")" && pwd)
snapshot_dir=$(mktemp -d)
trap 'rm -rf "$snapshot_dir"' EXIT

unzip -p "$hap" assets/js/default/app.bc > "$snapshot_dir/app.bc"
unzip -p "$hap" assets/js/default/pages/index/index.bc > "$snapshot_dir/index.bc"
"$bin_dir/jerry-snapshot" generate -o "$snapshot_dir/host.bc" "$script_dir/host.js" >/dev/null
for suite in controls reopen; do
  "$bin_dir/jerry" --exec-snapshot "$snapshot_dir/host.bc" --exec-snapshot "$snapshot_dir/app.bc" \
    --exec-snapshot "$snapshot_dir/index.bc" "$script_dir/$suite.js"
done
