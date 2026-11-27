# MC AI Chat

中文 | [English](README_EN.md)

> **AI 声明**：本项目为 AI 辅助开发项目。代码、重构与文档均在 AI 编程助手参与下完成，并由维护者构建与检查。仍可能存在缺陷，请自行评估后在正式服务器使用。

Minecraft 聊天 AI 三件套：在游戏聊天里用关键词触发 AI 回答，支持流式输出、主动插话、上下文持久化与限流防护。

| 组件 | 目录 | 适用场景 | 产物 |
|---|---|---|---|
| Fabric 客户端模组 | `ai-chat-mod/` | 单人 / 局域网，仅自己可见 | `ai-chat-1.0.0.jar` |
| Fabric 服务端模组 | `ai-chat-server/` | Fabric 服务器，全服可用 | `ai-chat-server-1.0.0.jar` |
| Bukkit 插件 | `ai-chat-paper/` | Spigot / Paper 服务器 | `ai-chat-bukkit-1.0.0.jar` |

服务端模组与插件**二选一**安装，不要同时装；服务器使用服务端版本时，玩家不需要装客户端模组。

---

## 功能

- **关键词触发**：默认 `ai `，例如聊天输入 `ai 钻石在哪层`
- **两种模式**
  - `public`：玩家发言与 AI 回答全服可见，全服共享上下文，B 可以接着 A 的话题聊
  - `private`：拦截发言、回答仅提问者可见，每人独立上下文
- **流式输出**：SSE 实时生成，提问者在动作栏 / 副标题区域看到预览，结束后正式广播
- **主动回答**：普通聊天中按概率与冷却让 AI 主动插话（可关）
- **上下文持久化**：每 30 秒自动落盘，重启不丢，可配置 TTL
- **限流与防护**：玩家冷却、全局并发、输入/输出长度限制、颜色符过滤
- **指令管理**：在线切换模式、关键词、流式、主动回答，查看限制与状态
- **OpenAI 兼容接口**：DeepSeek / OpenAI / Ollama / one-api 等均可

功能矩阵：

| 功能 | 客户端模组 | 服务端模组 | Bukkit 插件 |
|---|---|---|---|
| 关键词触发 | ✅ | ✅ | ✅ |
| 私密 / 公开模式 | 仅私密 | ✅ | ✅ |
| 流式输出 | ❌ | ✅ | ✅ |
| 主动回答 | ❌ | ✅ | ✅ |
| 上下文持久化 | ❌ | ✅ | ✅ |
| 限流与内容防护 | ❌ | ✅ | ✅ |
| Paper 原生事件 | — | — | ✅（自动回退） |

---

## 构建

环境要求：

- 运行模组：Java 21、Minecraft 1.21.11、Fabric Loader ≥ 0.20.1、Fabric API ≥ 0.141.6+1.21.11
- 构建 Fabric 模组：Gradle 9.8.1（Fabric Loom 1.19.4 需要 JDK 25 运行构建，编译目标 Java 21）
- 构建插件：JDK 21+（`--release 21`）

构建 Fabric 客户端 / 服务端模组：

```bash
cd ai-chat-mod      # 或 ai-chat-server
gradle build
# 产物：build/libs/*.jar（使用 remapJar 输出）
```

构建 Bukkit 插件：

```powershell
# 首次构建先下载 Spigot API 与 Gson 到 ai-chat-paper/libs
powershell -ExecutionPolicy Bypass -File scripts/fetch-deps.ps1

cd ai-chat-paper
gradle build
# 产物：build/libs/ai-chat-bukkit-1.0.0.jar
```

> 插件构建使用本地 `libs/` 下的 Spigot API / Gson，仓库不包含这两个 jar（已在 `.gitignore` 中排除）。

---

## 安装与配置

### Fabric 服务端模组

1. 将 `ai-chat-server-1.0.0.jar` 放入服务端 `mods/`
2. 启动一次，编辑 `config/aichat-server.json`，填写 `apiKey`
3. 执行 `/aichatserver reload`

详细配置：[ai-chat-server/CONFIG.md](ai-chat-server/CONFIG.md)

### Bukkit / Spigot / Paper 插件

1. 将 `ai-chat-bukkit-1.0.0.jar` 放入 `plugins/`
2. 启动一次，编辑 `plugins/AiChat/config.yml`，填写 `api-key`
3. 执行 `/aichat reload`

详细配置：[ai-chat-paper/CONFIG.md](ai-chat-paper/CONFIG.md)

### Fabric 客户端模组

1. 放入客户端 `mods/`（需 Fabric API）
2. 编辑 `config/aichat.json` 填写 `apiKey`
3. 聊天输入 `ai 你的问题`，回答仅本地可见

---

## 指令速查

Fabric 服务端（OP，权限等级 2）：

| 指令 | 说明 |
|---|---|
| `/aichatserver reload` | 重载配置 |
| `/aichatserver mode [public\|private]` | 查看 / 切换模式 |
| `/aichatserver prefix [关键词]` | 查看 / 修改触发词 |
| `/aichatserver stream [on\|off]` | 流式输出开关 |
| `/aichatserver proactive [on\|off\|chance <0-100>\|cooldown <秒>]` | 主动回答设置 |
| `/aichatserver limits` | 查看限流与防护设置 |
| `/aichatserver clear` | 清空上下文 |
| `/aichatserver status` | 查看运行状态 |

Bukkit 插件（权限 `aichat.admin`，默认 OP）：将上面的 `/aichatserver` 换成 `/aichat` 即可。

---

## 目录结构

```
.
├── ai-chat-mod/       # Fabric 客户端模组
├── ai-chat-server/    # Fabric 服务端模组（含 CONFIG.md）
├── ai-chat-paper/     # Bukkit 插件（含 CONFIG.md）
├── scripts/           # 构建辅助脚本
├── README.md
└── LICENSE
```

---

## 安全与成本

- API Key 只保存在服务器/客户端本地配置文件，请勿提交到仓库或分享。
- AI 回答可能不准确，管理指令与广播内容请自行承担风险。
- 建议保持默认限流（冷却 5 秒、并发 4），避免费用失控。
- `private` 模式下消息不会广播给其他玩家，但服务器后台仍可能记录相关调试日志。

---

## 许可证

[MIT](LICENSE)

## AI 使用说明

本项目在开发过程中使用了 AI 编程助手，包括但不限于：代码生成与重构、配置文档撰写、构建问题排查。维护者对提交的代码进行了编译与检查，但不对 AI 生成内容的正确性与适用性作额外保证。
