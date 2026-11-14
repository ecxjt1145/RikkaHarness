# GitHub Page Copy

This file is a copy deck for the repository maintainer. It was drafted with AI assistance.

## Repository description

Experimental Android LLM chat client with MCP tri-state controls, Diffusion mode and
PRoot/chroot workspaces. Fork of RikkaHub. Beta software.

## Topics

```text
android  llm  ai  mcp  mcp-client  proot  chroot  kotlin  jetpack-compose  rikkahub
```

## Release title

```text
RikkaHarness 3.2.0-beta.1
```

## Release body

```markdown
# RikkaHarness 3.2.0-beta.1

RikkaHarness 的首个公开 Beta 版本，基于 RikkaHub **3.1.1** 代码库修改。

First public beta of RikkaHarness, an experimental fork of RikkaHub.

## Highlights

- MCP server and tool tri-state management (Off / Hidden / Exposed)
- Expandable MCP tool list with per-conversation snapshots
- Tool management tab with Diffusion mode support
- PRoot and chroot workspaces
- Per-workspace bind mounts
- Android shared-storage workspace access

## Beta notes

- This is a beta build; back up your data before testing.
- Root and chroot features are experimental and device-dependent.
- The APK is signed with a development key for this beta. A production signing key
  will be used for future stable releases.
- Documentation was drafted with AI assistance and reviewed by the maintainer.

## Assets

- `app-github-arm64-v8a-release.apk` — recommended for most Android phones
- `app-github-universal-release.apk` — universal fallback
```

## Pinned issue / welcome post

```markdown
Welcome to RikkaHarness beta.

RikkaHarness is an experimental fork of RikkaHub. It is not affiliated with the
upstream project. Please read README.md and docs/USER_GUIDE.md before testing.

When reporting a bug, include:
- device model and Android version
- RikkaHarness version
- steps to reproduce
- relevant logcat output

Do not include API keys, tokens or private data in issues.
```
