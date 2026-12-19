#!/usr/bin/env sh
# Builds standalone lazarus-agent tarballs (no Bun needed to run them) into dist/.
# Each holds the executable and install.sh: lazarus-agent-<os>-<arch>.tar.gz
set -eu
cd "$(dirname "$0")/.."
rm -rf dist && mkdir -p dist
for target in linux-x64 linux-arm64 darwin-x64 darwin-arm64; do
  dir="dist/lazarus-agent-$target"
  mkdir -p "$dir"
  bun build agent/lazarus-agent.ts --compile --minify --target "bun-$target" --outfile "$dir/lazarus-agent" >/dev/null
  cp agent/install.sh "$dir/install.sh"
  cp -r agent/skills "$dir/skills"
  tar -C dist -czf "dist/lazarus-agent-$target.tar.gz" "lazarus-agent-$target"
  rm -rf "$dir"
done
(cd dist && sha256sum ./*.tar.gz > SHA256SUMS)
ls -la dist
