<template>
  <div class="settings-page">
    <h2>系统设置</h2>

    <!-- 模型配置(M0 表:管理界面配置、连通性测试、外连管控) -->
    <section class="card">
      <h3>模型配置 <span class="hint">(保存即生效:新会话使用新配置;密钥留空=沿用当前值)</span></h3>
      <div class="grid" v-if="cfg">
        <label>LLM Base URL<input v-model="form.llmBaseUrl" placeholder="https://…/compatible-mode/v1" /></label>
        <label>LLM API Key<input v-model="form.llmApiKey" type="password"
               :placeholder="cfg.llmApiKeySet ? '已配置(' + cfg.llmApiKeyMasked + '),留空不变' : '未配置'" /></label>
        <label>LLM 模型<input v-model="form.llmModel" placeholder="qwen-plus" /></label>
        <label>Embedding Base URL<input v-model="form.embedBaseUrl" placeholder="留空=关闭向量路(降级关键词)" /></label>
        <label>Embedding API Key<input v-model="form.embedApiKey" type="password"
               :placeholder="cfg.embedApiKeySet ? '已配置(' + cfg.embedApiKeyMasked + '),留空不变' : '未配置'" /></label>
        <label>Embedding 模型<input v-model="form.embedModel" placeholder="text-embedding-v3" /></label>
        <label>VLM Base URL(扫描件路由)<input v-model="form.vlmBaseUrl" placeholder="留空=扫描件导入报错" /></label>
        <label>VLM API Key<input v-model="form.vlmApiKey" type="password"
               :placeholder="cfg.vlmApiKeySet ? '已配置(' + cfg.vlmApiKeyMasked + '),留空不变' : '未配置'" /></label>
        <label>VLM 模型<input v-model="form.vlmModel" placeholder="qwen-vl-max" /></label>
        <label class="chk">
          <input type="checkbox" v-model="form.externalAllowed" />
          允许外连大模型(关闭后仅内网/回环地址可保存与测试,2.x 不出域基因)
        </label>
        <label class="chk">
          <input type="checkbox" v-model="form.mcpClientEnabled" />
          启用外部 MCP server 消费(mcp_list_tools/mcp_call_tool 工具注入会话)
        </label>
        <label>MCP Client URL<input v-model="form.mcpClientUrl" placeholder="http://host:port/mcp(Streamable HTTP)" /></label>
        <label>重排 provider
          <select v-model="form.rerankProvider">
            <option value="none">none(不重排, A/B 基线)</option>
            <option value="llm">llm(当前模型 listwise)</option>
            <option value="endpoint">endpoint(内网自托管 bge/Qwen3-Reranker)</option>
          </select>
        </label>
        <label>重排 endpoint URL<input v-model="form.rerankUrl" placeholder="http://rerank-inner:8080/rerank" /></label>
        <label>重排模型名(可选)<input v-model="form.rerankModel" placeholder="bge-reranker-v2-m3" /></label>
      </div>
      <div class="row">
        <button class="btn-primary" @click="save" :disabled="saving">{{ saving ? '保存中…' : '保存配置' }}</button>
        <button @click="testLlmClick" :disabled="testing">测试 LLM 连通</button>
        <button @click="testEmbedClick" :disabled="testing">测试 Embedding 连通</button>
        <button @click="testMcpClick" :disabled="testing">测试 MCP 连接</button>
        <span class="test-result" :class="testOk ? 'ok' : 'bad'" v-if="testMsg">{{ testMsg }}</span>
      </div>
    </section>

    <!-- LLM 用量与配额(M1-L) -->
    <section class="card" v-if="usage">
      <h3>LLM 用量(近 30 天) <span class="hint">本月 token:{{ usage.monthTokens }}</span></h3>
      <table class="users">
        <thead><tr><th>场景</th><th>调用数</th><th>tokens</th><th>成本估算(元)</th><th>平均延迟</th></tr></thead>
        <tbody>
          <tr v-for="u in usage.byScene" :key="u.SCENE ?? u.scene">
            <td>{{ u.SCENE ?? u.scene }}</td>
            <td>{{ u.CALLS ?? u.calls }}</td>
            <td>{{ u.TOKENS ?? u.tokens }}</td>
            <td>{{ Number(u.COST ?? u.cost ?? 0).toFixed(4) }}</td>
            <td>{{ Math.round(u.AVG_LATENCY_MS ?? u.avg_latency_ms ?? 0) }}ms</td>
          </tr>
        </tbody>
      </table>
      <div class="grid">
        <label>单价(元/千 token,入)<input v-model="form.llmPriceIn" placeholder="0=不计成本" /></label>
        <label>单价(元/千 token,出)<input v-model="form.llmPriceOut" placeholder="0=不计成本" /></label>
        <label>月度 token 配额(0=关闭护栏)<input v-model="form.quotaMonthlyTokens" placeholder="0" /></label>
      </div>
    </section>

    <!-- 连接器(M3):OA/网盘挂载目录同步 -->
    <section class="card">
      <h3>目录同步连接器 <span class="hint">(OA/网盘挂载目录 → 解析 → AI 起草候选)</span></h3>
      <div class="grid">
        <label class="chk"><input type="checkbox" v-model="form.connectorEnabled" /> 启用定时同步</label>
        <label>同步目录(服务器路径)<input v-model="form.connectorDir" placeholder="/mnt/oa-export" /></label>
        <label>同步间隔(分钟)<input v-model="form.connectorInterval" placeholder="30" /></label>
      </div>
      <div class="row">
        <button @click="syncNow" :disabled="syncing"><FkIcon name="refresh" :size="14" /><span>{{ syncing ? '同步中…' : '立即同步目录' }}</span></button>
        <span class="test-result" :class="testOk ? 'ok' : 'bad'" v-if="syncMsg">{{ syncMsg }}</span>
      </div>
    </section>

    <!-- 用户管理(M0 表:登录+用户管理) -->
    <section class="card">
      <h3>用户管理</h3>
      <table class="users">
        <thead><tr><th>用户名</th><th>显示名</th><th>角色</th><th>状态</th><th>操作</th></tr></thead>
        <tbody>
          <tr v-for="u in users" :key="u.ID ?? u.id">
            <td>{{ u.USERNAME ?? u.username }}</td>
            <td>{{ u.DISPLAY_NAME ?? u.display_name ?? '' }}</td>
            <td>
              <select :value="u.ROLE ?? u.role" @change="changeRole(u, $event.target.value)">
                <option value="USER">USER</option><option value="ADMIN">ADMIN</option>
              </select>
            </td>
            <td>
              <select :value="u.STATUS ?? u.status" @change="changeStatus(u, $event.target.value)">
                <option value="ACTIVE">ACTIVE</option><option value="DISABLED">DISABLED</option>
              </select>
            </td>
            <td><button class="btn-mini" @click="resetPwd(u)">重置密码</button></td>
          </tr>
        </tbody>
      </table>
      <div class="row">
        <input v-model="nu.username" placeholder="新用户名" class="small" />
        <input v-model="nu.password" type="password" placeholder="密码(≥6位)" class="small" />
        <select v-model="nu.role" class="small"><option value="USER">USER</option><option value="ADMIN">ADMIN</option></select>
        <button class="btn-primary" @click="createUser" :disabled="!nu.username.trim()">+ 创建用户</button>
      </div>
    </section>
  </div>
