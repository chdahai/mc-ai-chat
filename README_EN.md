# MC AI Chat

> **AI Disclosure**: This project was developed with AI assistance. Code, refactoring, and documentation were produced with the help of an AI coding assistant, then built and reviewed by the maintainer. Bugs may still exist — evaluate before using on a production server.

[中文文档](README.md) | English

A three-part Minecraft AI chat suite: trigger an AI reply from the in-game chat with a keyword, with streaming output, proactive interjections, persistent context, and rate limiting.

| Component | Directory | Use case | Artifact |
|---|---|---|---|
| Fabric client mod | `ai-chat-mod/` | Singleplayer / LAN, visible only to you | `ai-chat-1.0.0.jar` |
| Fabric server mod | `ai-chat-server/` | Fabric servers, available to everyone | `ai-chat-server-1.0.0.jar` |
| Bukkit plugin | `ai-chat-paper/` | Spigot / Paper servers | `ai-chat-bukkit-1.0.0.jar` |

Install **either** the server mod **or** the plugin — never both. When the server-side version is used, players do not need any client mod.

---

## Features

- **Keyword trigger**: `ai ` by default, e.g. type `ai where do diamonds spawn`
- **Two modes**
  - `public`: player messages and AI replies are visible to everyone, with one shared context — player B can continue player A's topic
  - `private`: the trigger message is cancelled and replies are only shown to the asker, with a separate context per player
- **Streaming output**: SSE streaming, the asker sees a live preview in the action bar / subtitle area, then the full reply is published
- **Proactive replies**: the AI occasionally joins normal chat, gated by probability and cooldown (can be disabled)
- **Persistent context**: saved every 30 seconds, survives restarts, configurable TTL
- **Rate limiting & protection**: per-player cooldown, global concurrency, input/output length limits, format code filtering
- **Command control**: switch mode, keyword, streaming, and proactive settings at runtime; inspect limits and status
- **OpenAI-compatible API**: works with DeepSeek / OpenAI / Ollama / one-api, etc.

Feature matrix:

| Feature | Client mod | Server mod | Bukkit plugin |
|---|---|---|---|
| Keyword trigger | ✅ | ✅ | ✅ |
| Private / public mode | Private only | ✅ | ✅ |
| Streaming output | ❌ | ✅ | ✅ |
| Proactive replies | ❌ | ✅ | ✅ |
| Persistent context | ❌ | ✅ | ✅ |
| Rate limiting & filtering | ❌ | ✅ | ✅ |
| Native Paper events | — | — | ✅ (auto fallback) |

---

## Build

Requirements:

- Runtime: Java 21, Minecraft 1.21.11, Fabric Loader ≥ 0.20.1, Fabric API ≥ 0.141.6+1.21.11
- Building Fabric mods: Gradle 9.8.1 (Fabric Loom 1.19.4 requires JDK 25 to run the build; compilation targets Java 21)
- Building the plugin: JDK 21+ (`--release 21`)

Build the Fabric client / server mods:

```bash
cd ai-chat-mod      # or ai-chat-server
gradle build
# Output: build/libs/*.jar (produced by remapJar)
```

Build the Bukkit plugin:

```powershell
# Download Spigot API and Gson into ai-chat-paper/libs on first build
powershell -ExecutionPolicy Bypass -File scripts/fetch-deps.ps1

cd ai-chat-paper
gradle build
# Output: build/libs/ai-chat-bukkit-1.0.0.jar
```

> The plugin build reads Spigot API / Gson from the local `libs/` directory. Those two jars are not committed to this repository (excluded by `.gitignore`).

---

## Installation & configuration

### Fabric server mod

1. Put `ai-chat-server-1.0.0.jar` into the server's `mods/`
2. Start once, edit `config/aichat-server.json`, fill in `apiKey`
3. Run `/aichatserver reload`

Full reference: [ai-chat-server/CONFIG.md](ai-chat-server/CONFIG.md)

### Bukkit / Spigot / Paper plugin

1. Put `ai-chat-bukkit-1.0.0.jar` into `plugins/`
2. Start once, edit `plugins/AiChat/config.yml`, fill in `api-key`
3. Run `/aichat reload`

Full reference: [ai-chat-paper/CONFIG.md](ai-chat-paper/CONFIG.md)

### Fabric client mod

1. Put it into the client's `mods/` (Fabric API required)
2. Edit `config/aichat.json` and fill in `apiKey`
3. Type `ai your question` in chat; the reply is visible only to you

---

## Commands

Fabric server (OP, permission level 2):

| Command | Description |
|---|---|
| `/aichatserver reload` | Reload configuration |
| `/aichatserver mode [public\|private]` | Show / switch mode |
| `/aichatserver prefix [keyword]` | Show / change the trigger keyword |
| `/aichatserver stream [on\|off]` | Toggle streaming output |
| `/aichatserver proactive [on\|off\|chance <0-100>\|cooldown <seconds>]` | Proactive reply settings |
| `/aichatserver limits` | Show rate limits and protection settings |
| `/aichatserver clear` | Clear contexts |
| `/aichatserver status` | Show runtime status |

Bukkit plugin (permission `aichat.admin`, OP by default): replace `/aichatserver` with `/aichat`.

---

## Repository layout

```
.
├── ai-chat-mod/       # Fabric client mod
├── ai-chat-server/    # Fabric server mod (with CONFIG.md)
├── ai-chat-paper/     # Bukkit plugin (with CONFIG.md)
├── scripts/           # Build helper scripts
├── README.md          # Chinese README
├── README_EN.md       # English README
└── LICENSE
```

---

## Safety & cost

- API keys are stored only in local config files. Never commit or share them.
- AI answers may be inaccurate; use at your own risk for admin actions and broadcasts.
- Keep the default limits (5s cooldown, concurrency 4) to avoid runaway costs.
- In `private` mode messages are not broadcast to other players, but the server console may still log related debug output.

---

## License

[MIT](LICENSE)

## AI usage

AI coding assistants were used during development, including code generation and refactoring, configuration documentation, and build troubleshooting. The maintainer compiled and reviewed the code, but provides no additional guarantee regarding the correctness or fitness of AI-generated content.
