#!/usr/bin/env sh
# Installs lazarus-agent for a personal agent: the headless CLI and local MCP server only, no app or UI.
# Usage: LAZARUS_TURSO_URL=libsql://... LAZARUS_TURSO_TOKEN=... TZ=America/Sao_Paulo ./agent/install.sh
set -eu
cd "$(dirname "$0")/.."
command -v bun >/dev/null || { echo "Install Bun first: curl -fsSL https://bun.sh/install | bash" >&2; exit 1; }
BIN_DIR="${BIN_DIR:-$HOME/.local/bin}"
AGENT_HOME="${LAZARUS_AGENT_HOME:-$HOME/.lazarus-agent}"
mkdir -p "$BIN_DIR" "$AGENT_HOME"
bun build agent/lazarus-agent.ts --compile --minify --outfile "$BIN_DIR/lazarus-agent" >/dev/null
echo "Installed $BIN_DIR/lazarus-agent"

if [ -n "${LAZARUS_TURSO_URL:-}" ] && [ -n "${LAZARUS_TURSO_TOKEN:-}" ]; then
  (umask 077; {
    echo "LAZARUS_TURSO_URL=$LAZARUS_TURSO_URL"
    echo "LAZARUS_TURSO_TOKEN=$LAZARUS_TURSO_TOKEN"
    [ -n "${TZ:-}" ] && echo "TZ=$TZ"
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
Without MCP, tell the agent to run "lazarus-agent guide" and use the commands in it.
MSG
