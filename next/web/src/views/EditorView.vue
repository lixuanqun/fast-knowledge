<template>
  <div class="editor-page">
    <div class="ed-head">
      <h2>块编辑器 · AI 写作</h2>
      <div class="actions">
        <span class="badge" v-if="pageStatus === 'DRAFT'" :class="pageStatus">草稿 · AI 起草</span>
        <span class="badge SUPERSEDED" v-else-if="pageStatus === 'SUPERSEDED'">
          已被取代 → {{ supersededBy || '?' }}（失效未删除）
        </span>
        <span class="badge" v-else-if="pageStatus">{{ pageStatus === 'PUBLISHED' ? '已发布 v' + pageVersion : pageStatus }}</span>
        <span class="badge" v-if="pageStatus === 'PUBLISHED'" :class="verifyBadge">
          {{ verifyBadge === 'VERIFIED' ? '已验证 · ' + dueText : verifyBadge === 'EXPIRED' ? '验证过期' : '未验证' }}
        </span>
        <button @click="aiWrite" :disabled="streaming"><FkIcon name="sparkle" :size="14" /><span>AI 流式写入</span></button>
        <button @click="abortStream" v-if="streaming"><FkIcon name="stop" :size="14" /><span>中止</span></button>
        <button @click="save"><FkIcon name="save" :size="14" /><span>保存</span></button>
        <button class="btn-publish" v-if="pageStatus === 'DRAFT'" @click="publish"><FkIcon name="check" :size="14" /><span>转正</span></button>
        <button @click="exportMd"><FkIcon name="download" :size="14" /><span>导出 Markdown</span></button>
      </div>
    </div>

    <div class="doc-meta">
      <span>页面：<input class="title-in" v-model="docTitle" /></span>
      <span class="st">{{ status }}</span>
      <span class="lock-warn" v-if="otherLocks">🔒 {{ otherLocks }}</span>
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
import { useRoute } from 'vue-router';
import FkIcon from '../components/FkIcon.vue';
import { askStream } from '../api/qa.js';
import { getPage, createPage, savePage, publishPage,
         acquireLock, heartbeatLock, releaseLocks, listLocks } from '../api/pages.js';
import { currentSpace } from '../api/spaces.js';
// 编辑器栈走动态 import（懒加载 450KB + 规避 vite 静态提升与 deps 优化的实例分裂——
// 静态 import 实测触发 "plugin is not a function"，动态 import 稳定成功，spike 实锤 #5）
let Crepe, streamingApi = {};

// M0 演示页兜底（?page=<id> 缺省时）；路由 query 在 setup 内读（模块级读 location 在 SPA 内导航会失效）
const DEMO_PAGE_ID = 'pg-ccebb00f2f5d';
const INITIAL_MD = `# 设备检修制度 v3

A 类设备检修周期为**每 6 个月一次**。

## 2026 年修订说明

| 设备类型 | 原周期 | 新周期 |
| --- | --- | --- |
| A 类 | 6 个月 | 4 个月 |
`;

