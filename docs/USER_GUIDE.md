# RikkaHarness User Guide

> This guide was drafted with AI assistance and reviewed by the maintainers.
> It targets `3.2.0-beta.1`; later beta versions may change the UI.

## First launch

1. Open **Settings → Providers** and add your LLM provider and API key.
2. Return to Chat, choose a model and start a conversation.
3. Use a test conversation first; back up important data before upgrading beta builds.

## Chat page

- The top bar shows the current assistant and model.
- The input bar sends messages and opens attachments, voice input and extensions.
- The extension sheet contains Quick Messages, Mode Injections, Lorebooks, Skills and
  **Tool management**.

## Tool management

Tool management controls local tools only; it does not change MCP servers.

Each local tool has three states:

- **Off**: not registered at all.
- **Hidden**: not in the normal tool list; discoverable through Diffusion mode when enabled.
- **Exposed**: included in the normal tool list for this conversation.

Diffusion mode is a conversation-level switch. When enabled, the AI can look up hidden
local tools, hidden MCP tools and hidden skills through the diffusion directory.

Changes are stored in the current conversation snapshot, not in the assistant defaults.

## MCP servers

Open **MCP servers** from the chat extension sheet.

1. Tap the server header to expand or collapse its tools.
2. Each server has three states: **Off / Hidden / Exposed**.
3. Each expanded MCP tool also has **Off / Hidden / Exposed**.
4. Hidden entries are available through Diffusion mode; Off entries are not exposed.
5. Server and tool states are stored in the current conversation snapshot.

## Workspaces

Workspaces are available from the extension page.

### Local workspace (PRoot)

- No root required
- Linux Rootfs emulation
- Suitable for everyday scripts and Linux tools

### chroot workspace

- Root required
- Real chroot execution
- Supports bind mounts from Android host paths into the Rootfs
- Can expose paths such as `/data/data`

> Root and chroot are high-risk features. Only run commands you understand.

### Bind mounts

Add a source directory and a target directory in the workspace detail page, for example:

```text
/sdcard/Download → /dl
/data/data → /android/data
```

chroot mode requires root; PRoot mode uses PRoot's own `-b` mapping.

## Backup

Export a backup from **Settings → Backup** before upgrading a beta build. Restoring a
backup replaces local data; only restore trusted files.

## Beta notes

- Beta builds may change the database, tool protocol or UI.
- Root, chroot, MCP stdio and custom scripts can execute arbitrary commands.
- If something fails, keep logcat output and open an issue in this repository.
