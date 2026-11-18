<template>
  <div>
    <h2>Editor Spike：Milkdown 7 (Crepe) + AG-UI 流式</h2>

    <div class="toolbar">
      <button @click="startStream">▶ 模拟 AI 流式写入</button>
      <button @click="abortStream">■ 中止（回滚）</button>
      <button @click="dumpMarkdown">导出 Markdown</button>
    </div>

    <div ref="editorEl"></div>

    <h3>Markdown 输出（双向验证）</h3>
    <pre class="md-out">{{ mdOut }}</pre>

    <p class="hint">{{ status }}</p>
  </div>
</template>

<script>
import { ref, onMounted, onBeforeUnmount } from 'vue';
import { Crepe } from '@milkdown/crepe';
import '@milkdown/crepe/theme/common/style.css';
import '@milkdown/crepe/theme/frame.css';
import { streaming, startStreamingCmd, pushChunkCmd, endStreamingCmd, abortStreamingCmd } from '@milkdown/kit/plugin/streaming';
// 实测：streaming 是插件数组（6 元素 milkdown 插件集合），use 时展开

// 初始文档（块结构：标题/表格/引用——覆盖产品 M0 块型）
const INITIAL_MD = `# 设备检修制度 v3

A 类设备检修周期为**每 6 个月一次**。

## 2026 年修订说明

| 设备类型 | 原周期 | 新周期 |
| --- | --- | --- |
| A 类 | 6 个月 | 4 个月 |
`;

// 模拟 AG-UI TEXT_MESSAGE_CONTENT 的 delta 流（含半成品 markdown 块）
const STREAM_CHUNKS = [
  '\n\n## 检修操作要点\n\n',
  '1. 断电挂牌后进入检修区域\n',
  '2. 按检查表逐项确认\n',
  '3. **双人复核**关键部件\n',
  '\n> 注意：检修记录需在 24 小时内归档。\n',
];

export default {
  name: 'App',
  setup() {
    const editorEl = ref(null);
    const mdOut = ref('');
    const status = ref('初始化…');
    let crepe = null;
    let streamTimer = null;

    onMounted(async () => {
      try {
        // 构造签名（7.23.0 实测）：config 对象 { root, defaultValue }
        crepe = new Crepe({
          root: editorEl.value,
          defaultValue: INITIAL_MD,
        });
        // 流式插件挂载（MIT，节流 diff+apply + abort 回滚）——streaming 是数组，展开传入
        crepe.editor.use(streaming);
        console.log('[spike] use(...) called, startCmd.run type =', typeof startStreamingCmd.run);
        await crepe.create();
        console.log('[spike] created, startCmd.run type =', typeof startStreamingCmd.run);
        status.value = '编辑器就绪：块手柄/拖拽/slash 菜单可试';
      } catch (e) {
        status.value = '初始化失败：' + e.message;
        console.error('crepe init failed', e);
      }
    });

    onBeforeUnmount(() => {
      if (streamTimer) clearInterval(streamTimer);
      if (crepe) crepe.destroy();
    });

    // $Command 实测派发约定：cmd.run(payload)（内部 commandsCtx.call(key, payload)，自带 ctx）
    function startStream() {
      status.value = '流式写入中…（100ms 节流增量应用）';
      startStreamingCmd.run({ insertAt: 'selection' });
      let i = 0;
      streamTimer = setInterval(() => {
        if (i < STREAM_CHUNKS.length) {
          pushChunkCmd.run(STREAM_CHUNKS[i]);
          i++;
        } else {
          clearInterval(streamTimer);
          endStreamingCmd.run({ diffReview: false });
          status.value = '流式完成（diffReview 可开审阅面板）';
          dumpMarkdown();
        }
      }, 240);
    }

    function abortStream() {
      if (streamTimer) clearInterval(streamTimer);
      abortStreamingCmd.run({ keep: false });
      status.value = '已中止并回滚';
    }

    function dumpMarkdown() {
      mdOut.value = crepe.getMarkdown() ?? '';
    }

    return { editorEl, mdOut, status, startStream, abortStream, dumpMarkdown };
  },
};
</script>
