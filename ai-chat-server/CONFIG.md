# AI Chat Server（Fabric 服务端模组）配置说明

适用版本：Minecraft 1.21.11 · Fabric Loader ≥ 0.20.1 · Fabric API ≥ 0.141.6+1.21.11 · Java 21

模组文件：`ai-chat-server-1.0.0.jar`

---

## 1. 安装

1. 服务端安装 Fabric Loader（0.20.1 或更高）以及 **Fabric API**。
2. 将 `ai-chat-server-1.0.0.jar` 放入服务端 `mods/` 目录。
3. 启动一次服务端，自动生成配置文件：`config/aichat-server.json`。
4. 编辑配置，填写 `apiKey`（以及按需修改 `apiUrl` / `model`）。
5. 执行 `/aichatserver reload` 或重启服务端。

> 服务端必须能访问外网 HTTPS（AI 接口地址），否则请求会超时。

---

## 2. 配置文件 `config/aichat-server.json`

文件为 UTF-8 JSON，首次启动自动创建。**不建议在游戏内修改后手动破坏 JSON 格式**：解析失败时会回退为默认值并覆盖原文件，改前请先备份。

| 字段 | 类型 | 默认值 | 说明 |
|---|---|---|---|
| `enabled` | boolean | `true` | 是否启用整个模组。`false` 时所有聊天原样放行，AI 完全不介入 |
| `publicMode` | boolean | `true` | 模式开关，见下表「两种模式」 |
| `apiUrl` | string | `https://api.deepseek.com/chat/completions` | OpenAI 兼容接口完整地址（含 `/chat/completions`） |
| `apiKey` | string | `""` | API 密钥。只保存在服务器本地，请勿泄露 |
| `model` | string | `deepseek-chat` | 模型名，需与接口服务商一致 |
| `prefix` | string | `"ai "` | 触发关键词（区分大小写）。填 `"ai "` 时玩家输入 `ai 你好` 触发 |
| `systemPrompt` | string | 见下 | 系统人设，决定 AI 的回答风格 |
| `maxHistory` | int | `10` | 每个上下文保留的消息条数（提问与回答各算一条）。越大越费 token |
| `maxTokens` | int | `512` | 单次回答最大 token 数，最小 16 |
| `temperature` | double | `0.7` | 采样温度，0~2，越大越发散 |
| `timeoutSeconds` | int | `60` | 单次请求超时秒数，最小 5 |
| `showThinking` | boolean | `true` | 是否给提问者显示灰色「正在思考…」提示 |
| `stream` | boolean | `false` | 流式输出：回答生成时在提问者动作栏实时预览，结束后再正式广播 |
| `maxInputChars` | int | `200` | 单次提问最大字数（0 = 不限制） |
| `maxOutputChars` | int | `800` | 回答最大字数，超出截断（0 = 不限制） |
| `filterFormatCodes` | boolean | `true` | 过滤回答中的 `§` 颜色符与控制字符 |
| `playerCooldownSeconds` | int | `5` | 同一玩家两次提问的最小间隔秒数（0 = 不限制） |
| `playerDailyLimit` | int | `100` | 同一玩家每日提问上限（0 = 不限制） |
| `globalConcurrency` | int | `4` | 全局同时进行的最大请求数（0 = 不限制） |
| `persistContext` | boolean | `true` | 是否把上下文持久化到 `config/aichat-context.json` |
| `contextTtlMinutes` | int | `1440` | 上下文过期时间（分钟，0 = 不过期） |
| `proactive` | boolean | `false` | 主动回答开关：普通聊天中 AI 是否偶尔插话 |
| `proactiveChance` | double | `0.05` | 主动回答概率（0~1），每条普通聊天触发一次判定。`0.05` = 5% |
| `proactiveCooldownSeconds` | int | `120` | 主动回答冷却秒数，冷却期内不会再次插话 |

默认 `systemPrompt`：

```
你是一个 Minecraft 服务器助手，回答简洁、口语化，使用中文，会被广播给全服玩家。
```

### 配置示例

DeepSeek：

