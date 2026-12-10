<div align="center">

# 星语 (XingYu)

面向多角色长期对话与拟真陪伴场景的 Android 原生 AI 客户端。

<p>
  <a href="https://github.com/Kasariyana/xingyu/releases/latest">
    <img src="https://img.shields.io/badge/Release-v1.4.0-4F46E5?style=flat-square&logo=github" alt="Release v1.4.0" />
  </a>
  <img src="https://img.shields.io/badge/Platform-Android%207.0%2B%20(arm64--v8a)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android" />
  <img src="https://img.shields.io/badge/Language-Kotlin%201.9-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Inference-ONNX%20Runtime%20%7C%20Vosk-005CED?style=flat-square" alt="ONNX Runtime & Vosk" />
</p>

<p>
  <a href="#核心功能">核心功能</a> ·
  <a href="#系统架构">系统架构</a> ·
  <a href="#技术栈">技术栈</a> ·
  <a href="#构建与运行">构建与运行</a>
</p>

</div>

---

## 核心功能

### 1. 多模态与模型路由
- **多供应商接入**：支持 LLM、TTS、ASR、图像生成、联网搜索、Embedding 与 Rerank 渠道的统一管理；LLM 与生图渠道支持单渠道多模型配置及单模型独立推理参数（Temperature、Max Tokens、Top P、Penalty）。
- **模型能力声明**：自动识别并支持手动配置模型的视觉（Vision）、推理（Thinking）、工具调用（Tools）与联网能力。
- **语音交互**：支持本机离线 Vosk 与在线 ASR 语音转写、Android 系统 TTS / 小米 MiMo 2.5 TTS（支持基于情绪与日程的动态风格映射）/ OpenAI 兼容 TTS，提供实时语音通话及按情境自动切换的语音回复策略。

### 2. 角色系统与长期记忆
- **角色卡管理**：每个角色可独立配置身份设定、外貌描述、回复规则、示例对话、模型与音色绑定，兼容 SillyTavern（`PNG` / `JSON`）角色卡导入导出，支持对话式辅助生成角色卡。
- **混合检索长期记忆（RAG）**：支持 ONNX Runtime 端侧推理（`bge-small-zh-v1.5` 量化向量 + `ms-marco-MiniLM-L6-v2` 重排序）或在线 API；实现多维度加权召回（语义相似度、关键词、重要度、时效性）、日期感知检索、记忆演进覆盖、艾宾浩斯遗忘衰减与定期自动备份，支持按角色独立开关与自定义总结提示词。

### 3. 拟真状态引擎
- **PAD 三维情绪模型**：维护愉悦度（P）、唤醒度（A）与支配度（D），支持性格基线、自然回弹半衰期、单轮步长限制、5 档情绪影响强度及极端负面情绪阻断与破冰机制。
- **每日日程与状态感知**：结合角色设定与记忆生成 24 小时逐小时日程（空闲 / 忙碌 / 睡眠），支持忙碌随机延时回复、睡眠免打扰与拍一拍临时叫醒；日程与主动对话支持独立模型与自定义提示词配置。
- **主动交互与星圈**：支持后台主动发起对话、定时提醒与角色星圈动态发布（支持关闭 / 开启 / 随机配图及 1~9 张多图网格），动态与评论互动同步写入长期记忆。

### 4. 工具调用、富媒体与可观测性
- **工具与扩展技能（Skills）**：内置定时提醒、待办、实时天气、网页正文抓取，支持自定义 Prompt 技能与外部 HTTP Webhook 技能，可按角色独立开关；联网搜索支持 Tavily（多 Key 轮询与容错切换）与 SearXNG（支持 API Key 鉴权）。
- **聊天富媒体渲染**：支持多规则叠加分段发送、长文折叠阅读、Markdown 图文渲染、音乐卡片分享与内置流式播放、AI 主动生图以及图片裁剪编辑。
- **后台保活与通知**：支持前台常驻保活服务、AlarmManager 精准定时唤醒、系统通知渠道与自定义提示音/振动配置。
- **用量统计与运行日志**：提供按时间周期（24h / 7d / 30d / 总计）、模型与会话维度的 Token/调用统计，以及可调级别、7 日滚动清理的脱敏运行日志。

---

## 系统架构

```mermaid
flowchart LR
    UI["UI 层（Activity / Fragment / Custom Views）"] --> ENG["核心业务引擎"]
    subgraph ENG["Core Engines"]
        CE["ChatEngine<br/>对话编排 · 分段 · 富媒体"]
        ME["MemoryEngine<br/>向量检索 · 重排 · 总结"]
        LE["LifeEngine<br/>PAD 情绪 · 日程 · 主动消息 · 星圈"]
        SE["SkillEngine & Tools<br/>Skills · 联网搜索 · 生图"]
    end
    ENG --> INF["推理与媒体层"]
    subgraph INF["Inference & Media"]
        API["OkHttp API Clients<br/>LLM / TTS / ASR / Image / Search"]
        ONNX["ONNX Runtime<br/>BGE-zh + MiniLM Rerank"]
        VOSK["Vosk & MediaPlayer<br/>离线 ASR · 流式音频"]
    end
    ENG --> DATA["持久化与调度层"]
    subgraph DATA["Storage & Scheduling"]
        DB["SQLite (WAL) & SharedPrefs<br/>消息 · 记忆 · 日程 · 用量"]
        BG["KeepAliveService · AlarmManager · WorkManager"]
    end
```

---

## 技术栈

| 分类 | 技术选型 | 用途 |
| :--- | :--- | :--- |
| **开发语言与基础** | Kotlin 1.9 · AndroidX · Material Components | 原生 Android 应用架构与主题化组件 |
| **异步与并发** | Kotlin Coroutines · Lifecycle · ThreadPoolExecutor | 异步推理调度、流式响应与后台任务并发控制 |
| **网络通信** | OkHttp 4.12 | OpenAI 兼容接口、SSE 流式传输、TTS/ASR/生图与搜索请求 |
| **端侧推理** | ONNX Runtime Android 1.19 · Vosk Android 0.3 | 端侧中文文本向量化、精排重排序与离线语音识别 |
| **数据存储** | Android SQLite (WAL) · SharedPreferences | 会话记录、向量索引 BLOB、日程、动态、技能与用量持久化 |
| **后台调度与推送** | Foreground Service · AlarmManager · WorkManager 2.9 | 后台常驻保活、精准定时唤醒、周期性状态巡检与系统通知 |
| **富媒体渲染** | Glide 4.16 · Markwon 4.6 (`core` / `linkify` / `tables` / `image-glide`) | 图片加载与缓存、Markdown 图文渲染、自定义 Canvas 图表 |
| **构建与优化** | Gradle 8.9 (KTS) · AGP 8 · R8 / ProGuard · `arm64-v8a` ABI 过滤 | 代码混淆压缩与包体优化 |

---

## 构建与运行

**环境要求**：JDK 21、Android SDK 34、Gradle 8.9（已内置 Wrapper）。

```bash
git clone https://github.com/Kasariyana/xingyu.git
cd xingyu

# 编译 Debug APK
./gradlew :app:assembleDebug

# 编译签名 Release APK（需提供 keystore 密码环境变量）
export XY_STORE_PASS="your_keystore_password"
export XY_KEY_PASS="your_key_password"
./gradlew :app:assembleRelease
```

---

Author: **kasariyana** · [https://github.com/Kasariyana/xingyu](https://github.com/Kasariyana/xingyu)
