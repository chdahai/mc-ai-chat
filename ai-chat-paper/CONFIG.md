# AiChat（Bukkit / Spigot / Paper 插件）配置说明

适用版本：Spigot / Paper 1.21.x（编译目标 Spigot API 1.21.11）· Java 21

插件文件：`ai-chat-bukkit-1.0.0.jar`

---

## 1. 安装

1. 将 `ai-chat-bukkit-1.0.0.jar` 放入服务器 `plugins/` 目录。
2. 启动服务器，自动生成 `plugins/AiChat/config.yml`。
3. 编辑配置，填写 `api-key`（以及按需修改 `api-url` / `model`）。
4. 执行 `/aichat reload` 或重启服务器。

> 服务器必须能访问外网 HTTPS（AI 接口地址），否则请求会超时。

---

## 2. 配置文件 `plugins/AiChat/config.yml`

| 字段 | 类型 | 默认值 | 说明 |
|---|---|---|---|
| `enabled` | boolean | `true` | 是否启用整个插件。`false` 时聊天原样放行 |
| `public-mode` | boolean | `true` | 模式开关，见下表「两种模式」 |
| `api-url` | string | `https://api.deepseek.com/chat/completions` | OpenAI 兼容接口完整地址 |
| `api-key` | string | `""` | API 密钥，只保存在服务器本地 |
| `model` | string | `deepseek-chat` | 模型名，需与服务商一致 |
| `prefix` | string | `"ai "` | 触发关键词（区分大小写） |
| `system-prompt` | string | 见下 | 系统人设 |
| `max-history` | int | `10` | 每个上下文保留的消息条数（提问与回答各算一条） |
| `max-tokens` | int | `512` | 单次回答最大 token，最小 16 |
| `temperature` | double | `0.7` | 采样温度，0~2 |
| `timeout-seconds` | int | `60` | 单次请求超时秒数，最小 5 |
| `show-thinking` | boolean | `true` | 是否给提问者显示「正在思考…」 |
| `stream` | boolean | `false` | 流式输出：回答生成时在提问者屏幕副标题区域实时预览，结束后再正式广播 |
| `proactive` | boolean | `false` | 主动回答开关：普通聊天中 AI 是否偶尔插话 |
| `proactive-chance` | double | `0.05` | 主动回答概率（0~1），每条普通聊天判定一次。`0.05` = 5% |
| `proactive-cooldown-seconds` | int | `120` | 主动回答冷却秒数 |
| `max-input-chars` | int | `200` | 单次提问最大字数（0 = 不限制） |
| `max-output-chars` | int | `800` | 回答最大字数，超出截断（0 = 不限制） |
| `filter-format-codes` | boolean | `true` | 过滤回答中的 `§` 颜色符与控制字符 |
| `player-cooldown-seconds` | int | `5` | 同一玩家两次提问的最小间隔秒数（0 = 不限制） |
| `player-daily-limit` | int | `100` | 同一玩家每日提问上限（0 = 不限制） |
| `global-concurrency` | int | `4` | 全局同时进行的最大请求数（0 = 不限制） |
| `persist-context` | boolean | `true` | 上下文持久化到 `plugins/AiChat/context.json` |
| `context-ttl-minutes` | int | `1440` | 上下文过期时间（分钟，0 = 不过期） |

默认 `system-prompt`：

```
你是一个 Minecraft 服务器助手，回答简洁、口语化，使用中文，回答会被广播给全服玩家。
```

### 完整示例

```yaml
enabled: true
public-mode: true

api-url: "https://api.deepseek.com/chat/completions"
api-key: "sk-xxxxxxxx"
model: "deepseek-chat"

prefix: "ai "

system-prompt: "你是一个 Minecraft 服务器助手，回答简洁，使用中文。"

max-history: 10
max-tokens: 512
temperature: 0.7
timeout-seconds: 60
show-thinking: true

stream: false
proactive: false
proactive-chance: 0.05
proactive-cooldown-seconds: 120

max-input-chars: 200
max-output-chars: 800
filter-format-codes: true

player-cooldown-seconds: 5
player-daily-limit: 100
global-concurrency: 4

persist-context: true
context-ttl-minutes: 1440
```