export default {
  name: 'EditorView',
  components: { FkIcon },
  setup() {
    const route = useRoute();
    const editorEl = ref(null);
    const mdOut = ref('');
    const status = ref('初始化…');
    const streaming = ref(false);
    const docTitle = ref('');
    const pageId = ref(route.query.page || DEMO_PAGE_ID);
    const pageStatus = ref('');
    const pageVersion = ref(1);
    const verifyBadge = ref('UNVERIFIED');
    const dueText = ref('');
    const supersededBy = ref('');
    const otherLocks = ref('');
    let baseUpdatedAt = '';
    let myLockKey = null;
    let lockTimer = null;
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
          initialMd = page.contentMd || '';
          pageStatus.value = page.status || 'PUBLISHED';
          pageVersion.value = page.version || 1;
          baseUpdatedAt = String(page.updatedAt || '');
          supersededBy.value = page.supersededBy || '';
          // M2-A 验证徽章:未背书 / 有效期内 / 过期
          if (page.verifiedAt) {
            const due = page.verifyDueAt ? new Date(page.verifyDueAt) : null;
            verifyBadge.value = due && due.getTime() < Date.now() ? 'EXPIRED' : 'VERIFIED';
            dueText.value = page.verifyDueAt ? String(page.verifyDueAt).slice(0, 10) : '长期';
          } else {
            verifyBadge.value = 'UNVERIFIED';
          }
        } else {
          docTitle.value = '未命名页面';
          const created = await createPage(docTitle.value, '', currentSpace());
          pageId.value = created.id;
          pageStatus.value = created.status || 'PUBLISHED';
        }
        // spike 验证的装配形态：config 对象 + use(streaming) 整数组（展开陷阱！）
        // 修复：defaultValue 必须用取回的 initialMd（Crepe 无 setMarkdown，构造后无法注入）
        crepe = new Crepe({ root: editorEl.value, defaultValue: initialMd });
        crepe.editor.use(streamingApi.streaming);
        await crepe.create();
        status.value = '就绪';
        focusSnippet(); // M0 表引用锚点:?focus=snippet 前缀 → 滚动+高亮
        startLockLoop(crepeMod);
      } catch (e) {
        status.value = '初始化失败：' + e.message;
      }
    });

    /** 引用定位:在编辑器 DOM 中找包含 snippet 前缀的文本节点 → scrollIntoView + 临时高亮 */
    function focusSnippet() {
      const focus = new URLSearchParams(window.location.search).get('focus');
      if (!focus) return;
      setTimeout(() => {
        const walker = document.createTreeWalker(editorEl.value, NodeFilter.SHOW_TEXT);
        let node;
        while ((node = walker.nextNode())) {
          if ((node.textContent || '').includes(focus.slice(0, 24))) {
            const el = node.parentElement;
            el.scrollIntoView({ block: 'center', behavior: 'smooth' });
            el.classList.add('ref-focus');
            setTimeout(() => el.classList.remove('ref-focus'), 4000);
            break;
          }
        }
      }, 600);
    }

    /**
     * M2-D 段落锁循环:2s 轮询当前顶层块序 → 变化时换锁;20s 心跳;10s 拉他人锁横幅。
     * 块序取 ProseMirror selection 的顶层 index(editorViewCtx,spike 同款 kit 导入纪律)。
     */
    function startLockLoop(crepeMod) {
      const tick = async () => {
        try {
          const { editorViewCtx } = await import('@milkdown/kit/core');
          const view = crepe?.editor?.ctx?.get(editorViewCtx);
          if (view) {
            const pos = view.state.selection.from;
            const key = String(view.state.doc.resolve(pos).index(0));
            if (key !== myLockKey) {
              if (myLockKey !== null) releaseLocks(pageId.value);
              const r = await acquireLock(pageId.value, key);
              if (r.ok) myLockKey = key;
              else status.value = r.msg || '段落锁定失败';
            } else if (myLockKey !== null) {
              heartbeatLock(pageId.value, myLockKey);
            }
          }
          const others = await listLocks(pageId.value);
          otherLocks.value = others
            .map(l => `${l.username} 正在编辑第 ${(l.lock_key ?? l.LOCK_KEY ?? 0)} 段`)
            .join(';');
        } catch { /* 锁为增强能力,失败不阻塞编辑 */ }
      };
      tick();
      lockTimer = setInterval(tick, 10000);
    }

    onBeforeUnmount(() => {
      handle?.cancel();
      clearInterval(lockTimer);
      if (myLockKey !== null) releaseLocks(pageId.value);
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
          // M2-F:diffReview=true → Milkdown 内建审阅面板(AI 转正需人工确认,spike 规范)
          streamingApi.endStreamingCmd.run({ diffReview: true });
          streaming.value = false;
          status.value = '流式完成(审阅面板:接受/拒绝 AI 修改)';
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

    /** 保存到页面模型（fk_page，markdown source of truth；M2-D 乐观并发合并） */
    async function save() {
      const md = crepe?.getMarkdown() ?? '';
      const r = await savePage(pageId.value, docTitle.value, md, baseUpdatedAt);
      if (r.conflict) {
        // 发布合并先行件:他人已改 → 人裁 覆盖/重载
        const overwrite = window.confirm('页面已被他人修改(乐观并发冲突)。\n确定=用我的内容覆盖;取消=重载最新内容。');
        if (overwrite) {
          const r2 = await savePage(pageId.value, docTitle.value, md, null);
          status.value = r2.ok ? '已保存(覆盖他人修改) ' + new Date().toLocaleTimeString() : '保存失败';
          if (r2.ok) { baseUpdatedAt = ''; exportMd(); }
        } else {
          window.location.reload();
        }
        return;
      }
      status.value = r.ok ? '已保存 ' + new Date().toLocaleTimeString() : '保存失败';
      if (r.ok && r.body) baseUpdatedAt = String(r.body.updatedAt || '');
      if (r.ok) exportMd();
    }

    /** 转正（M0.5 审核闭环）：先保存当前编辑，再 DRAFT → PUBLISHED；服务端比对 AI 快照记 AS_IS/EDITED */
    async function publish() {
      const md = crepe?.getMarkdown() ?? '';
      await savePage(pageId.value, docTitle.value, md, null); // 转正前强制落最新内容(绕过乐观锁,人裁语义)
      const r = await publishPage(pageId.value);
      if (r.ok && r.body) {
        pageStatus.value = r.body.status;
        pageVersion.value = r.body.version;
        status.value = '已转正 v' + r.body.version + '（进入已发布，可被问答/MCP 检索）';
      } else {
        status.value = '转正失败（HTTP ' + r.status + '）';
      }
    }

    return { editorEl, mdOut, status, streaming, docTitle, pageStatus, pageVersion, verifyBadge, dueText, supersededBy, otherLocks,
             aiWrite, abortStream, exportMd, save, publish };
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
    display: inline-flex; align-items: center; gap: 6px;
    transition: border-color 0.15s ease, color 0.15s ease;
}
.actions button:hover:not(:disabled) { border-color: var(--fk-primary); color: var(--fk-primary); }
.actions button:disabled { opacity: 0.55; cursor: default; }
.actions .btn-publish { background: var(--fk-success); border-color: var(--fk-success); color: #fff; }
.actions .btn-publish:hover:not(:disabled) { opacity: 0.88; color: #fff; }
.badge {
    display: inline-block; font-size: 11px; font-weight: 500; margin-right: 8px;
    padding: 2px 10px; border-radius: 10px; vertical-align: middle;
    background: var(--fk-primary-light); color: var(--fk-primary);
}
.badge.DRAFT { background: var(--fk-warning-bg, var(--fk-primary-light)); color: var(--fk-warning); }
.badge.PUBLISHED { background: var(--fk-success-bg, var(--fk-primary-light)); color: var(--fk-success); }
.badge.REJECTED { background: var(--fk-danger-bg, var(--fk-primary-light)); color: var(--fk-danger); }
.badge.SUPERSEDED { background: var(--fk-surface-muted); color: var(--fk-text-secondary); border: 1px dashed var(--fk-border); }
:deep(.ref-focus) { background: var(--fk-warning-bg); outline: 2px solid var(--fk-warning); border-radius: 4px; }
.doc-meta {
    color: var(--fk-text-secondary); font-size: 13px;
    margin: 10px 0 12px; display: flex; gap: 12px; align-items: center;
}
.doc-meta .st { color: var(--fk-primary); }
.doc-meta .lock-warn { color: var(--fk-warning); font-size: 12px; }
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