</template>

<script>
import { ref, reactive, onMounted } from 'vue';
import { getUser } from '../api/auth.js';
import * as admin from '../api/admin.js';
import FkIcon from '../components/FkIcon.vue';

export default {
  name: 'SettingsView',
  components: { FkIcon },
  setup() {
    const me = getUser() || {};
    const cfg = ref(null);
    const users = ref([]);
    const usage = ref(null);
    const form = reactive({ llmBaseUrl: '', llmApiKey: '', llmModel: '', embedBaseUrl: '', embedApiKey: '', embedModel: '', externalAllowed: true, mcpClientEnabled: false, mcpClientUrl: '', rerankProvider: 'none', llmPriceIn: '', llmPriceOut: '', quotaMonthlyTokens: '', vlmBaseUrl: '', vlmApiKey: '', vlmModel: '', connectorEnabled: false, connectorDir: '', connectorInterval: '30' });
    const syncing = ref(false);
    const syncMsg = ref('');
    const nu = reactive({ username: '', password: '', role: 'USER' });
    const saving = ref(false);
    const testing = ref(false);
    const testMsg = ref('');
    const testOk = ref(false);

    onMounted(async () => {
      if (me.role !== 'ADMIN') return; // 界面仅系统 ADMIN 可见(服务端同样强制)
      const c = await admin.getConfig();
      if (c) {
        cfg.value = c;
        form.llmBaseUrl = c.llmBaseUrl || '';
        form.llmModel = c.llmModel || '';
        form.embedBaseUrl = c.embedBaseUrl || '';
        form.embedModel = c.embedModel || '';
        form.externalAllowed = !!c.externalAllowed;
        form.mcpClientEnabled = !!c.mcpClientEnabled;
        form.mcpClientUrl = c.mcpClientUrl || '';
        form.rerankProvider = c.rerankProvider || 'none';
        form.rerankUrl = c.rerankUrl || '';
        form.rerankModel = c.rerankModel || '';
        form.llmPriceIn = c.llmPriceIn || '';
        form.llmPriceOut = c.llmPriceOut || '';
        form.quotaMonthlyTokens = c.quotaMonthlyTokens || '';
        form.vlmBaseUrl = c.vlmBaseUrl || '';
        form.vlmModel = c.vlmModel || '';
        form.connectorEnabled = !!c.connectorEnabled;
        form.connectorDir = c.connectorDir || '';
        form.connectorInterval = c.connectorInterval || '30';
      }
      users.value = await admin.listUsers();
      usage.value = await admin.getLlmUsage(30);
    });

    async function save() {
      saving.value = true;
      testMsg.value = '';
      try {
        const payload = {
          llmBaseUrl: form.llmBaseUrl, llmModel: form.llmModel,
          embedBaseUrl: form.embedBaseUrl, embedModel: form.embedModel,
          externalAllowed: String(form.externalAllowed),
          mcpClientEnabled: String(form.mcpClientEnabled),
          mcpClientUrl: form.mcpClientUrl,
          rerankProvider: form.rerankProvider,
          rerankUrl: form.rerankUrl,
          rerankModel: form.rerankModel,
          llmPriceIn: form.llmPriceIn, llmPriceOut: form.llmPriceOut,
          quotaMonthlyTokens: form.quotaMonthlyTokens,
          vlmBaseUrl: form.vlmBaseUrl, vlmModel: form.vlmModel,
          connectorEnabled: String(form.connectorEnabled),
          connectorDir: form.connectorDir,
          connectorInterval: form.connectorInterval,
        };
        if (form.vlmApiKey) payload.vlmApiKey = form.vlmApiKey;
        if (form.llmApiKey) payload.llmApiKey = form.llmApiKey;
        if (form.embedApiKey) payload.embedApiKey = form.embedApiKey;
        const r = await admin.saveConfig(payload);
        testMsg.value = r.ok ? '已保存,新会话生效' : '保存失败: ' + r.status;
        testOk.value = r.ok;
        if (r.ok) cfg.value = await admin.getConfig();
      } finally { saving.value = false; }
    }

    async function testLlmClick() {
      testing.value = true; testMsg.value = '';
      try {
        const r = await admin.testLlm({ baseUrl: form.llmBaseUrl, model: form.llmModel,
          ...(form.llmApiKey ? { apiKey: form.llmApiKey } : {}) });
        testOk.value = !!r.ok;
        testMsg.value = r.ok ? `LLM 连通 OK(${r.latencyMs}ms):${r.reply || ''}` : 'LLM 测试失败: ' + r.error;
      } finally { testing.value = false; }
    }

    async function testEmbedClick() {
      testing.value = true; testMsg.value = '';
      try {
        const r = await admin.testEmbed({ baseUrl: form.embedBaseUrl, model: form.embedModel,
          ...(form.embedApiKey ? { apiKey: form.embedApiKey } : {}) });
        testOk.value = !!r.ok;
        testMsg.value = r.ok ? `Embedding 连通 OK(${r.latencyMs}ms, ${r.dimensions} 维)` : 'Embedding 测试失败: ' + r.error;
      } finally { testing.value = false; }
    }

    async function testMcpClick() {
      testing.value = true; testMsg.value = '';
      try {
        const r = await admin.testMcp();
        testOk.value = !!r.ok;
        testMsg.value = r.ok
          ? `MCP 连接 OK:${(r.tools || []).length} 个远端工具(${(r.tools || []).map(t => t.name).join(', ')})`
          : 'MCP 测试失败: ' + r.error;
      } finally { testing.value = false; }
    }

    async function syncNow() {
      syncing.value = true;
      syncMsg.value = '';
      try {
        const r = await admin.syncConnector();
        syncMsg.value = r.ok ? `同步完成:新建草稿 ${r.body.drafted} 篇` : '同步失败(HTTP ' + r.status + ')';
      } finally {
        syncing.value = false;
      }
    }

    async function createUser() {
      const r = await admin.createUser({ username: nu.username.trim(), password: nu.password, role: nu.role });
      if (!r.ok) { alert('创建失败(HTTP ' + r.status + ')'); return; }
      nu.username = ''; nu.password = '';
      users.value = await admin.listUsers();
    }

    const uid = (u) => u.ID ?? u.id;
    async function changeRole(u, role) {
      const r = await admin.setUserRole(uid(u), role);
      if (!r.ok) alert('改角色失败(HTTP ' + r.status + ')');
      users.value = await admin.listUsers();
    }
    async function changeStatus(u, status) {
      const r = await admin.setUserStatus(uid(u), status);
      if (!r.ok) alert('改状态失败(HTTP ' + r.status + ')');
      users.value = await admin.listUsers();
    }
    async function resetPwd(u) {
      const pwd = window.prompt(`为 ${u.USERNAME ?? u.username} 设置新密码(≥6 位):`);
      if (!pwd || pwd.length < 6) return;
      const r = await admin.resetPassword(uid(u), pwd);
      alert(r.ok ? '已重置' : '重置失败(HTTP ' + r.status + ')');
    }

    return { cfg, users, usage, form, nu, saving, testing, testMsg, testOk, syncing, syncMsg,
             save, testLlmClick, testEmbedClick, testMcpClick, syncNow, createUser, changeRole, changeStatus, resetPwd };
  },
};
</script>

