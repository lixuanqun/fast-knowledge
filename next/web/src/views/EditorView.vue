<template>
  <div class="editor-page">
    <div class="ed-head">
      <h2>块编辑器 · AI 写作</h2>
      <div class="actions">
        <button @click="aiWrite" :disabled="streaming">✨ AI 流式写入</button>
        <button @click="abortStream" v-if="streaming">■ 中止</button>
        <button @click="save">💾 保存</button>
        <button @click="exportMd">导出 Markdown</button>
      </div>
    </div>

    <div class="doc-meta">
      <span>页面：<input class="title-in" v-model="docTitle" /></span>
      <span class="st">{{ status }}</span>
    </div>

    <div class="editor-host" ref="editorEl"></div>

    <details class="md-out-wrap">
      <summary>Markdown 源（双向）</summary>
      <pre>{{ mdOut }}</pre>
    </details>
  </div>
</template>

<script>
import { ref, onMounted, onBeforeUnmount } from 'vue';
import { askStream } from '../api/qa.js';
import { getPage, createPage, savePage } from '../api/pages.js';
// 编辑器栈走动态 import（懒加载 450KB + 规避 vite 静态提升与 deps 优化的实例分裂——
// 静态 import 实测触发 "plugin is not a function"，动态 import 稳定成功，spike 实锤 #5）
let Crepe, streamingApi = {};

// 路由 ?page=<id> 打开既有页面；否则加载/新建默认演示页
const urlParams = new URLSearchParams(window.location.search);
const PAGE_ID = urlParams.get('page') || 'pg-ccebb00f2f5d'; // M0 演示页
const INITIAL_MD = `# 设备检修制度 v3

A 类设备检修周期为**每 6 个月一次**。

## 2026 年修订说明

| 设备类型 | 原周期 | 新周期 |
| --- | --- | --- |
| A 类 | 6 个月 | 4 个月 |
`;

export default {
  name: 'EditorView',
  setup() {
    const editorEl = ref(null);
    const mdOut = ref('');
    const status = ref('初始化…');
    const streaming = ref(false);
    const docTitle = ref('');
    const pageId = ref(PAGE_ID);
    let crepe = null;
    let handle = null;

    onMounted(async () => {
      try {
        // 动态加载编辑器栈（懒加载 + 单实例保证）+ 页面模型
        const [crepeMod, streamMod, pageRes] = await Promise.all([
          import('@milkdown/crepe'),
          import('@milkdown/kit/plugin/streaming'),
          getPage(pageId.value).catch(() => null),
          import('@milkdown/crepe/theme/common/style.css'),
          import('@milkdown/crepe/theme/frame.css'),
        ]);
        Crepe = crepeMod.Crepe;
        streamingApi = streamMod;

        // 页面模型：有 page 用其内容；没有则创建
        let initialMd = INITIAL_MD;
        const page = pageRes;
        if (page) {
          docTitle.value = page.title;
          initialMd = page.contentMd || INITIAL_MD;
        } else {
          docTitle.value = '未命名页面';
          const created = await createPage(docTitle.value, '');
          pageId.value = created.id;
        }
        streamingApi = streamMod;
        // spike 验证的装配形态：config 对象 + use(streaming) 整数组（展开陷阱！）
        crepe = new Crepe({ root: editorEl.value, defaultValue: INITIAL_MD });
        crepe.editor.use(streamingApi.streaming);
        await crepe.create();
        status.value = '就绪';
      } catch (e) {
        status.value = '初始化失败：' + e.message;
      }
    });

    onBeforeUnmount(() => {
      handle?.cancel();
      crepe?.destroy();
    });

    /** AI 流式写入：消费后端 /api/qa/ask 的 SSE delta → pushChunkCmd（AG-UI 对接形态） */
    function aiWrite() {
      streaming.value = true;
      status.value = 'AI 流式写入中…';
      streamingApi.startStreamingCmd.run({ insertAt: 'selection' });

      // M0：AI 产出走问答会话（同一 agent 能力面）；M1 换 /agui/run + 专项写作 agent
      handle = askStream({
        sessionId: 'editor-ai',
        question: '请以 Markdown 输出"检修操作要点"章节：3 条操作步骤（其中关键部件要双人复核）+ 1 条归档注意事项',
        onDelta: (delta) => {
          streamingApi.pushChunkCmd.run(delta);
        },
        onResult: () => {},
        onDone: () => {
          streamingApi.endStreamingCmd.run({ diffReview: false }); // M1: diffReview=true → 审阅面板（AI 转正需人工确认）
          streaming.value = false;
          status.value = '流式完成';
          exportMd();
        },
        onError: (err) => {
          streamingApi.abortStreamingCmd.run({ keep: true }); // 断连保半成品（spike 规范）
          streaming.value = false;
          status.value = '流式中断（保留半成品）：' + err;
        },
      });
    }

    function abortStream() {
      handle?.cancel();
      streamingApi.abortStreamingCmd.run({ keep: false });
      streaming.value = false;
      status.value = '已中止并回滚';
    }

    function exportMd() {
      mdOut.value = crepe?.getMarkdown() ?? '';
    }

    /** 保存到页面模型（fk_page，markdown source of truth） */
    async function save() {
      const md = crepe?.getMarkdown() ?? '';
      const ok = await savePage(pageId.value, docTitle.value, md);
      status.value = ok ? '已保存 ' + new Date().toLocaleTimeString() : '保存失败';
      if (ok) exportMd();
    }

    return { editorEl, mdOut, status, streaming, docTitle, aiWrite, abortStream, exportMd, save };
  },
};

