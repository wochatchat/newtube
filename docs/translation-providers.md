# 免费翻译接口

NewTube 手机端内置四个可选翻译 provider：Google、Microsoft、火山和 Google2。设置页默认使用 Google。它们都实现同一个 `TranslationEngine` 接口，返回顺序必须与输入文本一致；请求失败、响应数量不匹配或解析失败时保留原文。

## 与 Kiss Translator 的关系

这些接口的协议调研以 [Kiss Translator](https://github.com/fishjar/kiss-translator) 公开源码为主要参考，尤其是其 `src/builtin-plugins/` 和 `src/config/` 中的 endpoint、请求参数、批量格式及响应解析规则。Kiss Translator 是协议和接口来源的参考项目，NewTube 在自己的 `TranslationEngine` 抽象下重新实现了 Android provider，并没有把 Kiss 的插件代码作为运行时依赖。

当前实现对应 Kiss `dev` 分支的公开配置和实现思路。网页端内部接口可能随时限流、改协议或失效，因此这些 provider 都应保留原文回退，并且不能当作有 SLA 的官方开发者 API。

## Provider 速查

| Provider | 接口 | 批量方式 | 目标语言重点 | 复用时注意 |
| --- | --- | --- | --- | --- |
| Google（默认） | `https://translate.googleapis.com/translate_a/single` | NewTube 当前按单条请求 | `zh-CN` 等标准代码 | 网页端免费接口；解析 `sentences[*].trans` |
| Microsoft Edge | `https://edge.microsoft.com/translate/translatetext` | POST JSON 字符串数组 | `zh-CN` → `zh-Hans`；`zh-TW` → `zh-Hant` | 内部端点；校验响应数量和顺序 |
| 火山 | `https://translate.volcengine.com/crx/translate/v1/` | 每条文本单独请求 | `zh-CN`/`zh-Hans`/`zh` → `zh` | URL 必须保留尾斜杠；响应取 `translation` |
| Google2 | `https://translate-pa.googleapis.com/v1/translateHtml` | JSON 数组批量 | `zh-CN`/`zh-Hans` → `zh-CN`；繁中 → `zh-TW` | `application/json+protobuf`；支持 HTML 占位符；依赖 Kiss 公开 preset 中的共享客户端配置 |

## 请求和解析要点

### Google

请求使用 `client=gtx`、`sl=auto`、`tl=<目标语言>`、`dt=t`、`dj=1` 和 `q=<文本>`。响应是包含 `sentences` 的 JSON 对象，拼接 `sentences[*].trans` 得到译文。该实现是 NewTube 原有默认路径，复用时优先保持它作为稳定回退 provider。

### Microsoft Edge

请求：

```http
POST https://edge.microsoft.com/translate/translatetext?from=&to=zh-Hans&isEnterpriseClient=false
Content-Type: application/json
```

请求体是字符串数组，例如 `["Hello world", "Good morning"]`。响应也是数组，每项从第一条 `translations[*].text` 取译文。响应项数必须等于输入项数，否则整批失败并回退原文。

### 火山

请求体：

```json
{
  "source_language": "auto",
  "target_language": "zh",
  "text": "Hello world"
}
```

响应成功时从 `translation` 取结果，并检查 `base_resp.status_code`。当前 provider 按单条文本请求；不要把多个列表项拼接成一段，否则会破坏结果映射和缓存。未带尾斜杠的地址会产生重定向，Android 端直接使用带尾斜杠地址。

### Google2

请求头使用 `Content-Type: application/json+protobuf` 和 `X-Goog-API-Key`。请求体采用 Kiss 使用的 `translateHtml` 格式：

```json
[
  [["Hello world", "Good morning"], "auto", "zh-CN"],
  "wt_lib"
]
```

响应的第一项是译文数组，第二项是检测到的语言数组。NewTube 会校验两组数组长度、按输入顺序映射结果，并检查 `<i1>...</i1>` 等 HTML 占位符没有丢失或错位。评论中的受保护标记也会先转换为占位符，解析后恢复。

Google2 所需的共享客户端配置来自 Kiss Translator 公开 preset；它不是 NewTube 的私有 API Key，也不应写入日志、诊断信息或文档。复用到其他项目时，应把它视为可能失效的公开共享配置，并保留可替换配置和原文回退。

## 复用边界

复用到其他项目时，建议保留以下契约：

- provider 独立命名和缓存键，切换接口后不要混用旧译文；
- 批量 provider 严格校验响应数量和顺序；
- 对 429、5xx 和临时网络错误有限重试，对参数错误、风控和解析错误直接回退；
- 评论、链接、富文本或占位符翻译必须校验标记完整性；
- 不把用户文本、评论或描述发送到未在设置页说明的第三方服务；
- Google 保持默认，Microsoft 适合批量，火山适合实验性单条调用，Google2 适合需要 HTML 占位符保护的批量内容。

## NewTube 实现位置

```text
smarttubetv/src/stmobile/java/com/newtube/mobile/translate/GoogleFreeEngine.java
smarttubetv/src/stmobile/java/com/newtube/mobile/translate/MicrosoftTranslateEngine.java
smarttubetv/src/stmobile/java/com/newtube/mobile/translate/VolcengineTranslateEngine.java
smarttubetv/src/stmobile/java/com/newtube/mobile/translate/Google2TranslateEngine.java
smarttubetv/src/stmobile/java/com/newtube/mobile/translate/TranslationManager.java
```

协议解析测试位于：

```text
smarttubetv/src/test/java/com/newtube/mobile/translate/TranslationEngineProtocolTest.java
```
