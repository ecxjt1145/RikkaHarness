# RikkaHarness (Beta)

RikkaHarness is an experimental Android LLM chat client forked from
[RikkaHub](https://github.com/rikkahub/rikkahub), based on the RikkaHub 3.1.1 codebase.

> **Beta status:** this build is for testing and early feedback. APIs, data formats, MCP
> behavior, workspace behavior and UI may change between beta builds.
>
> **Not affiliated with the RikkaHub project.** Please report RikkaHarness issues here,
> not to the upstream maintainers.

## Features

- Multiple LLM providers and per-conversation model selection
- MCP servers over Streamable HTTP, SSE and stdio
- Three-state MCP exposure: disabled / hidden / exposed
- Diffusion mode for hidden MCP tools and skills
- Skills, prompt injections, lorebooks and quick messages
- Local workspaces:
  - PRoot Rootfs without root
  - chroot Rootfs with root and bind mounts for Android paths
- Shared Android storage access for workspace files
- Conversation backup and restore
- Local terminal, file browser and workspace file editor

## Requirements

- Android 8.0 or newer
- PRoot workspaces do not require root
- chroot workspaces require root (KernelSU/Magisk or a compatible root manager)
- `MANAGE_EXTERNAL_STORAGE` is used for Android shared-storage workspaces

## Beta warnings

- Do not use chroot/root features on a primary device unless you understand the risks.
- MCP servers, scripts and workspace commands can modify files and execute code.
- Review tool permissions and approval settings before enabling tools for an assistant.
- Back up important conversations and workspace data before upgrading.

## Download

Builds are published under GitHub Releases. Only install APKs from the release page of
this repository.

## Build

```bash
./gradlew :app:assembleGithubDebug
# or
./gradlew :app:assembleGithubRelease
```

Create `local.properties` from `local.properties.example` and set your Android SDK path.
For a public release, configure your own release keystore in `local.properties`; do not
commit it.

The checked-in `app/google-services.json` is a non-production build placeholder. Replace
it with your own Firebase configuration or remove the Firebase services before a public
release.

## Project layout

- `app/` — Android application and UI
- `ai/` — model/provider abstractions
- `workspace/` — PRoot/chroot workspace implementation
- `web-ui/` — web UI build sources
- `mcp`-related code lives under `app/src/main/java/me/rerere/rikkahub/data/ai/mcp`

## Privacy

RikkaHarness does not include a hosted account service. Conversations and API keys are
stored locally unless you explicitly configure a remote provider, MCP server, backup
target or web server. Review the permissions of any third-party provider or MCP server
you connect.

## License and attribution

RikkaHarness is distributed under the **GNU Affero General Public License v3.0**.
It is based on RikkaHub and contains modifications by the RikkaHarness contributors.
See [LICENSE](LICENSE) and [NOTICE.md](NOTICE.md) for details.

This project is not endorsed by or affiliated with the upstream RikkaHub project.

## Documentation disclosure

README, user guide and release notes were drafted with AI assistance and reviewed by the
maintainers. See [AI_DISCLOSURE.md](AI_DISCLOSURE.md).
