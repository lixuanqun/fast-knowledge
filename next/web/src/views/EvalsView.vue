<template>
  <div class="evals-page">
    <div class="ev-head">
      <h2>评测闭环 · golden set 门禁</h2>
      <div class="head-actions">
        <select v-model="datasetId" @change="loadDataset" class="sel">
          <option value="">— 选择数据集 —</option>
          <option v-for="d in datasets" :key="d.ID ?? d.id" :value="d.ID ?? d.id">
            {{ d.NAME ?? d.name }} (top{{ d.TOP_K ?? d.top_k }})
          </option>
        </select>
        <input v-model="newDsName" placeholder="新数据集名" class="small" />
        <button @click="createDs" :disabled="!newDsName.trim()">+ 数据集</button>
      </div>
    </div>

    <div v-if="datasetId" class="card">
      <div class="row">
        <button class="btn-primary" @click="run(false)" :disabled="running"><FkIcon name="play" :size="13" /><span>跑检索评测</span></button>
        <button @click="run(true)" :disabled="running"><FkIcon name="play" :size="13" /><span>含生成忠实度(LLM judge)</span></button>
        <span class="hint" v-if="running">运行中…</span>
      </div>

      <div class="metrics" v-if="metrics">
        <div class="m-card"><div class="m-num">{{ metrics.cases }}</div><div class="m-label">用例数</div></div>
        <div class="m-card"><div class="m-num">{{ (metrics.recall_at_k * 100).toFixed(1) }}%</div><div class="m-label">recall@k</div></div>
        <div class="m-card"><div class="m-num">{{ (metrics.mrr * 100).toFixed(1) }}%</div><div class="m-label">MRR</div></div>
        <div class="m-card"><div class="m-num">{{ (metrics.keyword_hit_rate * 100).toFixed(1) }}%</div><div class="m-label">关键词命中</div></div>
        <div class="m-card" v-if="metrics.faithfulness != null"><div class="m-num">{{ (metrics.faithfulness * 100).toFixed(1) }}%</div><div class="m-label">忠实度</div></div>
        <div class="m-card"><div class="m-num">{{ Math.round(metrics.avg_latency_ms) }}ms</div><div class="m-label">平均延迟</div></div>
      </div>

      <h4>用例</h4>
      <table class="tbl">
        <thead><tr><th>问题</th><th>期望页面 id</th><th>期望关键词</th><th></th></tr></thead>
        <tbody>
          <tr v-for="c in cases" :key="c.ID ?? c.id">
            <td>{{ c.QUESTION ?? c.question }}</td>
            <td class="mono">{{ c.EXPECTED_PAGE_IDS ?? c.expected_page_ids ?? '' }}</td>
            <td>{{ c.EXPECTED_KEYWORDS ?? c.expected_keywords ?? '' }}</td>
            <td><button class="btn-mini" @click="delCase(c)">删</button></td>
          </tr>
        </tbody>
      </table>
      <div class="row">
        <input v-model="nc.question" placeholder="问题" class="grow" />
        <input v-model="nc.expectedPageIds" placeholder="期望页面id,逗号分隔" class="grow" />
        <input v-model="nc.expectedKeywords" placeholder="期望关键词,逗号分隔" class="grow" />
        <button @click="addCase" :disabled="!nc.question.trim()">+ 用例</button>
      </div>

      <h4>最近运行</h4>
      <table class="tbl">
        <thead><tr><th>run</th><th>状态</th><th>judge</th><th>完成时间</th><th></th></tr></thead>
        <tbody>
          <tr v-for="r in runs" :key="r.ID ?? r.id">
            <td class="mono">{{ (r.ID ?? r.id).slice(0, 10) }}</td>
            <td>{{ r.STATUS ?? r.status }}</td>
            <td>{{ (r.WITH_JUDGE ?? r.with_judge) == 1 ? '✓' : '' }}</td>
            <td>{{ r.FINISHED_AT ?? r.finished_at ?? '—' }}</td>
            <td><button class="btn-mini" @click="showRun(r.ID ?? r.id)">查看</button></td>
          </tr>
        </tbody>
      </table>

      <div v-if="runDetail" class="run-detail">
        <h4>run {{ runDetail.run.ID ?? runDetail.run.id }} 明细</h4>
        <table class="tbl">
          <thead><tr><th>问题</th><th>recall</th><th>首命中位</th><th>关键词</th><th>忠实度</th><th>ms</th></tr></thead>
          <tbody>
            <tr v-for="it in runDetail.items" :key="it.ID ?? it.id">
              <td>{{ it.QUESTION ?? it.question }}</td>
              <td>{{ ((it.RECALL ?? it.recall) * 100).toFixed(0) }}%</td>
              <td>{{ it.FIRST_HIT_RANK ?? it.first_hit_rank ?? '—' }}</td>
              <td>{{ (it.KEYWORD_HIT ?? it.keyword_hit) == 1 ? '✓' : '✗' }}</td>
              <td>{{ (it.FAITHFULNESS ?? it.faithfulness) != null ? ((it.FAITHFULNESS ?? it.faithfulness) * 100).toFixed(0) + '%' : '—' }}</td>
              <td>{{ it.LATENCY_MS ?? it.latency_ms }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
    <div v-else class="empty">选择或创建数据集开始。golden set 建议从真实用户查询沉淀(缺口日志是好题源)。</div>
  </div>
</template>

<script>
import { ref, reactive, onMounted } from 'vue';
import * as evals from '../api/evals.js';
import { currentSpace } from '../api/spaces.js';
import FkIcon from '../components/FkIcon.vue';

export default {
  name: 'EvalsView',
  components: { FkIcon },
  setup() {
    const datasets = ref([]);
    const datasetId = ref('');
    const cases = ref([]);
    const runs = ref([]);
    const metrics = ref(null);
    const runDetail = ref(null);
    const running = ref(false);
    const newDsName = ref('');
    const nc = reactive({ question: '', expectedPageIds: '', expectedKeywords: '' });

    onMounted(async () => { datasets.value = await evals.listDatasets(); });

    async function createDs() {
      const r = await evals.createDataset(newDsName.value.trim(), currentSpace(), 5);
      if (!r.ok) { alert('创建失败(HTTP ' + r.status + ')'); return; }
      newDsName.value = '';
      datasets.value = await evals.listDatasets();
      datasetId.value = r.body.ID ?? r.body.id;
      await loadDataset();
    }

    async function loadDataset() {
      metrics.value = null;
      runDetail.value = null;
      if (!datasetId.value) { cases.value = []; runs.value = []; return; }
      cases.value = await evals.listCases(datasetId.value);
      runs.value = await evals.listRuns(datasetId.value);
      if (runs.value.length) await showRun(runs.value[0].ID ?? runs.value[0].id);
    }

    async function addCase() {
      const r = await evals.createCase(datasetId.value, {
        question: nc.question.trim(),
        expectedPageIds: nc.expectedPageIds.trim(),
        expectedKeywords: nc.expectedKeywords.trim(),
      });
      if (!r.ok) { alert('加用例失败(HTTP ' + r.status + ')'); return; }
      nc.question = ''; nc.expectedPageIds = ''; nc.expectedKeywords = '';
      cases.value = await evals.listCases(datasetId.value);
    }

    async function delCase(c) {
      const id = c.ID ?? c.id;
      const resp = await fetch('/api/evals/cases/' + id, {
        method: 'DELETE',
        headers: { Authorization: 'Bearer ' + localStorage.getItem('fk-token') },
      });
      if (resp.ok) cases.value = await evals.listCases(datasetId.value);
    }

    async function run(withJudge) {
      running.value = true;
      try {
        const r = await evals.startRun(datasetId.value, withJudge);
        if (!r.ok) { alert('触发失败(HTTP ' + r.status + ')'); return; }
        // 轮询 run 完成
        for (let i = 0; i < 60; i++) {
          await new Promise(res => setTimeout(res, 2000));
          const detail = await evals.getRun(r.body.runId);
          const st = detail && (detail.run.STATUS ?? detail.run.status);
          if (st === 'DONE' || st === 'FAILED') {
            runDetail.value = detail;
            metrics.value = detail.run.METRICS_JSON ? JSON.parse(detail.run.METRICS_JSON) : null;
            break;
          }
        }
        runs.value = await evals.listRuns(datasetId.value);
      } finally { running.value = false; }
    }

    async function showRun(runId) {
      runDetail.value = await evals.getRun(runId);
      metrics.value = runDetail.value && runDetail.value.run.METRICS_JSON
        ? JSON.parse(runDetail.value.run.METRICS_JSON) : null;
    }

    return { datasets, datasetId, cases, runs, metrics, runDetail, running, newDsName, nc,
             createDs, loadDataset, addCase, delCase, run, showRun };
  },
};
</script>

<style scoped>
.evals-page { max-width: 1060px; margin: 0 auto; }
.ev-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.ev-head h2 { margin: 0; font-size: 18px; color: var(--fk-text-primary); }
.head-actions { display: flex; gap: 8px; }
.sel, .small, .grow {
  border: 1px solid var(--fk-border); border-radius: 8px; padding: 6px 10px;
  background: var(--fk-card-bg); color: var(--fk-text-regular); font-size: 13px;
}
.grow { flex: 1; min-width: 140px; }
button {
  padding: 7px 14px; cursor: pointer; font-size: 13px;
  border: 1px solid var(--fk-border); border-radius: 8px;
  background: var(--fk-card-bg); color: var(--fk-text-regular);
  display: inline-flex; align-items: center; gap: 6px;
}
button:disabled { opacity: 0.55; cursor: default; }
.btn-primary { background: var(--fk-primary); border-color: var(--fk-primary); color: #fff; }
.btn-mini { padding: 2px 10px; font-size: 12px; }
.card {
  background: var(--fk-card-bg); border: 1px solid var(--fk-border);
  border-radius: var(--fk-card-radius); padding: 16px 18px;
}
.row { display: flex; gap: 8px; align-items: center; margin: 8px 0; flex-wrap: wrap; }
.hint { font-size: 12px; color: var(--fk-text-secondary); }
.metrics { display: grid; grid-template-columns: repeat(auto-fit, minmax(110px, 1fr)); gap: 8px; margin: 12px 0; }
.m-card { border: 1px solid var(--fk-border); border-radius: 8px; padding: 8px; text-align: center; }
.m-num { font-size: 18px; font-weight: 700; color: var(--fk-primary); }
.m-label { font-size: 11px; color: var(--fk-text-secondary); }
.tbl { width: 100%; border-collapse: collapse; font-size: 12px; margin: 6px 0 10px; }
.tbl th, .tbl td { text-align: left; padding: 5px 8px; border-bottom: 1px solid var(--fk-border); color: var(--fk-text-regular); }
.mono { font-family: monospace; font-size: 11px; }
h4 { margin: 12px 0 4px; font-size: 13px; color: var(--fk-text-primary); }
.empty { padding: 48px 0; text-align: center; color: var(--fk-text-secondary); font-size: 14px;
  background: var(--fk-card-bg); border: 1px dashed var(--fk-border); border-radius: var(--fk-card-radius); }
.run-detail { margin-top: 10px; }
</style>