```json
{
  "enabled": true,
  "publicMode": true,
  "apiUrl": "https://api.deepseek.com/chat/completions",
  "apiKey": "sk-xxxxxxxx",
  "model": "deepseek-chat",
  "prefix": "ai ",
  "systemPrompt": "你是一个 Minecraft 服务器助手，回答简洁，使用中文。",
  "maxHistory": 10,
  "maxTokens": 512,
  "temperature": 0.7,
  "timeoutSeconds": 60,
  "showThinking": true,
  "stream": false,
  "maxInputChars": 200,
  "maxOutputChars": 800,
  "filterFormatCodes": true,
  "playerCooldownSeconds": 5,
  "playerDailyLimit": 100,
  "globalConcurrency": 4,
  "persistContext": true,
  "contextTtlMinutes": 1440,
  "proactive": false,
  "proactiveChance": 0.05,
  "proactiveCooldownSeconds": 120
}
```

OpenAI：

```json
"apiUrl": "https://api.openai.com/v1/chat/completions",
"model": "gpt-4o-mini"
```

本地 Ollama（无需真实 Key，填任意非空字符串，如 `"ollama"`）：

```json
"apiUrl": "http://127.0.0.1:11434/v1/chat/completions",
"model": "qwen2.5:7b"
```

---

## 3. 两种模式

| | `publicMode = true`（公开） | `publicMode = false`（私密） |
|---|---|---|
| 玩家触发消息 | 正常广播，全服可见 | **被拦截**，其他玩家看不到 |
| AI 回答 | 全服广播 `[AI] 玩家名: 回复` | **只发给提问者本人** |
| 上下文 | **全服共享一份**，提问以「玩家名: 内容」写入 | 每个玩家**独立**上下文 |
| 适用场景 | 服务器公开问答、多人讨论 | 私下查询、避免刷屏 |

公开模式下，因为上下文共享且带玩家名，B 可以直接接着 A 的话题继续问（例如 A 问「钻石在哪层」，B 问「那下界合金呢」）。

**切换模式时会清空上下文**（切换为 public 时自动清空全部；避免公开内容串进私密对话）。

### 主动回答（AI 偶尔插话）

开启 `proactive` 后，AI 不只是被动回答问题，还会在普通聊天中偶尔主动参与讨论：

- 所有**不带前缀**的普通聊天都会写入上下文（受 `maxHistory` 限制），但只有满足条件时才会请求 AI。
- 触发条件（全部满足）：开关开启、距上次主动回答超过 `proactiveCooldownSeconds`、随机数 < `proactiveChance`、该上下文当前没有请求在进行中。
- 公开模式：插话内容全服广播；私密模式：只发给说话的那个人，使用其个人上下文。
- 主动回答失败（超时、网络错误等）会静默丢弃，不会刷屏。
- 成本提示：请求量 ≈ 聊天频率 × 概率，冷却用于兜底。建议概率 2%~5%、冷却 60~300 秒；`maxHistory` 越大越费 token。

### 流式输出

开启 `stream` 后使用 SSE 流式接口（请求体 `stream: true`）：

- 回答生成过程中，**提问者**的动作栏（物品栏上方）会实时预览已生成文本，约每 150ms 刷新一次。
- 生成结束后，完整回答仍按正常规则显示：公开模式全服广播，私密模式只发给提问者。
- 动作栏预览只给提问者看，不会打扰其他玩家。
- 流式只影响显示方式，token 消耗与一次性返回相同；接口需支持 SSE（OpenAI 兼容服务均支持）。
- 主动回答不显示动作栏预览，生成完直接广播。

### 指令开关

- `/aichatserver stream` 查看状态
- `/aichatserver stream on` / `/aichatserver stream off` 开关流式输出（立即保存并生效）

---

## 4. 指令 `/aichatserver`

需要 OP（权限等级 2）。

| 指令 | 作用 |
|---|---|
| `/aichatserver reload` | 重新读取 `config/aichat-server.json` |
| `/aichatserver mode` | 显示当前模式 |
| `/aichatserver mode public` | 切换为公开模式（全服可见、共享上下文） |
| `/aichatserver mode private` | 切换为私密模式（仅提问者可见、独立上下文） |
| `/aichatserver proactive` | 显示主动回答状态（开关、概率、冷却） |
| `/aichatserver proactive on` | 开启主动回答 |
| `/aichatserver proactive off` | 关闭主动回答 |
| `/aichatserver proactive chance <0-100>` | 设置主动回答概率（百分比） |
| `/aichatserver proactive cooldown <秒>` | 设置主动回答冷却（0~86400） |
| `/aichatserver stream` | 显示流式输出状态 |
| `/aichatserver stream on` | 开启流式输出（动作栏预览） |
| `/aichatserver stream off` | 关闭流式输出 |
| `/aichatserver limits` | 查看输入/输出长度、限流、并发与持久化设置 |
| `/aichatserver prefix` | 显示当前触发关键词 |
| `/aichatserver prefix <关键词>` | 修改触发关键词并立即保存 |
| `/aichatserver clear` | 清空所有上下文 |
| `/aichatserver status` | 查看启用状态、模式、模型、关键词 |

