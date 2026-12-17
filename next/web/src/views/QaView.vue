<template>
  <div class="qa">
    <div class="qa-card">
      <div class="qa-log" ref="logEl">
        <div v-if="!messages.length" class="empty">
          <div class="empty-icon"><FkIcon name="sparkle" :size="30" /></div>
          <p class="empty-title">问问你的知识库</p>
          <p class="empty-sub">回答带引用来源，可点击定位原文</p>
        </div>
        <div v-for="(m, i) in messages" :key="i" :class="['msg', m.role]">
          <div v-if="m.role === 'user'" class="bubble">{{ m.text }}</div>
          <div v-else class="ai-wrap">
            <div class="bubble">
              <span class="typing" v-if="m.streaming && !m.text">{{ m.searching ? '检索知识库…' : '思考中…' }}</span>
              <span>{{ m.text }}</span>
              <span class="cursor" v-if="m.streaming">▍</span>
            </div>
            <!-- M1-H Agentic 检索过程可视化(步骤来自 refs 事件 steps) -->
            <div class="steps" v-if="m.steps && m.steps.length">
              <div class="step-line" v-for="(s, k) in m.steps" :key="k">· {{ s }}</div>
            </div>
            <!-- M1-D 引用溯源:kb_search 命中块 → 可点击芯片定位原文页 -->
            <div class="refs" v-if="m.refs && m.refs.length">
              <span class="refs-label">引用来源:</span>
              <button class="ref-chip" v-for="(r, j) in m.refs" :key="r.chunkId || j" @click="openRef(r)">
                <FkIcon name="file" :size="12" />{{ r.source }}<i v-if="r.kind"> · {{ r.kind }}</i>
              </button>
            </div>
          </div>
        </div>
      </div>

      <div class="qa-input">
        <input v-model="draft" placeholder="问点知识…（如：A 类设备的检修周期是多少）"
               @keyup.enter="send" :disabled="busy" />
        <button @click="send" :disabled="busy || !draft.trim()">{{ busy ? '回答中…' : '提问' }}</button>      </div>
    </div>
  </div>
</template>

<script>
import { ref, nextTick, onMounted } from 'vue';
import { useRouter } from 'vue-router';
import FkIcon from '../components/FkIcon.vue';
import { askStream, hasSessionState } from '../api/qa.js';
import { currentSpace } from '../api/spaces.js';

export default {
  name: 'QaView',
  components: { FkIcon },
  setup() {
    const router = useRouter();
    const sessionId = 'web-' + Math.random().toString(36).slice(2, 8);
    const messages = ref([]);
    const draft = ref('');
    const busy = ref(false);
    const hasState = ref(false);
    const logEl = ref(null);

    onMounted(async () => {
        hasState.value = await hasSessionState(sessionId);
    });

    async function send() {
        const q = draft.value.trim();
        if (!q || busy.value) return;
        draft.value = '';
        busy.value = true;
        messages.value.push({ role: 'user', text: q });
        const ai = { role: 'ai', text: '', streaming: true, refs: [], steps: [], searching: false, cached: false };
        messages.value.push(ai);
        scrollBottom();

        askStream({
            sessionId,
            question: q,
            spaceId: currentSpace(),
            onDelta: (d) => { ai.text += d; ai.searching = false; scrollBottom(); },
            onEvent: (ev) => {
                // M1-D 引用链路:refs 事件携带 kb_search 命中(块级,可点击定位)
                if (ev.type === 'tool_call_started') { ai.searching = true; return; }
                if (ev.type === 'refs') {
                    const hits = Array.isArray(ev.data) ? ev.data : (ev.data && ev.data.hits) || [];
                    const steps = (!Array.isArray(ev.data) && ev.data && ev.data.steps) || [];
                    if (steps.length) ai.steps = steps;
                    const seen = new Set(ai.refs.map(r => r.chunkId));
                    for (const h of hits) if (!seen.has(h.chunkId)) ai.refs.push(h);
                    scrollBottom();
                    return;
                }
                if (ev.type === 'cache_hit') { ai.cached = true; return; }
                if (ev.type === 'tool_call_done' && ev.data && ev.data.tool === 'kb_search' && ev.data.result) {
                    ai.searching = false;
                    try {
                        const parsed = JSON.parse(ev.data.result);
                        const seen = new Set(ai.refs.map(r => r.chunkId));
                        for (const h of (parsed.hits || [])) {
                            if (!seen.has(h.chunkId)) ai.refs.push(h);
                        }
                    } catch { /* 半包容忍 */ }
                    scrollBottom();
                }
            },
            onResult: (r) => { if (r) ai.text = r; },
            onError: (e) => { ai.text += `\n[出错了] ${e}`; },
            onDone: () => { ai.streaming = false; ai.searching = false; busy.value = false; scrollBottom(); },
        });
    }

    /** 引用芯片 → 原文页 + 块级锚点定位(M0 表"引用可点击定位原文":focus 传 snippet 前缀) */
    function openRef(r) {
        if (r.pageId) {
            router.push({ path: '/editor', query: { page: r.pageId, focus: (r.text || '').slice(0, 40) } });
        }
    }

    function scrollBottom() {
        nextTick(() => { if (logEl.value) logEl.value.scrollTop = logEl.value.scrollHeight; });
    }

    return { sessionId, messages, draft, busy, hasState, logEl, send, openRef };
  },
};
</script>

