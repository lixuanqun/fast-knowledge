<template>
  <div class="editor-page">
    <div class="ed-head">
      <h2>块编辑器 · AI 写作</h2>
      <div class="actions">
        <button @click="aiWrite" :disabled="streaming">✨ AI 流式写入</button>
        <button @click="abortStream" v-if="streaming">■ 中止</button>
        <button @click="exportMd">导出 Markdown</button>
      </div>
    </div>

    <div class="doc-meta">
      <span>页面：{{ docTitle }}</span>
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
// 编辑器栈走动态 import（懒加载 450KB + 规避 vite 静态提升与 deps 优化的实例分裂——
// 静态 import 实测触发 "plugin is not a function"，动态 import 稳定成功，spike 实锤 #5）
let Crepe, streamingApi = {};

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
    const docTitle = ref('检修制度（演示文档）');
    let crepe = null;
    let handle = null;

    onMounted(async () => {
      try {
        // 动态加载编辑器栈（懒加载 + 单实例保证）
        const [crepeMod, streamMod] = await Promise.all([
          import('@milkdown/crepe'),
          import('@milkdown/kit/plugin/streaming'),
          import('@milkdown/crepe/theme/common/style.css'),
          import('@milkdown/crepe/theme/frame.css'),
        ]);
        Crepe = crepeMod.Crepe;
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

    return { editorEl, mdOut, status, streaming, docTitle, aiWrite, abortStream, exportMd };
  },
};

</script>

<style scoped>
.editor-page { max-width: 860px; margin: 0 auto; }
.ed-head { display: flex; justify-content: space-between; align-items: center; }
.ed-head h2 { margin: 0; }
.actions button { margin-left: 8px; padding: 6px 14px; cursor: pointer; }
.doc-meta { color: #64748b; font-size: 13px; margin: 8px 0 12px; display: flex; gap: 12px; }
.doc-meta .st { color: #2563eb; }
.editor-host { background: #fff; border: 1px solid #e2e8f0; border-radius: 10px; padding: 8px 20px; min-height: 420px; }
.md-out-wrap { margin-top: 14px; }
.md-out-wrap pre { background: #f6f8fa; padding: 12px; white-space: pre-wrap; border-radius: 8px; }
</style>