<style scoped>
.settings-page { max-width: 900px; margin: 0 auto; }
.settings-page h2 { font-size: 18px; color: var(--fk-text-primary); margin: 0 0 14px; }
.card {
  background: var(--fk-card-bg); border: 1px solid var(--fk-border);
  border-radius: var(--fk-card-radius); padding: 16px 18px; margin-bottom: 16px;
}
.card h3 { margin: 0 0 12px; font-size: 15px; color: var(--fk-text-primary); }
.hint { font-size: 12px; font-weight: 400; color: var(--fk-text-secondary); }
.grid { display: grid; grid-template-columns: 1fr 1fr; gap: 10px 14px; }
.grid label { display: flex; flex-direction: column; gap: 4px; font-size: 12px; color: var(--fk-text-secondary); }
.grid label.chk { flex-direction: row; align-items: center; gap: 8px; grid-column: 1 / -1; }
.grid input {
  border: 1px solid var(--fk-border); border-radius: 8px; padding: 7px 10px;
  background: var(--fk-surface-muted); color: var(--fk-text-regular); font-size: 13px;
}
.row { display: flex; gap: 8px; align-items: center; margin-top: 12px; flex-wrap: wrap; }
.row input.small, .row select.small {
  border: 1px solid var(--fk-border); border-radius: 8px; padding: 6px 8px;
  background: var(--fk-card-bg); color: var(--fk-text-regular); font-size: 13px;
}
button {
  padding: 7px 14px; cursor: pointer; font-size: 13px;
  border: 1px solid var(--fk-border); border-radius: 8px;
  background: var(--fk-card-bg); color: var(--fk-text-regular);
  display: inline-flex; align-items: center; gap: 6px;
}
button:disabled { opacity: 0.55; cursor: default; }
.btn-primary { background: var(--fk-primary); border-color: var(--fk-primary); color: #fff; }
.btn-mini { padding: 2px 10px; font-size: 12px; }
.test-result { font-size: 12px; }
.test-result.ok { color: var(--fk-success); }
.test-result.bad { color: var(--fk-danger); }
.users { width: 100%; border-collapse: collapse; font-size: 13px; }
.users th, .users td { text-align: left; padding: 6px 8px; border-bottom: 1px solid var(--fk-border); color: var(--fk-text-regular); }
.users select {
  border: 1px solid var(--fk-border); border-radius: 6px; padding: 3px 6px;
  background: var(--fk-card-bg); color: var(--fk-text-regular); font-size: 12px;
}
</style>
