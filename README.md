# 星语 (XingYu)

纯本机独立运行的 Android AI 角色陪伴应用，无需任何中间后端，所有对话、长期记忆与个人资料均存储在本地。

## 核心特性

- **多供应商与多模型管理**：支持 LLM、TTS（系统离线 TTS / 小米 MiMo 2.5 TTS / OpenAI 兼容）、ASR（本机离线 Vosk / 在线 ASR）、生图、联网搜索（Tavily / SearXNG）、向量（本机 ONNX BGE-small-zh / 在线）与重排序（本机 ONNX MiniLM / 在线），自动识别路由视觉能力。
- **拟人化交互体验**：
  - 句末标点 / 换行 / 空行多选分段回复、30 字最小保护、超长文本折叠阅读与 LLM 自动命名导出 `.txt`；
  - 情境智能语音回复（结合日程与情绪整轮一致切换、会话态惯性）；
  - 小米 MiMo 2.5 TTS 动态情绪语气自动映射。
- **生命引擎**：
  - **PAD 三维情绪**：5 档影响强度 + 自然回弹 + 极端情绪闹情绪阻断与哄人破冰；
  - **每日日程与状态延时**：逐小时日程规划、忙碌随机延时、睡眠免打扰与拍一拍叫醒；
  - **主动对话 & 星圈**：角色按日程与记忆主动发消息、发星圈动态与评论互动。
- **LivingMemory 风格长期记忆**：
  - 按自然日不跨天总结、睡前日终自动总结、完整年份防串年日期检索、多路混合检索 + ONNX 本地精排、每周自动备份与恢复。
- **实用工具与可观测性**：
  - 技能中心（定时提醒 / 待办 / 天气 / 网页抓取 / 自定义 Prompt & HTTP 技能）；
  - 现代化用量统计仪表盘（24h / 周 / 月 / 总，按模型与会话分布）；
  - 7 日滚动分级运行日志（DEBUG / INFO / WARN / ERROR）。

## 本地构建

1. 使用 Android Studio 或命令行（JDK 21 / Android SDK 34）打开项目；
2. 调试版可直接运行：
   ```bash
   ./gradlew :app:assembleDebug
   ```
3. 正式签名版需自备 keystore 并设置环境变量 `XY_STORE_PASS` / `XY_KEY_PASS`：
   ```bash
   ./gradlew :app:assembleRelease
   ```

## 作者

**kasariyana** · [https://github.com/kasariyana/xingyu](https://github.com/kasariyana/xingyu)
