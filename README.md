<div align="center">

# ✨ 星语 · XingYu

**住在你手机里的纯本机 AI 角色陪伴应用**

*无需任何中间服务器 · 所有对话、情绪与回忆安静保存在本地*

<p>
  <a href="https://github.com/Kasariyana/xingyu/releases/latest">
    <img src="https://img.shields.io/badge/Release-v1.4.0-4F46E5?style=for-the-badge&logo=github" alt="Release v1.4.0" />
  </a>
  <img src="https://img.shields.io/badge/Android-7.0%2B%20(arm64--v8a)-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android" />
  <img src="https://img.shields.io/badge/Kotlin-1.9%2B-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/ONNX%20Runtime-Local%20RAG-005CED?style=for-the-badge&logo=onnx&logoColor=white" alt="ONNX Runtime" />
  <img src="https://img.shields.io/badge/Privacy-100%25%20Local-10B981?style=for-the-badge" alt="100% Local" />
</p>

<p>
  <a href="#-核心亮点">核心亮点</a> •
  <a href="#-架构总览">架构总览</a> •
  <a href="#-功能详解">功能详解</a> •
  <a href="#-快速开始">快速开始</a> •
  <a href="#-本地构建">本地构建</a>
</p>

</div>

---

## 🌟 简介

**星语 (XingYu)** 是一款专为沉浸式、拟人化陪伴打造的原生 Android AI 聊天客户端。

在这里，每一位 AI 伙伴都不是冷冰冰的问答机器——TA 有自己的**性格、实时情绪波动、每日作息日程、长期记忆和星圈日常**。TA 会在忙碌时延迟回复、在睡着时被你“拍一拍”迷糊吵醒、在开心或走路时自然给你发来语音、记住你随口提过的小事，并在自己的生活节奏里主动给你发消息或更新星圈。

> 🔒 **彻底零后端**：App 直接从你的手机连接你自选的 API 或本机离线模型，聊天记录、角色卡、向量记忆、运行日志全部保存在手机本地 SQLite 与私有目录中。

---

## ✨ 核心亮点

| 模块 | 能力说明 |
| :--- | :--- |
| 🎭 **多角色 & 酒馆兼容** | 每个角色独立设定身份、外貌、回复规则、模型与音色；支持 **SillyTavern（酒馆）PNG / JSON 角色卡导入导出** 与对话式 AI 角色创建助手 |
| 🧠 **本地 ONNX 长期记忆** | 参考 LivingMemory 架构，内置 **ONNX Runtime**（按需下载 BGE 中文向量 + MiniLM 精排），支持**不跨天睡前日终总结**、**防串年精确日期检索**、艾宾浩斯遗忘与每周自动备份 |
| 💓 **PAD 三维情绪引擎** | 愉悦度 / 唤醒度 / 支配度三维动态演化，**5 档情绪影响强度**（5 套拟人提示词），极端负面情绪模拟真人**闹情绪冷战不回**（道歉/哄人可破冰） |
| 🗓️ **每日日程与作息拟真** | AI 按人设与记忆每日生成逐小时日程；忙碌时随机延时回复、睡眠时免打扰，支持「拍一拍」叫醒与自定义再次入睡时长 |
| 🎙️ **情境智能语音 & MiMo 2.5** | 根据日程场景、情绪与会话惯性整轮自动切换语音/文字；深度适配**小米 MiMo 2.5 TTS**（全 9 款官方音色 + LLM 动态情绪语气映射），亦支持系统离线 TTS 与实时语音通话 |
| 💬 **极致拟人聊天体验** | 多选分段规则 + 30 字最小保护、超长文本气泡折叠与**全文阅读 / LLM 自动命名导出 `.txt`**、原比例图片消息与画廊预览、星圈互动 |
| 📊 **用量统计与分级日志** | 现代化可视化用量仪表盘（**24h / 近7天 / 近30天 / 总计**，按模型 & 会话分布）+ **7 日滚动分级运行日志**（API Key 自动脱敏） |
| 🎨 **自定义主题与技能中心** | 支持日/夜间模式与 HSV 调色板自由定制全局主题色；内置技能中心（定时提醒 / 待办 / 天气 / 网页抓取 / 自定义 Prompt & HTTP 技能） |

---

## 🧩 架构总览

```mermaid
flowchart LR
    U["用户消息 / 语音 / 图片"] --> G["状态与情绪守卫<br/>闹情绪阻断 · 日程延时 · 拍一拍清醒"]
    G --> RAG["本地多路上下文聚合"]
    subgraph RAG["本地零后端引擎"]
        M["LivingMemory 长期记忆<br/>ONNX BGE + MiniLM Rerank + 日期检索"]
        P["PAD 三维情绪<br/>5 档影响 + 自然回弹"]
        S["逐小时每日日程"]
        K["技能中心 & 联网搜索"]
    end
    RAG --> LLM["多供应商 LLM 推理<br/>自动视觉识别 · 多模型独立参数"]
    LLM --> OUT["拟人化输出管线"]
    subgraph OUT["输出与沉淀"]
        SP["多选分段 / 超长折叠阅读"]
        VT["情境智能语音 / MiMo 2.5 动态语气"]
        BG["睡前日终记忆总结 · 主动对话 · 星圈"]
        OB["用量统计仪表盘 & 7日分级日志"]
    end
```

---

## 📖 功能详解

<details>
<summary><b>1. 多供应商与多模型管理（支持本地离线模型）</b></summary>

