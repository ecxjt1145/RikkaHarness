# RikkaHarness 3.2.0-beta.1

First public beta of RikkaHarness, an experimental fork of RikkaHub.

Based on the upstream **RikkaHub 3.1.1** codebase.

## Highlights

- MCP server and tool tri-state management: Off / Hidden / Exposed
- Expandable MCP tool list with per-conversation snapshots
- Tool management tab with Diffusion mode support
- Local tools can be exposed, hidden or disabled per conversation
- PRoot and chroot workspaces
- Per-workspace bind mounts and Android path access in chroot mode
- Compact MCP server/tool layout with whole-header expansion

## Beta notes

- This is a beta build; back up your data before testing.
- Root and chroot features are experimental and device-dependent.
- The APK is signed with a development key for this beta. A production signing key
  will be used for future stable releases.
- README, user guide and release text were drafted with AI assistance and reviewed
  by the maintainer.

## Assets

- `app-github-arm64-v8a-release.apk` — recommended for most Android phones
- `app-github-universal-release.apk` — universal fallback