<style scoped>
.qa { max-width: 820px; margin: 0 auto; height: 100%; display: flex; }
.qa-card {
    flex: 1; display: flex; flex-direction: column;
    background: var(--fk-card-bg);
    border: 1px solid var(--fk-border);
    border-radius: var(--fk-card-radius);
    box-shadow: var(--fk-card-shadow);
    overflow: hidden;
}
.qa-log { flex: 1; overflow: auto; padding: 20px; }
.empty { text-align: center; padding: 80px 0 40px; color: var(--fk-text-secondary); }
.empty-icon {
    width: 56px; height: 56px; margin: 0 auto 12px; border-radius: 16px;
    background: var(--fk-primary-light); color: var(--fk-primary);
    display: flex; align-items: center; justify-content: center;
}
.empty-title { font-size: 16px; color: var(--fk-text-primary); margin: 0 0 4px; }
.empty-sub { font-size: 13px; margin: 0; }

.msg { margin: 10px 0; display: flex; }
.msg.user { justify-content: flex-end; }
.ai-wrap { max-width: 78%; display: flex; flex-direction: column; gap: 6px; }
.refs { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; }
.refs-label { font-size: 12px; color: var(--fk-text-secondary); }
.steps { display: flex; flex-direction: column; gap: 2px; }
.step-line { font-size: 11px; color: var(--fk-text-secondary); }
.ref-chip {
    padding: 3px 10px; font-size: 12px; cursor: pointer;
    border: 1px solid var(--fk-border); border-radius: 12px;
    background: var(--fk-card-bg); color: var(--fk-primary);
    display: inline-flex; align-items: center; gap: 5px;
}
.ref-chip:hover { border-color: var(--fk-primary); }
.ref-chip i { font-style: normal; color: var(--fk-text-secondary); }
.bubble {
    max-width: 78%; padding: 10px 14px;
    border-radius: 12px; white-space: pre-wrap; line-height: 1.6;
    font-size: 14px;
}
.msg.user .bubble { background: var(--fk-chat-user-bg); color: var(--fk-chat-user-text); }
.msg.ai .bubble {
    background: var(--fk-surface-muted); color: var(--fk-text-primary);
    border: 1px solid var(--fk-border);
}
.typing { color: var(--fk-text-secondary); }
.cursor { animation: blink 1s infinite; color: var(--fk-primary); }
@keyframes blink { 50% { opacity: 0; } }

.qa-input {
    display: flex; gap: 8px; padding: 14px 16px;
    border-top: 1px solid var(--fk-border); background: var(--fk-surface);
}
.qa-input input {
    flex: 1; padding: 10px 14px; font-size: 14px;
    border: 1px solid var(--fk-border); border-radius: 8px;
    background: var(--fk-card-bg); color: var(--fk-text-primary);
    outline: none;
}
.qa-input input:focus { border-color: var(--fk-primary); }
.qa-input button {
    padding: 10px 22px; border: 0; border-radius: 8px; cursor: pointer;
    background: var(--fk-primary); color: #fff; font-size: 14px;
}
.qa-input button:hover:not(:disabled) { background: var(--fk-primary-hover); }
.qa-input button:disabled { opacity: 0.55; cursor: default; }
</style>
