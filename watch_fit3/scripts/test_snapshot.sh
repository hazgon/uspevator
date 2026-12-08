#!/usr/bin/env bash
set -euo pipefail
: "${HOS_SDK_HOME:?HarmonyOS SDK path is required}"
hap=${1:?Unsigned HAP path is required}
bin_dir="$HOS_SDK_HOME/default/openharmony/js/build-tools/ace-loader/bin"
script_dir=$(cd "$(dirname "$0")" && pwd)
snapshot_dir=$(mktemp -d)
trap 'rm -rf "$snapshot_dir"' EXIT

for page in index plan; do
  unzip -p "$hap" "assets/js/default/pages/$page/$page.bc" > "$snapshot_dir/$page.bc"
done
unzip -p "$hap" assets/js/default/app.bc > "$snapshot_dir/app.bc"
for part in vendor/ace-view-model host render-host; do
  "$bin_dir/jerry-snapshot" generate -o "$snapshot_dir/${part##*/}.bc" "$script_dir/$part.js" >/dev/null
done
for suite in entry live-render controls reopen; do
  page=plan
  harness=host
  vm=()
  case "$suite" in
    entry) page=index; vm=(--exec-snapshot "$snapshot_dir/ace-view-model.bc");;
    live-render) harness=render-host; vm=(--exec-snapshot "$snapshot_dir/ace-view-model.bc");;
  esac
  "$bin_dir/jerry" "${vm[@]}" --exec-snapshot "$snapshot_dir/$harness.bc" \
    --exec-snapshot "$snapshot_dir/app.bc" --exec-snapshot "$snapshot_dir/$page.bc" "$script_dir/$suite.js"
done
