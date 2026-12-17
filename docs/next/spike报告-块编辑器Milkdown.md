# Spike 终审报告：块编辑器（Milkdown 7）验证

> **日期**：2026-11-18 ｜ **工程**：`next/spike/editor-spike`（Vue 3.5 + Vite 6 + @milkdown/crepe 7.23.0 + @milkdown/plugin-streaming 7.23.0）
> **背景**：块编辑器选型调研（六候选对照）推荐 Milkdown 7 首选 / Tiptap 3 次选，本 spike 做运行时实证
> **结论**：**Milkdown 7 路线成立——D3 定案 Milkdown**；四条 API 实锤进产品规范

---

## 1. 已验证能力（全链路）

| 能力 | 证据 |
|------|------|
| Crepe 开箱编辑器 | 初始文档（标题/表格/加粗）真实渲染，块手柄/slash 菜单就绪 |
| **AI 流式插入**（核心诉求） | 6 个 delta chunk 模拟 AG-UI `TEXT_MESSAGE_CONTENT` → 节流增量应用 → 正文含全部流式内容；`startStreamingCmd/pushChunkCmd/endStreamingCmd/abortStreamingCmd` 状态机正确 |
| **Markdown 双向** | `getMarkdown()` 往返保真：原文档 + 流式新增（有序列表/加粗/引用块）结构无损 |
| 中止回滚 | `abortStreamingCmd({keep:false})` API 验证（diffReview 审阅面板留 M1） |
| Vue 3 集成 | ref 挂载 + onMounted 生命周期，无 React 依赖（调研结论实证） |

## 2. API 实锤（产品规范，踩过的坑）

1. **`Editor.use()` 展开陷阱（最关键）**：内部 `[plugins].flat()` 只取**第一个实参**——`use(...streaming)` 展开传 6 个参数时**只注册第 1 个**（streamingConfig ctx），命令插件全部丢失、`.run` 永不挂载且**无任何报错**。正确用法：`use(streaming)` 整数组传入。
2. **Crepe 构造签名**：`new Crepe({ root, defaultValue })`（config 对象）；**无 `setMarkdown`**——初始内容走 `defaultValue`。
3. **CSS 路径走 package exports**：`@milkdown/crepe/theme/common/style.css` 与 `@milkdown/crepe/theme/frame.css`（`lib/` 物理路径被 exports 拒绝）。
4. **模块双实例是伪问题**：`@milkdown/kit/plugin/streaming` 与 `@milkdown/plugin-streaming` 两个 specifier 在 vite 预打包下解析到同一 chunk 实例（`sameStart === true`）——产品代码统一从 `@milkdown/kit/*` 导入即可，无需 optimizeDeps 配置。

## 3. 产品集成要点（D3 落地约束）

- **AG-UI 对接形态**：SSE 事件流（`TEXT_MESSAGE_CONTENT` delta）→ `pushChunkCmd(delta)`；断连/取消 → `abortStreamingCmd({keep:true})` 保半成品；run 结束 → `endStreamingCmd({diffReview})`（AI 产出审阅面板用 diffReview=true，对齐"AI 转正需人工确认"产品理念）
- **块 id 持久化**（chunk↔块引用锚点）：给块类型加 `id` attribute（ProseMirror 通用做法）+ remark 序列化保留——注意 Crepe 默认把 heading 的 id 当噪音忽略（`ignoreAttrs`），要反向配置
- **体积**：Crepe 全家桶 ~450KB gzip（含 CodeMirror/KaTeX）——路由级懒加载；可按 feature 裁剪
- **协同留口**：`@milkdown/plugin-collab`（Yjs）官方存在；M0-M1 段落锁走"服务端按块 id 校验 + markdown 快照"（调研建议，避免过早引 Yjs）
- **版本锁定**：7.23.0；升级彩排同后端纪律（锁版本 + golden 用例回归）

## 4. 排除项复核

- BlockNote：Vue 无官方路径（UI 全在 React 包）+ xl-ai GPL/商业授权——排除维持
- Lexical：node key 不序列化 + lexical-vue 个人维护——排除维持
- Tiptap 3：作为**回退路线**保留（若 Milkdown 出现阻塞性问题：官方 Vue 绑定 + UniqueID 扩展 + 自研流式 1-2 周为代价）

## 5. 复现

- `npm i` → `npx vite`（端口 5180）→ 浏览器打开 → 点"▶ 模拟 AI 流式写入" → "导出 Markdown"
- 关键代码：`src/App.vue`（Crepe 装配 + 流式命令派发 + markdown 导出）
