<template>
  <div class="agents-page">
    <div class="ag-head">
      <h2>Agent 工作台</h2>
      <div class="head-actions">
        <label class="file-label"><FkIcon name="package" :size="14" /> 导入 skill.json<input type="file" accept=".json" @change="onImport" /></label>
        <button class="btn-primary" @click="openEdit(null)"><FkIcon name="plus" :size="14" /><span>新建 Agent</span></button>
      </div>
    </div>

    <div class="ag-list">
      <div class="ag-card" v-for="a in agents" :key="a.ID ?? a.id">
        <div class="ag-main">
          <div class="ag-title">
            {{ a.NAME ?? a.name }}
            <span class="badge">{{ a.KIND ?? a.kind }}</span>
            <span class="badge off" v-if="(a.ENABLED ?? a.enabled) != 1">停用</span>
          </div>
          <div class="ag-meta">工具:{{ a.TOOLS ?? a.tools }} · 空间:{{ a.SPACE_ID ?? a.space_id ?? '全部' }}</div>
        </div>
        <div class="cand-actions">
          <button @click="openRun(a)"><FkIcon name="play" :size="13" /><span>运行</span></button>
          <button @click="openEdit(a)">编辑</button>
          <button @click="downloadSkill(a)"><FkIcon name="download" :size="13" /><span>Skill 包</span></button>
          <button class="btn-danger" @click="del(a)">删除</button>
        </div>
      </div>
      <div class="empty" v-if="!agents.length">还没有自定义 agent。新建一个,或导入 skill.json。</div>
    </div>

    <!-- 编辑对话框 -->
    <div class="modal-mask" v-if="editOpen" @click.self="editOpen = false">
      <div class="modal">
        <h3>{{ editing.id ? '编辑 Agent' : '新建 Agent' }}</h3>
        <label class="fld"><span>名称(不含 -)</span><input v-model="editing.name" :disabled="!!editing.id" /></label>
        <label class="fld"><span>类型</span>
          <select v-model="editing.kind">
            <option>QA</option><option>INSPECT</option><option>WRITING</option><option>CUSTOM</option>
          </select>
        </label>
        <label class="fld"><span>系统提示(流程知识)</span><textarea rows="6" v-model="editing.sysPrompt"></textarea></label>
        <label class="fld"><span>工具(逗号分隔:kb_search,kb_deep_search,mcp)</span><input v-model="editing.tools" /></label>
        <label class="fld chk"><input type="checkbox" v-model="editing.enabled" /> 启用</label>
        <div class="modal-actions">
          <button @click="editOpen = false">取消</button>
          <button class="btn-primary" @click="saveEdit">保存</button>
        </div>
      </div>
    </div>

    <!-- 运行对话框 -->
    <div class="modal-mask" v-if="runOpen" @click.self="runOpen = false">
      <div class="modal">
        <h3>运行 {{ running.name }}</h3>
        <label class="fld"><span>输入</span><textarea rows="3" v-model="runInput" :disabled="runningBusy"></textarea></label>
        <pre class="run-out">{{ runOut }}</pre>
        <div class="modal-actions">
          <button @click="runOpen = false">关闭</button>
          <button class="btn-primary" @click="doRun" :disabled="runningBusy || !runInput.trim()">
            {{ runningBusy ? '运行中…' : '运行' }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<script>
import { ref, reactive, onMounted } from 'vue';
import * as agentsApi from '../api/agents.js';
import { authHeaders } from '../api/auth.js';
import FkIcon from '../components/FkIcon.vue';

export default {
  name: 'AgentsView',
  components: { FkIcon },
  setup() {
    const agents = ref([]);
    const editOpen = ref(false);
    const editing = reactive({ id: '', name: '', kind: 'CUSTOM', sysPrompt: '', tools: 'kb_search', enabled: true });
    const runOpen = ref(false);
    const running = reactive({ id: '', name: '' });
    const runInput = ref('');
    const runOut = ref('');
    const runningBusy = ref(false);

    onMounted(refresh);
    async function refresh() { agents.value = await agentsApi.listAgents(); }

    function openEdit(a) {
      editing.id = a ? (a.ID ?? a.id) : '';
      editing.name = a ? (a.NAME ?? a.name) : '';
      editing.kind = a ? (a.KIND ?? a.kind) : 'CUSTOM';
      editing.sysPrompt = a ? (a.SYS_PROMPT ?? '') : '你是企业知识工作助手。回答基于检索结果并引用来源。';
      editing.tools = a ? (a.TOOLS ?? 'kb_search') : 'kb_search';
      editing.enabled = a ? (a.ENABLED ?? 1) == 1 : true;
      editOpen.value = true;
    }

    async function saveEdit() {
      const payload = { name: editing.name.trim(), kind: editing.kind, sysPrompt: editing.sysPrompt,
                        tools: editing.tools, enabled: editing.enabled };
      const r = editing.id ? await agentsApi.updateAgent(editing.id, payload)
                           : await agentsApi.createAgent(payload);
      if (!r.ok) { alert('保存失败(HTTP ' + r.status + ')'); return; }
      editOpen.value = false;
      await refresh();
    }

    async function del(a) {
      if (!window.confirm(`删除 agent「${a.NAME ?? a.name}」?`)) return;
      await agentsApi.deleteAgent(a.ID ?? a.id);
      await refresh();
    }

    function downloadSkill(a) {
      // 带鉴权下载:fetch blob(直接 a.href 不带 Authorization)
      fetch(agentsApi.skillZipUrl(a.ID ?? a.id), { headers: authHeaders() })
        .then(r => r.blob())
        .then(blob => {
          const url = URL.createObjectURL(blob);
          const el = document.createElement('a');
          el.href = url;
          el.download = (a.NAME ?? a.name) + '-skill.zip';
          el.click();
          setTimeout(() => URL.revokeObjectURL(url), 5000);
        });
    }

    async function onImport(ev) {
      const file = ev.target.files && ev.target.files[0];
      ev.target.value = '';
      if (!file) return;
      const text = await file.text();
      const r = await agentsApi.importSkill(text);
      if (!r.ok) { alert('导入失败(HTTP ' + r.status + ')'); return; }
      await refresh();
    }

    function openRun(a) {
      running.id = a.ID ?? a.id;
      running.name = a.NAME ?? a.name;
      runInput.value = '';
      runOut.value = '';
      runOpen.value = true;
    }

    function doRun() {
      runningBusy.value = true;
      runOut.value = '';
      agentsApi.runAgentStream(running.id, runInput.value, {
        onDelta: (d) => { runOut.value += d; },
        onResult: (r) => { if (r) runOut.value = r; },
        onError: (e) => { runOut.value += '\n[错误] ' + e; },
        onDone: () => { runningBusy.value = false; },
      });
    }

    return { agents, editOpen, editing, runOpen, running, runInput, runOut, runningBusy,
             openEdit, saveEdit, del, downloadSkill, onImport, openRun, doRun };
  },
};
</script>

<style scoped>
.agents-page { max-width: 960px; margin: 0 auto; }
.ag-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.ag-head h2 { margin: 0; font-size: 18px; color: var(--fk-text-primary); }
.head-actions { display: flex; gap: 8px; align-items: center; }
.file-label {
  font-size: 13px; color: var(--fk-text-regular); cursor: pointer;
  border: 1px solid var(--fk-border); border-radius: 8px; padding: 7px 12px;
  background: var(--fk-card-bg); position: relative; overflow: hidden;
  display: inline-flex; align-items: center; gap: 6px;
}
.file-label input { position: absolute; inset: 0; opacity: 0; cursor: pointer; }
.ag-list { display: flex; flex-direction: column; gap: 10px; }
.ag-card {
    display: flex; justify-content: space-between; gap: 12px; align-items: center;
    background: var(--fk-card-bg); border: 1px solid var(--fk-border);
    border-radius: var(--fk-card-radius); padding: 14px 16px;
}
.ag-title { font-size: 15px; font-weight: 600; color: var(--fk-text-primary); }
.ag-meta { font-size: 12px; color: var(--fk-text-secondary); margin-top: 4px; }
.badge {
    display: inline-block; font-size: 11px; padding: 1px 8px; border-radius: 10px; margin-left: 6px;
    background: var(--fk-primary-light); color: var(--fk-primary);
}
.badge.off { background: var(--fk-surface-muted); color: var(--fk-text-secondary); }
button {
  padding: 7px 14px; cursor: pointer; font-size: 13px;
  border: 1px solid var(--fk-border); border-radius: 8px;
  background: var(--fk-card-bg); color: var(--fk-text-regular);
  display: inline-flex; align-items: center; gap: 6px;
}
button:hover:not(:disabled) { border-color: var(--fk-primary); color: var(--fk-primary); }
button:disabled { opacity: 0.55; cursor: default; }
.btn-primary { background: var(--fk-primary); border-color: var(--fk-primary); color: #fff; }
.btn-primary:hover:not(:disabled) { opacity: 0.88; color: #fff; }
.btn-danger:hover:not(:disabled) { border-color: var(--fk-danger); color: var(--fk-danger); }
.cand-actions { display: flex; gap: 6px; }
.empty {
    padding: 48px 0; text-align: center; color: var(--fk-text-secondary); font-size: 14px;
    background: var(--fk-card-bg); border: 1px dashed var(--fk-border); border-radius: var(--fk-card-radius);
}
.modal-mask {
    position: fixed; inset: 0; z-index: 50; background: rgba(0,0,0,0.45);
    display: flex; align-items: center; justify-content: center;
}
.modal {
    width: 620px; max-width: 92vw; max-height: 88vh; overflow: auto;
    background: var(--fk-card-bg); border: 1px solid var(--fk-border);
    border-radius: var(--fk-card-radius); padding: 20px 22px;
}
.modal h3 { margin: 0 0 14px; font-size: 16px; color: var(--fk-text-primary); }
.fld { display: block; margin-bottom: 12px; }
.fld span { display: block; font-size: 13px; color: var(--fk-text-secondary); margin-bottom: 5px; }
.fld input, .fld textarea, .fld select {
    width: 100%; box-sizing: border-box; border: 1px solid var(--fk-border); border-radius: 8px;
    background: var(--fk-card-bg); color: var(--fk-text-regular); padding: 8px 10px;
    font-size: 13px; font-family: inherit; resize: vertical;
}
.fld.chk { display: flex; align-items: center; gap: 8px; }
.fld.chk input { width: auto; }
.modal-actions { display: flex; justify-content: flex-end; gap: 8px; }
.run-out {
    background: var(--fk-surface-muted); border: 1px solid var(--fk-border); border-radius: 8px;
    padding: 10px; font-size: 12px; white-space: pre-wrap; max-height: 260px; overflow: auto;
    color: var(--fk-text-regular);
}
</style>
