<div align="center">

# 星语 (XingYu)

纯本机运行的 Android AI 角色聊天客户端。无需中间后端，所有配置、对话记录、长期记忆与日志均存储在设备本地。

<p>
  <a href="https://github.com/Kasariyana/xingyu/releases/latest">
    <img src="https://img.shields.io/badge/Release-v1.4.0-4F46E5?style=flat-square&logo=github" alt="Release v1.4.0" />
  </a>
  <img src="https://img.shields.io/badge/Platform-Android%207.0%2B%20(arm64--v8a)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android" />
  <img src="https://img.shields.io/badge/Language-Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Local%20RAG-ONNX%20Runtime-005CED?style=flat-square" alt="ONNX Runtime" />
  <img src="https://img.shields.io/badge/Storage-Local%20SQLite-64748B?style=flat-square" alt="Local SQLite" />
</p>

<p>
  <a href="#功能概览">功能概览</a> ·
  <a href="#系统架构">系统架构</a> ·
  <a href="#模块说明">模块说明</a> ·
  <a href="#安装与配置">安装与配置</a> ·
  <a href="#本地构建">本地构建</a>
</p>

</div>

---

## 项目简介

**星语 (XingYu)** 是一个独立运行的 Android 原生客户端，直接从手机端调用用户自行配置的各类大模型 API 或本机离线推理模型。应用面向多角色长期对话场景，在客户端本地实现了角色卡管理、长期记忆检索、情绪与日程状态模拟、语音交互以及用量与日志观测。

---

## 功能概览

| 模块 | 主要能力 |
| :--- | :--- |
| **模型与供应商管理** | 支持多渠道 LLM / TTS / ASR / 生图 / 联网搜索 / 向量 / 重排序；单渠道多模型独立参数；自动解析路由视觉能力声明 |
| **角色卡系统** | 独立人设、外貌描述、回复规则、示例对话、模型与音色绑定；支持 SillyTavern (PNG / JSON) 角色卡导入导出与对话式辅助创建 |
| **长期记忆 (Local RAG)** | 内置 ONNX Runtime 支持本地中文向量与重排序；按自然日不跨天总结、睡前自动总结、日期精准检索、艾宾浩斯衰减与定期自动备份 |
| **情绪与日程机制** | PAD 三维情绪状态（5 档影响强度、自动衰减回弹、极端负面情绪阻断与破冰）；逐小时每日日程、状态延时回复、睡眠免打扰与拍一拍叫醒 |
| **语音与多模态** | 支持本机离线 Vosk 语音识别、系统离线 TTS、小米 MiMo 2.5 TTS（动态情绪语气映射）、实时语音通话及情境自动语音回复 |
| **聊天与探索** | 多选分段规则与最小字数保护、超长文本折叠阅读（支持 LLM 自动命名导出 `.txt`）、原比例图片展示与画廊预览、星圈动态、独立搜索与生图 |
| **技能与可观测性** | 内置定时提醒、待办、天气、网页抓取及自定义 Prompt / HTTP 技能；提供 24h / 周 / 月 / 总用量统计仪表盘与 7 日滚动分级日志 |

---

## 系统架构

```mermaid
flowchart LR
    U["用户输入（文字 / 语音 / 图片）"] --> G["状态判定<br/>情绪阻断 · 日程延时 · 拍一拍清醒"]
    G --> CTX["本地上下文构建"]
    subgraph CTX["端侧引擎（无后端）"]
        M["长期记忆引擎<br/>ONNX BGE + MiniLM + 日期检索"]
        P["PAD 三维情绪"]
        S["每日日程"]
        K["技能与联网搜索"]
    end
    CTX --> LLM["LLM 推理"]
    LLM --> OUT["后处理与输出"]
    subgraph OUT["输出与记录"]
        SP["分段发送 / 长文折叠"]
        VT["情境语音 / MiMo 2.5 TTS"]
        BG["日终记忆总结 · 主动消息 · 星圈"]
        OB["用量统计 · 7日分级日志"]
    end
```

---

## 模块说明

<details>
<summary><b>1. 供应商与端侧离线模型</b></summary>

