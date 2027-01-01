#!/bin/sh
# Prints the login of the CamelBee MCP server. Claude Code and Codex run this when they connect.
# The token comes from CAMELBEE_MCP_TOKEN, or else from .camelbee/agent.env in the project.

file="${CLAUDE_PROJECT_DIR:-.}/.camelbee/agent.env"
token=${CAMELBEE_MCP_TOKEN:-$(sed -n 's/^CAMELBEE_MCP_TOKEN=//p' "$file" 2>/dev/null)}
if [ -n "$token" ]; then
  printf '{"Authorization": "Bearer %s"}\n' "$token"
else
  echo '{}'
fi