### 关键词带空格

`prefix` 支持任意字符串。若需要使用**带结尾空格**的关键词（如把 `ai ` 换成 `小爱 `），用引号包裹：

```
/aichatserver prefix "小爱 "
```

不带引号时，Brigadier 会去掉首尾空格，得到 `小爱`，此时输入「小爱你好」即可触发。

### 关键词建议

- 纯字母前缀（如 `ai `）建议带空格，避免 `air`、`aim` 之类误触发。
- 符号前缀（如 `!`、`.`）适合短消息场景。
- 不要使用 `/` 开头（会被当成原版指令）。

---

## 5. 行为细节

- 触发判断基于**去除格式后的纯文本**，`startsWith(prefix)` 区分大小写。
- 私密模式下，空提问（只输入前缀）会被拦截并提示，不会发到聊天。
- 每次提问会等待接口返回后一次性显示，不是逐字流式输出。
- 回答中的换行会拆成多行广播，续行缩进 3 个空格。
- 每位玩家的上下文保存在内存中，重启后由持久化文件恢复（见下）；若关闭 `persistContext` 则重启清空。
- 接口调用为异步，不阻塞服务器主线程；广播切回主线程执行。

### 限流与内容防护

- **输入上限** `maxInputChars`：超长提问会被拒绝并提示，不消耗 API 额度。
- **输出上限** `maxOutputChars`：回答超出部分截断并加省略号，写入上下文的内容同样截断。
- **格式符过滤** `filterFormatCodes`：移除 `§` 颜色符和控制字符，防止 AI 输出被用于伪造系统消息。
- **玩家冷却** `playerCooldownSeconds`：同一玩家两次提问的最小间隔，超限只提示、不发请求。
- **每日上限** `playerDailyLimit`：按自然日统计，跨日自动清零。
- **全局并发** `globalConcurrency`：同时进行的请求达到上限时直接提示「AI 正忙」，主动回答也会跳过。
- 主动回答不受玩家冷却/日限影响，但受全局并发限制。

### 上下文持久化

- 开启 `persistContext` 后，上下文会写入 `config/aichat-context.json`，每 30 秒自动落盘一次（有变更才写），停服时再强制保存一次。
- 文件结构为 `{"version":1,"sessions":{"<shared 或玩家UUID>":{"lastUsed":时间戳,"messages":[...]}}}`。
- 启动时加载未过期会话；超过 `contextTtlMinutes` 的会话自动丢弃。
- 公开模式与私密模式的会话分别以 `shared`、玩家 UUID 为键，互不影响。
- 若文件损坏，会输出日志并当作空上下文启动，不会影响服务器运行。

---

## 6. 常见问题

**Q：游戏内提示「服务器未配置 apiKey」**
A：编辑 `config/aichat-server.json` 填写 `apiKey` 后执行 `/aichatserver reload`。

**Q：提示 HTTP 401 / 403**
A：Key 错误或没有该模型权限；检查 `apiUrl`、`model` 是否与服务商匹配。

**Q：提示 HTTP 404**
A：`apiUrl` 不完整，必须包含 `/chat/completions`（部分服务商是 `/v1/chat/completions`）。

**Q：提示「响应缺少 choices」**
A：接口返回了非 OpenAI 格式（如错误 JSON）。查看完整报错文本判断原因。

**Q：一直超时**
A：服务器访问不了该接口。确认出网、DNS，或调大 `timeoutSeconds`。

**Q：玩家装了客户端版模组后，其他人看不到 AI 回答**
A：客户端版会先在本地拦截消息，服务端收不到。使用服务端版时，请让玩家移除 `mods/` 里的客户端版 `ai-chat-1.0.0.jar`。

**Q：私密模式下控制台能看到吗**
A：消息在广播前被取消，不会广播到聊天，控制台也不会显示该条聊天。

**Q：能同时装插件版吗**
A：不能。同一个服务器只装「Fabric 服务端模组」或「Bukkit 插件」其中之一，否则会回答两次。
