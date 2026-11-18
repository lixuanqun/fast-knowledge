<template>
  <div class="qa">
    <div class="qa-head">
      <h2>知识问答</h2>
      <p class="sub">带引用回答 · 会话 {{ sessionId }}{{ hasState ? ' · 有历史状态' : '' }}</p>
    </div>

    <div class="qa-log" ref="logEl">
      <div v-for="(m, i) in messages" :key="i" :class="['msg', m.role]">
        <div v-if="m.role === 'user'" class="bubble">{{ m.text }}</div>
        <div v-else class="bubble">
            <span class="typing" v-if="m.streaming && !m.text">思考中…</span>
            <span>{{ m.text }}</span>
            <span class="cursor" v-if="m.streaming">▍</span>
        </div>
      </div>
    </div>

    <div class="qa-input">
      <input v-model="draft" placeholder="问点知识…（如：A 类设备的检修周期是多少）"
             @keyup.enter="send" :disabled="busy" />
      <button @click="send" :disabled="busy || !draft.trim()">{{ busy ? '回答中…' : '提问' }}</button>
    </div>
  </div>
</template>

<script>
import { ref, nextTick, onMounted } from 'vue';
import { askStream, hasSessionState } from '../api/qa.js';

export default {
  name: 'QaView',
  setup() {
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
        const ai = { role: 'ai', text: '', streaming: true };
        messages.value.push(ai);
        scrollBottom();

        askStream({
            sessionId,
            question: q,
            onDelta: (d) => { ai.text += d; scrollBottom(); },
            onResult: (r) => { if (r) ai.text = r; },
            onError: (e) => { ai.text += `\n[出错了] ${e}`; },
            onDone: () => { ai.streaming = false; busy.value = false; scrollBottom(); },
        });
    }

    function scrollBottom() {
        nextTick(() => { if (logEl.value) logEl.value.scrollTop = logEl.value.scrollHeight; });
    }

    return { sessionId, messages, draft, busy, hasState, logEl, send };
  },
};
</script>

<style scoped>
.qa { max-width: 760px; margin: 0 auto; display: flex; flex-direction: column; height: 100%; }
.qa-head h2 { margin: 0 0 4px; }
.qa-head .sub { color: #64748b; font-size: 13px; margin: 0 0 16px; }
.qa-log { flex: 1; overflow: auto; padding: 8px; background: #fff; border: 1px solid #e2e8f0; border-radius: 10px; }
.msg { margin: 8px 0; display: flex; }
.msg.user { justify-content: flex-end; }
.bubble { max-width: 78%; padding: 10px 14px; border-radius: 12px; white-space: pre-wrap; line-height: 1.6; }
.msg.user .bubble { background: #2563eb; color: #fff; }
.msg.ai .bubble { background: #f1f5f9; color: #0f172a; }
.typing { color: #94a3b8; }
.cursor { animation: blink 1s infinite; color: #2563eb; }
@keyframes blink { 50% { opacity: 0; } }
.qa-input { display: flex; gap: 8px; margin-top: 12px; }
.qa-input input { flex: 1; padding: 10px 14px; border: 1px solid #cbd5e1; border-radius: 8px; font-size: 14px; }
.qa-input button { padding: 10px 22px; background: #2563eb; color: #fff; border: 0; border-radius: 8px; cursor: pointer; }
.qa-input button:disabled { background: #93c5fd; }
</style>