</script>

<style scoped>
.editor-page { max-width: 960px; margin: 0 auto; }
.ed-head { display: flex; justify-content: space-between; align-items: center; }
.ed-head h2 { margin: 0; font-size: 18px; color: var(--fk-text-primary); }
.actions button {
    margin-left: 8px; padding: 7px 16px; cursor: pointer;
    border: 1px solid var(--fk-border); border-radius: 8px;
    background: var(--fk-card-bg); color: var(--fk-text-regular); font-size: 13px;
    transition: all 0.15s ease;
}
.actions button:hover:not(:disabled) { border-color: var(--fk-primary); color: var(--fk-primary); }
.actions button:disabled { opacity: 0.55; cursor: default; }
.doc-meta {
    color: var(--fk-text-secondary); font-size: 13px;
    margin: 10px 0 12px; display: flex; gap: 12px; align-items: center;
}
.doc-meta .st { color: var(--fk-primary); }
.title-in {
    border: 1px solid transparent; background: transparent;
    font-size: 13px; color: var(--fk-text-regular);
    padding: 2px 4px; width: 220px;
}
.title-in:hover, .title-in:focus { border-color: var(--fk-border); outline: none; }
.editor-host {
    background: var(--fk-card-bg);
    border: 1px solid var(--fk-border);
    border-radius: var(--fk-card-radius);
    box-shadow: var(--fk-card-shadow);
    padding: 12px 24px; min-height: 480px;
}
.md-out-wrap { margin-top: 14px; }
.md-out-wrap summary { color: var(--fk-text-secondary); font-size: 13px; cursor: pointer; }
.md-out-wrap pre {
    background: var(--fk-surface-muted);
    border: 1px solid var(--fk-border);
    color: var(--fk-text-regular);
    padding: 12px; white-space: pre-wrap; border-radius: 8px; font-size: 12px;
}

/* 暗色：Crepe frame 主题硬编码白底，按 2.x 暗色卡面色覆盖 */
[data-theme='dark'] .editor-host {
    background: var(--fk-card-bg);
}
[data-theme='dark'] .editor-host :deep(.milkdown),
[data-theme='dark'] .editor-host :deep(.ProseMirror),
[data-theme='dark'] .editor-host :deep(.ProseMirror table td),
[data-theme='dark'] .editor-host :deep(.ProseMirror table th) {
    background: var(--fk-card-bg);
    color: var(--fk-text-primary);
}
[data-theme='dark'] .editor-host :deep(.ProseMirror table td),
[data-theme='dark'] .editor-host :deep(.ProseMirror table th) {
    border-color: var(--fk-border);
}
</style>
