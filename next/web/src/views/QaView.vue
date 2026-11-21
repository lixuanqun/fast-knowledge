<template>
  <div class="qa">
    <div class="qa-card">
      <div class="qa-log" ref="logEl">
        <div v-if="!messages.length" class="empty">
          <div class="empty-icon">💬</div>
          <p class="empty-title">问问你的知识库</p>
          <p class="empty-sub">回答带引用来源，可点击定位原文</p>
        </div>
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
.empty-icon { font-size: 40px; margin-bottom: 8px; }
.empty-title { font-size: 16px; color: var(--fk-text-primary); margin: 0 0 4px; }
.empty-sub { font-size: 13px; margin: 0; }

.msg { margin: 10px 0; display: flex; }
.msg.user { justify-content: flex-end; }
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