- **LLM**：预置 DeepSeek（默认 `deepseek-flash`）、OpenAI、Gemini、通义千问、智谱 GLM、OpenRouter、Ollama 及自定义 OpenAI 兼容接口；拉取 `/models` 时优先按接口声明识别视觉能力，未声明时按模型 ID 规则推断。
- **TTS**：默认内置 Android 系统离线 TTS；适配小米 MiMo 2.5 TTS（内置官方 9 款音色与基于情绪/日程的动态风格映射）及标准 `/audio/speech` 接口。
- **ASR**：内置本机离线 Vosk 中文模型（按需下载）与在线 Whisper / SenseVoice 渠道，支持按住说话转文字及语音通话打断。
- **Embedding & Rerank**：集成 `onnxruntime-android`，可按需下载量化版 `bge-small-zh-v1.5` 与 `ms-marco-MiniLM-L6-v2` 在本机离线运行，也支持切换在线 API。
- **生图与搜索**：支持常见 OpenAI 兼容生图接口与 Tavily / SearXNG 检索，既可在聊天中按需调用，也可在「探索」页独立使用。

</details>

<details>
<summary><b>2. 分段回复、长文折叠与情境语音</b></summary>

- **分段策略**：支持多选组合「句末标点 / 单换行 / 空行 / 自定义分隔符」，内置最小字数保护（默认 30 字，优先级高于标点规则）与分段发送延迟。
- **超长文本处理**：超过设定阈值（默认 350 字）的回复不分段，以气泡显示前 100 字与右下角展开图标；点击进入全文阅读弹窗，支持复制全文或由 LLM 生成标题并导出 `.txt` 至 `Download/XingYu`。
- **情境语音回复**：每个角色可独立配置「关闭 / 智能情境随机 / 始终语音」。智能模式下按日程场景、PAD 情绪与多轮状态惯性整轮统一输出语音或文字，超过 100 字自动走文字。

</details>

<details>
<summary><b>3. 情绪、日程、主动消息与星圈</b></summary>

- **PAD 情绪**：支持调节性格基线、自然回弹半衰期、单轮步长限制与 5 档影响强度（对应 5 套内置情绪注入提示词）；开启情绪阻断后，极度负面情绪下会按概率暂不回复，道歉/安抚词或连续多条消息可解除阻断。
- **每日日程**：按人设与记忆生成逐小时状态（空闲 / 忙碌 / 睡眠），忙碌时在设定区间内随机延迟回复，睡眠时延后至醒来；支持「拍一拍」叫醒并设置再次入睡时长（默认 15 分钟）。
- **星圈**：角色按日程与状态主动发布动态（可开关自动配图），支持点赞评论，动态与互动记录同步写入长期记忆。

</details>

<details>
<summary><b>4. 长期记忆、用量统计与运行日志</b></summary>

- **长期记忆**：按自然日分批总结不跨天（默认满 20 轮或睡前自动触发）；向量编码与检索均携带完整年份日期 `yyyy-MM-dd`，解析“昨天 / X月X日”等表达时自动匹配最近已发生年份；支持按周自动备份与恢复。
- **用量统计（`设置 → 用量统计`）**：按 `24小时 / 近7天 / 近30天 / 总计` 统计 Token 消耗、调用次数、成功率、语音/生图次数与平均耗时，提供趋势柱状图及按模型、按会话两个维度的占比分布。
- **运行日志（`设置 → 运行日志`）**：支持 `DEBUG / INFO / WARN / ERROR / 关闭` 五档级别，按日滚动保存 7 天并自动清理过期文件，写入时自动脱敏 API Key。

</details>

---

## 安装与配置

1. 从 [Releases](https://github.com/Kasariyana/xingyu/releases/latest) 下载 `xingyu-v1.4.0-release.apk`（仅含 `arm64-v8a`，约 28.7 MB）。
2. 首次启动会进入 4 步初始化引导（LLM → 语音识别 → 语音合成 → 向量与重排序），每一步均可跳过或稍后在「我 → 设置」中修改。
3. 应用内置一个默认角色卡「林星晚」，也可通过右上角 `+` 号新建或导入角色卡。

---

## 本地构建

环境要求：JDK 21、Android SDK 34、Gradle 8.9（项目已包含 Wrapper）。

```bash
git clone https://github.com/Kasariyana/xingyu.git
cd xingyu

# 构建 Debug APK
./gradlew :app:assembleDebug

# 构建签名 Release APK（需自备 keystore 并设置密码环境变量）
export XY_STORE_PASS="your_keystore_password"
export XY_KEY_PASS="your_key_password"
./gradlew :app:assembleRelease
```

---

## 技术栈

- **基础框架**：Kotlin · AndroidX · SQLite (WAL)
- **端侧推理**：ONNX Runtime Android · Vosk Android
- **网络与渲染**：OkHttp 4 · Glide · Markwon

---

Author: **kasariyana** · [https://github.com/Kasariyana/xingyu](https://github.com/Kasariyana/xingyu)
