<div align="center">

# 星语 (XingYu)

纯本机运行的 Android AI 角色聊天客户端，无需自建后端，配置、聊天记录与长期记忆均保存在本地。

<p>
  <a href="https://github.com/Kasariyana/xingyu/releases/latest">
    <img src="https://img.shields.io/badge/Release-v1.4.0-4F46E5?style=flat-square&logo=github" alt="Release v1.4.0" />
  </a>
  <img src="https://img.shields.io/badge/Platform-Android%207.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android" />
  <img src="https://img.shields.io/badge/Language-Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Local%20RAG-ONNX%20Runtime-005CED?style=flat-square" alt="ONNX Runtime" />
</p>

<p>
  <a href="#主要功能">主要功能</a> ·
  <a href="#架构概览">架构概览</a> ·
  <a href="#功能说明">功能说明</a> ·
  <a href="#安装与使用">安装与使用</a> ·
  <a href="#本地构建">本地构建</a>
</p>

</div>

---

## 项目简介

**星语 (XingYu)** 是一个原生 Android 客户端，直接由手机端连接你自行配置的大模型 API 或本机离线模型，面向多角色日常对话场景，提供角色卡管理、长期记忆、情绪与日程模拟、语音交互以及基础的用量统计与日志查看。

---

## 主要功能

| 模块 | 说明 |
| :--- | :--- |
| **多供应商接入** | 支持配置多个 LLM、TTS、ASR、生图、联网搜索、向量与重排序渠道，支持为单个模型配置参数 |
| **角色卡管理** | 独立配置人设、外貌描述、回复规则、模型与音色；兼容 SillyTavern (`PNG` / `JSON`) 角色卡导入导出，支持对话式辅助创建 |
| **长期记忆** | 集成 ONNX Runtime 支持本机离线向量与重排序（也可切换在线 API），自动整理对话记忆并支持按日期检索与自动备份 |
| **情绪与日程** | 基于 PAD 模型维护角色情绪状态；结合人设与记忆生成每日日程，支持忙碌延迟回复、睡眠免打扰与主动消息 |
| **语音交互** | 支持本机离线 Vosk / 在线 ASR 语音输入、系统离线 TTS 与小米 MiMo 2.5 TTS，支持语音通话和按情境自动语音回复 |
| **对话与动态** | 支持消息分段发送、长文折叠查看与导出、工具调用（联网搜索 / 生图 / 自定义技能）以及角色动态（星圈）互动 |
| **统计与日志** | 提供按模型与会话分类的用量统计，以及可调级别、7 天滚动清理的本地运行日志 |

---

## 架构概览

```mermaid
flowchart LR
    U["用户输入（文字 / 语音 / 图片）"] --> G["状态检查<br/>情绪 · 日程延时"]
    G --> CTX["本地上下文组装"]
    subgraph CTX["本地引擎"]
        M["长期记忆<br/>ONNX 向量 + 重排序"]
        P["PAD 情绪状态"]
        S["每日日程"]
        K["联网搜索 / 技能"]
    end
    CTX --> LLM["LLM 接口"]
    LLM --> OUT["消息输出与后台任务"]
    subgraph OUT["输出与记录"]
        SP["分段发送 / 长文折叠"]
        VT["TTS 语音合成"]
        BG["记忆总结 · 主动对话 · 动态"]
        OB["用量统计 · 本地日志"]
    end
```

---

## 功能说明

<details>
<summary><b>1. 模型供应商与离线推理</b></summary>

- **LLM**：预置 DeepSeek、OpenAI、Gemini、通义千问、智谱 GLM、OpenRouter、Ollama 及自定义 OpenAI 兼容接口，支持自动拉取模型列表与视觉识别支持。
- **TTS**：默认使用 Android 系统离线 TTS；支持小米 MiMo 2.5 TTS（内置官方音色，可开启基于当前情绪与日程的自动语气切换）以及标准 `/audio/speech` 接口。
- **ASR**：支持本机离线 Vosk 中文模型（按需下载）与在线 Whisper / SenseVoice 接口。
- **向量与重排序**：内置 `onnxruntime-android`，可按需下载量化版 `bge-small-zh-v1.5` 与 `ms-marco-MiniLM-L6-v2` 离线运行，也可切换为在线 API。
- **搜索与生图**：支持 Tavily / SearXNG 联网检索及 OpenAI 兼容生图接口，可在对话中由模型按需触发，也可在探索页手动使用。

</details>

<details>
<summary><b>2. 对话体验与语音策略</b></summary>

- **分段与长文**：支持按标点、换行或自定义分隔符将回复拆分为多条气泡发送，并可配置发送间隔；超过设定字数阈值的长文本会折叠显示，点击可展开阅读或保存为 `.txt`。
- **情境语音**：每个角色可独立设置为「关闭 / 智能情境 / 始终语音」，智能模式下会根据当前日程和情绪自动决定整轮回复使用语音还是文字，长回复默认回退为文字。

</details>

<details>
<summary><b>3. 情绪、日程与动态</b></summary>

- **PAD 情绪**：维护愉悦度、唤醒度与支配度三个维度，支持调整性格基线、自然回弹速度和情绪对回复的影响档位（5 档可选）；开启情绪阻断后，极度负面状态下会暂不回复。
- **每日日程**：根据角色设定与近期记忆生成逐小时状态（空闲 / 忙碌 / 睡眠），忙碌时随机延迟回复，睡眠时延后回复，支持拍一拍叫醒并设置再次入睡时长。
- **星圈**：角色可根据自身日程与状态主动发布动态（可选自动配图），支持点赞和评论，动态内容会同步记录到长期记忆。

</details>

<details>
<summary><b>4. 长期记忆、用量与日志</b></summary>

- **长期记忆**：达到设定对话轮数或每日结束时自动总结写入本地 SQLite，向量检索结合日期标签与衰减权重，支持手动管理与定期自动备份。
- **用量统计（`设置 → 用量统计`）**：按 `24小时 / 近7天 / 近30天 / 总计` 统计 Token 消耗、请求次数、成功率与耗时，支持按模型和按会话查看占比。
- **运行日志（`设置 → 运行日志`）**：支持 `DEBUG / INFO / WARN / ERROR / 关闭` 五档级别，按日滚动保留 7 天，自动脱敏 API Key。

</details>

---

## 安装与使用

1. 前往 [Releases](https://github.com/Kasariyana/xingyu/releases/latest) 下载最新安装包（`arm64-v8a`）。
2. 首次打开会进入 4 步初始化引导（LLM → 语音识别 → 语音合成 → 向量与重排序），各步骤均可跳过，后续在「我 → 设置」中修改。
3. 应用内置默认角色卡，也可通过右上角 `+` 号新建或导入已有角色卡。

---

## 本地构建

环境要求：JDK 21、Android SDK 34、Gradle 8.9（仓库已包含 Gradle Wrapper）。

```bash
git clone https://github.com/Kasariyana/xingyu.git
cd xingyu

# 构建 Debug APK
./gradlew :app:assembleDebug

# 构建签名 Release APK（需自行准备 keystore 并传入密码）
export XY_STORE_PASS="your_keystore_password"
export XY_KEY_PASS="your_key_password"
./gradlew :app:assembleRelease
```

---

## 技术栈

- **客户端**：Kotlin · AndroidX · SQLite (WAL)
- **端侧推理**：ONNX Runtime Android · Vosk Android
- **网络与渲染**：OkHttp 4 · Glide · Markwon

---

Author: **kasariyana** · [https://github.com/Kasariyana/xingyu](https://github.com/Kasariyana/xingyu)
