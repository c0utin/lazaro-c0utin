#!/usr/bin/env sh
# Installs lazarus-agent for a personal agent: the headless CLI and local MCP server only, no app or UI.
# Usage: LAZARUS_TURSO_URL=libsql://... LAZARUS_TURSO_TOKEN=... TZ=America/Sao_Paulo ./install.sh
# From a release tarball it copies the prebuilt binary next to it (no Bun needed);
# from a git checkout (agent/install.sh) it builds one with Bun.
set -eu
HERE="$(cd "$(dirname "$0")" && pwd)"
BIN_DIR="${BIN_DIR:-$HOME/.local/bin}"
AGENT_HOME="${LAZARUS_AGENT_HOME:-$HOME/.lazarus-agent}"
mkdir -p "$BIN_DIR" "$AGENT_HOME"
if [ -x "$HERE/lazarus-agent" ]; then
  cp "$HERE/lazarus-agent" "$BIN_DIR/lazarus-agent.tmp" && mv "$BIN_DIR/lazarus-agent.tmp" "$BIN_DIR/lazarus-agent"
else
  command -v bun >/dev/null || { echo "Install Bun, or use a release tarball: https://github.com/c0utin/lazarus-muse/releases/latest" >&2; exit 1; }
  bun build "$HERE/lazarus-agent.ts" --compile --minify --outfile "$BIN_DIR/lazarus-agent" >/dev/null
fi
echo "Installed $BIN_DIR/lazarus-agent"
mkdir -p "$AGENT_HOME/skills/lazarus"
cp "$HERE/skills/lazarus/SKILL.md" "$AGENT_HOME/skills/lazarus/SKILL.md"
echo "Installed the skill to $AGENT_HOME/skills/lazarus"

if [ -n "${LAZARUS_TURSO_URL:-}" ] && [ -n "${LAZARUS_TURSO_TOKEN:-}" ]; then
  (umask 077
   { echo "LAZARUS_TURSO_URL=$LAZARUS_TURSO_URL"
     echo "LAZARUS_TURSO_TOKEN=$LAZARUS_TURSO_TOKEN"
     if [ -n "${TZ:-}" ]; then echo "TZ=$TZ"; fi
   } > "$AGENT_HOME/env")
  echo "Saved settings to $AGENT_HOME/env (readable only by you)"
elif [ ! -f "$AGENT_HOME/env" ]; then
  echo "No settings yet. Rerun with LAZARUS_TURSO_URL, LAZARUS_TURSO_TOKEN and TZ set." >&2
  exit 1
fi

"$BIN_DIR/lazarus-agent" sync || true
cat <<MSG

Connect your agent with this local MCP server (stdio, no network server):
  {"mcpServers": {"lazarus": {"command": "$BIN_DIR/lazarus-agent", "args": ["mcp"]}}}
Claude Code: claude mcp add lazarus -- $BIN_DIR/lazarus-agent mcp
Agents with skills: copy $AGENT_HOME/skills/lazarus into your skills folder
(Claude Code: ~/.claude/skills/, Amp: ~/.config/amp/skills/).
Without MCP or skills, tell the agent to run "lazarus-agent guide" and use the commands in it.
MSG
