# Changelog

## 3.2.0-beta.2

- Fix restored user/assistant avatars and chat backgrounds pointing to the old
  application package path
- Repair legacy upload file URIs on app startup and during backup restore

## 3.2.0-beta.1

First RikkaHarness beta release.

### Added

- RikkaHarness application identity (`com.rikka.harness`)
- Three-state MCP server and tool management in the MCP picker
- Expandable MCP tool lists with per-conversation snapshots
- Tool management tab in the chat extension sheet
- PRoot and chroot workspace execution modes
- Per-workspace bind mounts and Android path access for chroot workspaces
- Local tools can be exposed, hidden or disabled per conversation
- Diffusion mode support for hidden local tools

### Changed

- Removed the global Root workspace mode
- Removed the shared-storage workspace creation flow
- Removed the automatic keyboard focus on the search page
- Removed update notification UI and update checker integration
- Renamed the extension tab from "Tools" to "Tool management"
- Compact MCP server/tool layout with whole-row expansion

### Notes

- This is a beta build. Back up data before testing.
- Root/chroot features are experimental and device-dependent.