其他服务商：

```yaml
# OpenAI
api-url: "https://api.openai.com/v1/chat/completions"
model: "gpt-4o-mini"

# 本地 Ollama（api-key 填任意非空值，如 ollama）
api-url: "http://127.0.0.1:11434/v1/chat/completions"
model: "qwen2.5:7b"
```

> YAML 含中文时请保存为 UTF-8。

---

## 3. 两种模式

| | `public-mode: true`（公开） | `public-mode: false`（私密） |
|---|---|---|
| 玩家触发消息 | 正常广播，全服可见 | **被取消**，其他玩家看不到 |
| AI 回答 | 全服广播 `[AI] 玩家名: 回复` | **只发给提问者本人** |
| 上下文 | **全服共享一份**，提问以「玩家名: 内容」写入 | 每个玩家**独立**上下文 |
| 适用场景 | 全服问答、多人讨论 | 私下查询、避免刷屏 |

公开模式共享上下文并附带玩家名，所以 A 问完「钻石在哪层」后，B 可以直接问「那下界合金呢」，AI 能接上话题。

**切换为 public 时会清空所有上下文**；私密模式下各玩家的历史会保留。

### 主动回答（AI 偶尔插话）

开启 `proactive` 后，AI 会在普通聊天中偶尔主动参与讨论：

- 所有**不带前缀**的普通聊天都会写入上下文（受 `max-history` 限制），满足条件时才请求 AI。
- 触发条件（全部满足）：开关开启、距上次主动回答超过 `proactive-cooldown-seconds`、随机数 < `proactive-chance`、该上下文没有请求在进行中。
- 公开模式：插话全服广播；私密模式：只发给说话者本人，使用其个人上下文。
- 主动回答失败会静默丢弃，不刷屏。
- 成本提示：请求量 ≈ 聊天频率 × 概率，建议概率 2%~5%、冷却 60~300 秒。

### 流式输出

开启 `stream` 后使用 SSE 流式接口（请求体 `stream: true`）：

- 回答生成过程中，**提问者**的屏幕副标题区域（准星下方）会实时预览已生成文本，约每 150ms 刷新一次。
- 生成结束后，完整回答按正常规则显示：公开模式全服广播，私密模式只发给提问者。
- 动作栏预览只给提问者看，不会打扰其他玩家。
- 流式只影响显示方式，token 消耗与一次性返回相同；接口需支持 SSE。
- 主动回答不显示动作栏预览，生成完直接广播。

### 指令开关

- `/aichat stream` 查看状态
- `/aichat stream on` / `/aichat stream off` 开关流式输出（立即保存并生效）

---

## 4. 指令 `/aichat`

权限：`aichat.admin`（默认仅 OP）。

| 指令 | 作用 |
|---|---|
| `/aichat reload` | 重新读取 `config.yml` |
| `/aichat mode` | 显示当前模式 |
| `/aichat mode public` | 切换为公开模式 |
| `/aichat mode private` | 切换为私密模式 |
| `/aichat proactive` | 显示主动回答状态（开关、概率、冷却） |
| `/aichat proactive on` | 开启主动回答 |
| `/aichat proactive off` | 关闭主动回答 |
| `/aichat proactive chance <0-100>` | 设置主动回答概率（百分比） |
| `/aichat proactive cooldown <秒>` | 设置主动回答冷却（0~86400） |
| `/aichat stream` | 显示流式输出状态 |
| `/aichat stream on` | 开启流式输出（副标题预览） |
| `/aichat stream off` | 关闭流式输出 |
| `/aichat limits` | 查看输入/输出长度、限流、并发与持久化设置 |
| `/aichat prefix` | 显示当前触发关键词 |
| `/aichat prefix <关键词>` | 修改关键词并保存 |
| `/aichat clear` | 清空所有上下文 |
| `/aichat status` | 查看启用状态、模式、模型、关键词 |

带占位符的指令支持 Tab 补全。

### 关键词带空格