- **聊天模型 (LLM)**：预置 DeepSeek（默认 `deepseek-flash` 开启视觉）、OpenAI、Gemini、通义千问、智谱 GLM、OpenRouter、Ollama 及自定义 OpenAI 兼容渠道；支持单渠道多模型独立参数（Temperature / Top P / Max Tokens / 惩罚项）与**基于路由声明的视觉能力自动识别**。
- **语音合成 (TTS)**：默认内置**系统离线 TTS**；原生适配**小米 MiMo 2.5 TTS**（支持冰糖/茉莉/苏打/白桦/Mia/Chloe/Milo/Dean/mimo_default，并由 LLM 动态判定情绪语气）；支持 OpenAI / 硅基流动等 `/audio/speech` 渠道。
- **语音识别 (ASR)**：内置**本机离线 Vosk 中文语音模型**（魔搭社区加速源按需下载）与在线 Whisper / SenseVoice 渠道，支持按住说话转文字与实时语音通话打断。
- **向量与重排序**：内置 **ONNX Runtime** 离线推理引擎，按需从魔搭社区下载 `bge-small-zh-v1.5`（约 23 MB）与 `ms-marco-MiniLM-L6-v2`（约 22 MB），零 API 费用运行完整 RAG 检索与精排。
- **生图与联网搜索**：支持硅基流动 / OpenAI / 智谱等生图 API，以及 Tavily / SearXNG 联网检索（聊天内按需调用 + 探索页独立入口）。

</details>

<details>
<summary><b>2. 拟人化聊天、长文折叠与智能情境语音</b></summary>

- **多选分段规则**：可自由叠加勾选「句末标点 / 单换行 / 空行 / 自定义分隔符」，并内置高于标点规则的**最小 30 字保护机制**与拟真打字延迟。
- **超长文本折叠阅读**：大于设定阈值（默认 350 字）的回复强制不分段，以气泡展示前 100 字 + 右下角白色展开图标；点击弹出全文阅读窗，右下角三点菜单支持**由 LLM 自动总结标题并保存为 `.txt` 文件**。
- **情境智能语音**：提供「关闭 / 智能情境随机 / 始终语音」三模式；整轮严格一致（绝不文字语音穿插），结合日程（走路/做饭高概率，开会/图书馆禁言）、PAD 情绪与多轮模式惯性自然切换，超过 100 字自动走文字。

</details>

<details>
<summary><b>3. 生命引擎：PAD 情绪、每日日程、主动对话与星圈</b></summary>

- **PAD 三维情绪**：实时可视化三维状态条 + 可调性格基线 + 5 档影响强度；极度负面情绪下可模拟真人闹情绪暂时不回消息，主动道歉/哄人即可破冰。
- **每日日程与状态延时**：AI 结合人设与记忆自动规划角色自己的 24 小时作息，忙碌时在最短/最长延迟间随机回复，睡眠时静默等待睡醒，支持「拍一拍」叫醒并自定义再次入睡时长（默认 15 分钟）。
- **星圈 (Moments)**：角色按日程与心情主动发圈（可选自动生图），支持评论点赞互动，发圈与互动自动沉淀进长期记忆。

</details>

<details>
<summary><b>4. 用量统计与 7 日滚动日志</b></summary>

- **用量统计（`设置 → 用量统计`）**：支持 `24小时 / 近7天 / 近30天 / 总计` 切换，展示总 Token（输入/输出）、调用次数与成功率、语音/生图次数、平均耗时、渐变趋势柱状图，以及**按模型 / 按会话**双维度占比排行。
- **运行日志（`设置 → 运行日志`）**：支持 `DEBUG / INFO / WARN / ERROR / 关闭` 五档切换，按自然日分文件存储并**自动清理 7 天前旧日志**，自动脱敏 API Key，支持按日期/级别/关键词快速定位问题。

</details>

---

## 🚀 快速开始

1. 前往 [**Releases 页面**](https://github.com/Kasariyana/xingyu/releases/latest) 下载最新的 `xingyu-v1.4.0-release.apk` 并安装到 Android 手机（`arm64-v8a`）。
2. 首次启动将进入 **4 步初始化引导**：
   - ① 配置对话模型（默认推荐 DeepSeek，填写 API Key 即可）
   - ② 选择语音识别（可选一键下载离线中文语音模型，或稍后配置）
   - ③ 选择语音合成（默认已选免费离线系统 TTS，可切换小米 MiMo 2.5 等）
   - ④ 配置长期记忆向量与重排序（推荐一键下载本机离线 ONNX 模型，永久免费）
3. 完成后即可直接与内置伙伴 **「林星晚」** 开启对话，或在右上角 `+` 号创建/导入你的专属角色卡。

---

## 🛠️ 本地构建

**环境要求**：JDK 21 · Android SDK 34 · Gradle 8.9（已内置 Wrapper）

```bash
# 克隆仓库
git clone https://github.com/Kasariyana/xingyu.git
cd xingyu

# 编译 Debug 安装包
./gradlew :app:assembleDebug

# 编译签名 Release 安装包（需自备 keystore 并配置环境变量）
export XY_STORE_PASS="your_keystore_password"
export XY_KEY_PASS="your_key_password"
./gradlew :app:assembleRelease
```

---

## 🧭 技术栈一览

- **语言与框架**：Kotlin · AndroidX · Material / 自定义主题引擎（动态主题色 + 深色模式）
- **本地存储**：SQLite (`AppDatabase` v10, WAL 模式) · SharedPreferences
- **端侧 AI 推理**：`onnxruntime-android`（BGE-small-zh-v1.5 + MiniLM Cross-Encoder + 自研 WordPiece 分词器）· `vosk-android`
- **网络与媒体**：OkHttp 4（含 SSE 流式解析）· Glide · Markwon · 自研手势缩放/涂鸦裁剪图片编辑器

---

<div align="center">

Made with ❤️ by **kasariyana**

如果觉得星语对你有帮助，欢迎点一个 ⭐ Star 支持一下！

</div>