命令参数以空格分隔。如需**结尾带空格**的关键词（如 `小爱 `），用引号包裹：

```
/aichat prefix "小爱 "
```

不带引号会得到 `小爱`，此时「小爱你好」即可触发。

### 关键词建议

- 字母前缀建议带空格（`ai `），避免 `air`、`aim` 误触发。
- 符号前缀（`!`、`.`）适合短消息。
- 不要用 `/` 开头（会被当成原版指令）。

---

## 5. 行为细节

- 聊天监听在异步线程（`AsyncPlayerChatEvent`，优先级 LOWEST），HTTP 请求本身异步，广播切回主线程执行。
- 触发判断为纯文本 `startsWith(prefix)`，区分大小写。
- 私密模式下只输入前缀不发内容，会被取消并提示，不进入聊天。
- 回答一次性返回（非流式），换行拆成多条消息，续行缩进 3 个空格。
- 上下文仅存内存，服务器重启后清空。
- 上下文默认持久化到 `plugins/AiChat/context.json`，每 30 秒自动保存（有变更才写），停服时强制保存；开启 `persist-context` 时重启可恢复未过期会话。
- 控制台会同步收到公开模式的广播（去掉颜色符）。

### 限流与内容防护

- **输入上限** `max-input-chars`：超长提问直接拒绝，不消耗 API 额度。
- **输出上限** `max-output-chars`：超出截断并加省略号，写入上下文的内容同样截断。
- **格式符过滤** `filter-format-codes`：移除 `§` 颜色符和控制字符，防止伪造系统消息。
- **玩家冷却** `player-cooldown-seconds`：同一玩家提问最小间隔。
- **每日上限** `player-daily-limit`：按自然日统计，跨日清零。
- **全局并发** `global-concurrency`：并发已满时提示「AI 正忙」，主动回答也会跳过。

### 上下文持久化

- 文件：`plugins/AiChat/context.json`，结构为 `{"version":1,"sessions":{...}}`。
- 只加载未超过 `context-ttl-minutes` 的会话；过期会话在下次保存时被清理。
- 文件损坏时会记录日志并以空上下文启动。

### Paper 事件适配

- 检测到 `io.papermc.paper.event.player.AsyncChatEvent` 时优先注册 Paper 原生事件。
- 未检测到（Spigot 或旧版 Paper）时自动回退 `AsyncPlayerChatEvent`。
- 两者只会注册一个，不会重复回答；控制台启动日志会显示当前使用的模式。

---

## 6. 常见问题

**Q：启动提示「尚未配置 api-key」**
A：编辑 `plugins/AiChat/config.yml` 填写 `api-key` 后执行 `/aichat reload`。

**Q：提示 HTTP 401 / 403**
A：Key 错误或无模型权限；核对 `api-url` 与 `model`。

**Q：提示 HTTP 404**
A：`api-url` 不完整，必须包含 `/chat/completions`（可能是 `/v1/chat/completions`）。

**Q：提示「响应缺少 choices」**
A：接口返回非 OpenAI 格式。查看报错里的响应片段。

**Q：一直超时**
A：服务器无法访问该接口，检查出网/DNS，或调大 `timeout-seconds`。

**Q：玩家装了客户端版 Fabric 模组，其他人看不到 AI 回答**
A：客户端会先在本地拦截。使用插件版时请让玩家移除客户端模组 `ai-chat-1.0.0.jar`。

**Q：私密模式下控制台能看到聊天吗**
A：消息被取消，不会广播，控制台也看不到该条聊天。

**Q：Paper 上能用吗**
A：可以。插件使用 Spigot 传统 `AsyncPlayerChatEvent`，Paper 会触发兼容事件。若你的服务端版本不再触发该事件（聊天完全无响应），请联系作者改用 `AsyncChatEvent`。

**Q：能同时装 Fabric 服务端模组吗**
A：不能。Fabric 服务端与 Bukkit 插件二选一，否则会回答两次。

**Q：中文乱码**
A：保存 `config.yml` 时使用 UTF-8 编码；插件本身已按 UTF-8 读取。
