<template>
  <div class="review-page">
    <div class="rv-head">
      <h2>审核转正 · AI 起草候选</h2>
      <div class="head-actions">
        <button @click="doExport" :disabled="exporting" title="全量导出:页面/解析产物/审核与问答留痕(ZIP)">
          <FkIcon name="download" :size="14" /><span>{{ exporting ? '导出中…' : '导出数据' }}</span>
        </button>
        <button @click="pickFile" :disabled="importing"><FkIcon name="upload" :size="14" /><span>导入文档</span></button>
        <input type="file" ref="fileInput" class="hidden-file"
               accept=".txt,.md,.html,.htm,.pdf" @change="onFilePicked" />
        <button class="btn-primary" @click="openDraftDialog" :disabled="drafting"><FkIcon name="sparkle" :size="14" /><span>AI 起草页面</span></button>
      </div>
    </div>

    <!-- 采纳率观测卡(战略指令 §4.2-2:M0 验收增加"AI 起草采纳率"观测) -->
    <div class="stats-row" v-if="stats">
      <div class="stat-card">
        <div class="stat-num">{{ stats.aiDrafts }}</div>
        <div class="stat-label">AI 起草</div>
      </div>
      <div class="stat-card">
        <div class="stat-num warn">{{ stats.pending }}</div>
        <div class="stat-label">待审核</div>
      </div>
      <div class="stat-card">
        <div class="stat-num ok">{{ stats.publishedAsIs }}</div>
        <div class="stat-label">原样转正</div>
      </div>
      <div class="stat-card">
        <div class="stat-num ok">{{ stats.publishedEdited }}</div>
        <div class="stat-label">编辑后转正</div>
      </div>
      <div class="stat-card">
        <div class="stat-num danger">{{ stats.rejected }}</div>
        <div class="stat-label">驳回</div>
      </div>
      <div class="stat-card">
        <div class="stat-num warn">{{ stats.openGaps ?? 0 }}</div>
        <div class="stat-label">待补缺口</div>
      </div>
      <div class="stat-card">
        <div class="stat-num danger">{{ stats.openConflicts ?? 0 }}</div>
        <div class="stat-label">待裁冲突</div>
      </div>
      <div class="stat-card">
        <div class="stat-num">{{ stats.activity7d ?? 0 }}</div>
        <div class="stat-label">7日活跃</div>
      </div>
      <div class="stat-card">
        <div class="stat-num ok">{{ stats.verifyCoverage ?? 0 }}%</div>
        <div class="stat-label">验证覆盖率</div>
      </div>
      <div class="stat-card accent">
        <div class="stat-num">{{ stats.adoptionRate }}%</div>
        <div class="stat-label">采纳率</div>
      </div>
    </div>

    <!-- 知识缺口(M1-A 感知层):检索零命中累积;巡检自动起草,人只裁决 -->
    <div class="gap-section" v-if="gaps.length">
      <div class="gap-head">
        <h3>知识缺口 · 检索无命中<span class="gap-hint">(巡检会自动起草候选,也可直接在下方忽略)</span></h3>
        <button @click="runInspection" :disabled="inspecting">
          {{ inspecting ? '巡检起草中…' : '' }}<FkIcon v-if="!inspecting" name="search" :size="14" /><span v-if="!inspecting">立即巡检</span>
        </button>
      </div>
      <div class="gap-list">
        <div class="gap-chip" v-for="g in gaps" :key="g.id">
          <span class="gap-q">{{ g.query }}</span>
          <span class="gap-n">×{{ g.occurrences }}</span>
          <button class="btn-mini" @click="ignoreGap(g)">忽略</button>
        </div>
      </div>
    </div>

    <!-- 起草对话框 -->
    <div class="modal-mask" v-if="showDialog" @click.self="closeDialog">
      <div class="modal">
        <h3>AI 起草页面</h3>
        <label class="fld">
          <span>主题 <i>*</i></span>
          <input v-model="draftTopic" placeholder="如:A 类设备检修规程" :disabled="drafting" />
        </label>
        <label class="fld">
          <span>素材(可选,粘贴会议纪要/制度原文/要点)</span>
          <textarea v-model="draftMaterial" rows="8" :disabled="drafting"
                    placeholder="提供素材时 AI 严格基于素材起草;留空则按通用知识起草并标注需人工核实"></textarea>
        </label>
        <label class="fld chk">
          <input type="checkbox" v-model="deepMode" :disabled="drafting" />
          深度研究模式:多轮迭代检索内外部知识 → 产出带 chunk 级引用的结构化报告(耗时更长)
        </label>
        <div class="draft-progress" v-if="drafting">
          <div class="dp-head">生成中…<button class="btn-mini" @click="cancelDraft">中止</button></div>
          <pre class="dp-body">{{ draftPreview }}</pre>
        </div>
        <div class="draft-error" v-if="draftError">{{ draftError }}</div>
        <div class="modal-actions">
          <button @click="closeDialog" :disabled="drafting">关闭</button>
          <button class="btn-primary" @click="startDraft" :disabled="drafting || !draftTopic.trim()">
            {{ drafting ? '起草中…' : '开始起草' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 验证与背书(M2-A):已发布但未背书/过期 + AI 质检建议;背书是人的动作 -->
    <div class="gap-section" v-if="verifyQueue.length">
      <div class="gap-head">
        <h3>验证与背书<span class="gap-hint">(AI 每日自动质检并留痕;背书与裁决属于人)</span></h3>
        <button @click="runVerifyInspection" :disabled="verifying">
          {{ verifying ? '质检中…' : '' }}<FkIcon v-if="!verifying" name="stetho" :size="14" /><span v-if="!verifying">立即质检</span>
        </button>
      </div>
      <div class="verify-list">
        <div class="verify-card" v-for="v in verifyQueue" :key="v.id">
          <div class="verify-main">
            <span class="badge" :class="v.badge">{{ v.badge === 'EXPIRED' ? '背书过期' : '未背书' }}</span>
            <span class="verify-title">{{ v.title }}</span>
            <div class="verify-ai" :class="{ warn: v.aiVerdict === 'NEEDS_REVERIFY' }" v-if="v.aiVerdict">
              AI 质检:{{ v.aiVerdict === 'NEEDS_REVERIFY' ? '建议复核' : '未见异常' }}
              (置信 {{ (v.aiConfidence * 100).toFixed(0) }}%)
              <span v-if="v.aiReasons">— {{ v.aiReasons }}</span>
            </div>
            <div class="verify-ai muted" v-else>尚未 AI 质检(点右上「立即质检」)</div>
          </div>
          <div class="cand-actions">
            <button class="btn-verify" @click="doVerify(v)"><FkIcon name="check" :size="14" /><span>背书验证(180天)</span></button>
          </div>
        </div>
      </div>
    </div>

    <!-- 冲突裁决(M2-B):新页转正时与既有页相似超阈 → 人裁决 取代/并存/误报 -->
    <div class="gap-section" v-if="conflictsList.length">
      <div class="gap-head">
        <h3>冲突裁决<span class="gap-hint">(取代=旧页失效而非删除,历史与取代关系留痕可导出)</span></h3>
      </div>
      <div class="verify-list">
        <div class="verify-card" v-for="c in conflictsList" :key="c.id">
          <div class="verify-main">
            <span class="badge EXPIRED">相似 {{ (c.similarity * 100).toFixed(0) }}%</span>
            <span class="verify-title">「{{ c.newTitle }}」 ⇄ 「{{ c.oldTitle }}」</span>
          </div>
          <div class="cand-actions">
            <button class="btn-verify" @click="resolve(c, 'REPLACE')">新取代旧</button>
            <button @click="resolve(c, 'COEXIST')">并存</button>
            <button class="btn-danger" @click="resolve(c, 'DISMISS')">误报</button>
          </div>
        </div>
      </div>
    </div>

    <!-- 图谱 grounding 待裁决(M1-K):抽取的陌生实体名,人裁 新建/并入/忽略 -->
    <div class="gap-section" v-if="groundings.length">
      <div class="gap-head">
        <h3>实体裁决队列<span class="gap-hint">(AI 抽取的陌生实体,入图前需人裁;图谱统计:{{ kgStatsText }})</span></h3>
      </div>
      <div class="gap-list">
        <div class="gap-chip" v-for="g in groundings" :key="g.ID ?? g.id">
          <span class="gap-q">{{ g.PROPOSED_NAME ?? g.proposed_name }} <i>({{ g.TYPE ?? g.type }})</i></span>
          <button class="btn-mini" @click="decide(g, 'NEW')">新建实体</button>
          <button class="btn-mini" @click="decide(g, 'IGNORED')">忽略</button>
        </div>
      </div>
    </div>

    <!-- 贡献榜(M2-C 贡献激励):编写/审核/背书加权,让专家贡献被看见 -->
    <div class="gap-section" v-if="contrib.length">
      <div class="gap-head">
        <h3>贡献榜<span class="gap-hint">(背书×3 > 转正×2 = 创建×2 > 驳回×1;AI 单列)</span></h3>
      </div>
      <div class="contrib-list">
        <div class="contrib-row" v-for="(c, i) in contrib" :key="c.ACTOR ?? c.actor">
          <span class="contrib-rank">{{ i + 1 }}</span>
          <span class="contrib-name">{{ c.ACTOR ?? c.actor }}</span>
          <span class="contrib-detail">
            创建 {{ c.CREATED ?? c.created }} · 转正 {{ c.PUBLISHED ?? c.published }}
            · 背书 {{ c.VERIFIED ?? c.verified }} · 驳回 {{ c.REJECTED ?? c.rejected }}
          </span>
          <span class="contrib-score">{{ c.SCORE ?? c.score }} 分</span>
        </div>
      </div>
    </div>

    <!-- 候选列表 -->
    <div class="cand-list" v-if="drafts.length">
      <div class="cand-card" v-for="d in drafts" :key="d.id">
        <div class="cand-main">
          <div class="cand-title">
            <span class="badge ai" v-if="d.aiGenerated">AI 起草</span>
            {{ d.title }}
          </div>
          <div class="cand-meta">{{ d.sourceSummary || '人工草稿' }} · {{ d.updatedAt }}</div>
          <div class="cand-preview" v-if="expanded[d.id]">
            <!-- M2-F diff 视图:AI 原始产出 vs 当前内容(区分 AI 产出与人工修改) -->
            <div class="diff-view" v-if="diffs[d.id]">
              <div class="diff-head">AI 产出 ↔ 当前内容
                <span class="diff-legend"><i class="dl-add">+人工新增</i><i class="dl-del">-AI 原文被改</i></span>
              </div>
              <pre class="diff-body"><template v-for="(l, k) in diffs[d.id]" :key="k"><span :class="'dl-' + l.type">{{ (l.type === 'add' ? '+ ' : l.type === 'del' ? '- ' : '  ') + l.text }}
</span></template></pre>
            </div>
            <pre v-else>{{ previews[d.id] || '加载中…' }}</pre>
          </div>
        </div>
        <div class="cand-actions">
          <button @click="togglePreview(d)">{{ expanded[d.id] ? '收起' : '预览' }}</button>
          <button @click="gotoEdit(d)">编辑后转正</button>
          <button class="btn-primary" @click="doPublish(d)">直接转正</button>
          <button class="btn-danger" @click="doReject(d)">驳回</button>
        </div>
      </div>
    </div>
    <div class="empty" v-else>
      暂无待审核候选——点右上角「AI 起草页面」生成第一篇。
    </div>
  </div>
</template>

<script>
import { ref, reactive, onMounted, onBeforeUnmount } from 'vue';
import { useRouter } from 'vue-router';
import FkIcon from '../components/FkIcon.vue';
import { listPages, getPage, publishPage, rejectPage, getReviewStats, listGaps, runInspect, ignoreGap as apiIgnoreGap,
         listVerifyQueue, verifyPage, runVerifyInspect, listConflicts, resolveConflict,
         listGroundings, decideGrounding, getKgStats } from '../api/pages.js';
import { draftStream } from '../api/drafts.js';
import { researchStream } from '../api/research.js';
import { importFile } from '../api/files.js';
import { exportAllZip } from '../api/export.js';
import { currentSpace } from '../api/spaces.js';
import { getContrib } from '../api/admin.js';
import { getAiDraft } from '../api/pages.js';
import { lineDiff } from '../lib/linediff.js';

export default {
  name: 'ReviewView',
  components: { FkIcon },
  setup() {
    const router = useRouter();
    const drafts = ref([]);
    const stats = ref(null);
    const gaps = ref([]);
    const verifyQueue = ref([]);
    const conflictsList = ref([]);
    const groundings = ref([]);
    const kgStatsText = ref('');
    const contrib = ref([]);
    const inspecting = ref(false);
    const verifying = ref(false);
    const importing = ref(false);
    const exporting = ref(false);
    const fileInput = ref(null);
    const expanded = reactive({});
    const previews = reactive({});
    const diffs = reactive({});

    const showDialog = ref(false);
    const drafting = ref(false);
    const draftTopic = ref('');
    const draftMaterial = ref('');
    const draftPreview = ref('');
    const draftError = ref('');
    const deepMode = ref(false);
    let handle = null;

    async function refresh() {
      const [list, st, gp, vq, cf, gr, kg, cb] = await Promise.all([
        listPages(currentSpace(), 'DRAFT'),
        getReviewStats(currentSpace()),
        listGaps(20),
        listVerifyQueue(currentSpace()),
        listConflicts(20),
        listGroundings(currentSpace()),
        getKgStats(currentSpace()),
        getContrib().catch(() => []),
      ]);
      drafts.value = list;
      stats.value = st;
      gaps.value = gp;
      verifyQueue.value = vq;
      conflictsList.value = cf;
      groundings.value = gr;
      kgStatsText.value = kg ? `${kg.entities ?? kg.ENTITIES ?? 0} 实体 / ${kg.activeEdges ?? kg.ACTIVEEDGES ?? 0} 活跃边` : '';
      contrib.value = cb || [];
    }

    onMounted(refresh);
    onBeforeUnmount(() => handle?.cancel());

    function openDraftDialog() {
      draftError.value = '';
      draftPreview.value = '';
      showDialog.value = true;
    }
    function closeDialog() {
      if (drafting.value) return; // 生成中不允许误关
      showDialog.value = false;
    }

    function startDraft() {
      drafting.value = true;
      draftError.value = '';
      draftPreview.value = '';
      if (deepMode.value) {
        // 深度研究(M1-I):step 事件可视化 + 报告草稿落库
        handle = researchStream({
          topic: draftTopic.value,
          spaceId: currentSpace(),
          onStep: (text) => { draftPreview.value += '· ' + text + '\n'; },
          onSaved: async (d) => {
            drafting.value = false;
            showDialog.value = false;
            draftTopic.value = '';
            draftMaterial.value = '';
            alert(`深度研究完成:${d.citations ?? 0} 块引用、${d.steps ?? 0} 步,报告草稿「${d.title}」待审核。`);
            await refresh();
          },
          onError: (err) => { draftError.value = '研究失败:' + err; },
          onDone: () => { drafting.value = false; },
        });
        return;
      }
      handle = draftStream({
        topic: draftTopic.value,
        material: draftMaterial.value,
        onDelta: (delta) => { draftPreview.value += delta; },
        onSaved: async () => {
          drafting.value = false;
          showDialog.value = false;
          draftTopic.value = '';
          draftMaterial.value = '';
          await refresh();
        },
        onError: (err) => { draftError.value = '起草失败:' + err; },
        onDone: () => { drafting.value = false; },
      });
    }
    function cancelDraft() {
      handle?.cancel();
      drafting.value = false;
      draftError.value = '已中止(未落库)';
    }

    async function togglePreview(d) {
      expanded[d.id] = !expanded[d.id];
      if (expanded[d.id] && !previews[d.id]) {
        try {
          const page = await getPage(d.id);
          previews[d.id] = (page.contentMd || '').slice(0, 800);
          // AI 草稿:拉快照做行级 diff(M2-F 区分 AI 产出与人工修改)
          if (d.aiGenerated) {
            const ad = await getAiDraft(d.id);
            if (ad && ad.aiGenerated) diffs[d.id] = lineDiff(ad.aiDraftMd, ad.currentMd);
          }
        } catch (e) {
          previews[d.id] = '预览加载失败:' + e.message;
        }
      }
    }

    function gotoEdit(d) {
      router.push({ path: '/editor', query: { page: d.id } });
    }

    async function doPublish(d) {
      if (!window.confirm(`确认原样转正「${d.title}」?\n建议先「编辑后转正」核对事实性内容。`)) return;
      const r = await publishPage(d.id);
      if (!r.ok) { alert('转正失败(HTTP ' + r.status + ')'); return; }
      await refresh();
    }

    async function doReject(d) {
      if (!window.confirm(`驳回「${d.title}」?\n驳回后保留记录(进采纳率统计),不再出现在候选列表。`)) return;
      const r = await rejectPage(d.id);
      if (!r.ok) { alert('驳回失败(HTTP ' + r.status + ')'); return; }
      await refresh();
    }

    /** 立即巡检:缺口 → AI 自动起草(可能耗时数十秒/缺口) */
    async function runInspection() {
      inspecting.value = true;
      try {
        const result = await runInspect();
        if (result && result.drafted && result.drafted.length) {
          alert(`巡检完成:自动起草 ${result.drafted.length} 篇候选,已进入待审核列表。`);
        } else if (result) {
          alert('巡检完成:当前无待补缺口(或起草失败,见服务端日志)。');
        }
      } finally {
        inspecting.value = false;
        await refresh();
      }
    }

    async function ignoreGap(g) {
      if (!window.confirm(`忽略缺口「${g.query}」?\n忽略后不再自动起草,也不计入待补统计。`)) return;
      await apiIgnoreGap(g.id);
      await refresh();
    }

    /** 导入文档(M1-B):上传 → 服务端解析 → AI 自动起草候选(同步,展示进行态) */
    function pickFile() {
      fileInput.value?.click();
    }    /** 手动 AI 质检巡检(M2-A):对已发布页跑时效/完整性质检并留痕 */
    async function runVerifyInspection() {
      verifying.value = true;
      try {
        const r = await runVerifyInspect();
        if (r && r.autoUnverified && r.autoUnverified.length) {
          alert(`质检完成:高置信自动撤背书 ${r.autoUnverified.length} 篇(理由见验证区块),其余 ${r.checked.length} 篇留建议。`);
        } else if (r) {
          alert(`质检完成:${r.inspected} 篇已检,无高置信自动动作;建议见验证区块。`);
        }
      } finally {
        verifying.value = false;
        await refresh();
      }
    }

    /** 人工背书(产品理念:背书永远属于人) */
    async function doVerify(v) {
      if (!window.confirm(`为「${v.title}」背书验证?\n背书后有效期 180 天,过期自动回验证队列。`)) return;
      const r = await verifyPage(v.id, 180);
      if (!r.ok) { alert('背书失败(HTTP ' + r.status + ')'); return; }
      await refresh();
    }

    /** 冲突裁决(M2-B):REPLACE 会让旧页 SUPERSEDED(失效而非删除) */
    async function resolve(c, action) {
      const labels = { REPLACE: '新取代旧(旧页将失效,不删除)', COEXIST: '并存(两者皆有效)', DISMISS: '误报关闭' };
      if (!window.confirm(`裁决「${c.newTitle} ⇄ ${c.oldTitle}」:\n${labels[action]}?`)) return;
      const r = await resolveConflict(c.id, action);
      if (!r.ok) { alert('裁决失败(HTTP ' + r.status + ')'); return; }
      await refresh();
    }

    /** grounding 裁决(M1-K):NEW 入图 / IGNORED 丢弃(MERGED 需指定目标,界面暂以 NEW/IGNORED 为主) */
    async function decide(g, action) {
      const id = g.ID ?? g.id;
      const r = await decideGrounding(id, action, currentSpace());
      if (!r.ok) { alert('裁决失败(HTTP ' + r.status + ')'); return; }
      await refresh();
    }

    /** 全量导出(M1-C 开放导出):ZIP 下载,政企投标"无锁定"卖点的功能面 */
    async function doExport() {
      exporting.value = true;
      try {
        await exportAllZip(currentSpace());
      } catch (e) {
        alert('导出失败:' + e.message);
      } finally {
        exporting.value = false;
      }
    }

    async function onFilePicked(ev) {
      const file = ev.target.files && ev.target.files[0];
      ev.target.value = ''; // 允许重选同一文件
      if (!file) return;
      importing.value = true;
      try {
        const r = await importFile(file);
        if (r.ok && r.body && r.body.drafted) {
          alert(`导入成功:「${file.name}」已解析并自动起草候选「${r.body.title}」,请审核。`);
        } else if (r.ok) {
          alert(`导入完成:解析成功,但 AI 起草未产出(见服务端 fk_draft_task)。`);
        } else {
          alert('导入失败(HTTP ' + r.status + '):' + (r.body && r.body.message ? r.body.message : ''));
        }
      } finally {
        importing.value = false;
        await refresh();
      }
    }

      return {
      drafts, stats, gaps, verifyQueue, conflictsList, groundings, kgStatsText, contrib, diffs,
      inspecting, verifying, importing, exporting, fileInput, expanded, previews,
      showDialog, drafting, draftTopic, draftMaterial, draftPreview, draftError, deepMode,
      refresh, openDraftDialog, closeDialog, startDraft, cancelDraft,
      togglePreview, gotoEdit, doPublish, doReject, runInspection, ignoreGap,
      pickFile, onFilePicked, doExport, runVerifyInspection, doVerify, resolve, decide,
    };
  },
};
</script>

<style scoped>
.review-page { max-width: 1060px; margin: 0 auto; }
.rv-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.rv-head h2 { margin: 0; font-size: 18px; color: var(--fk-text-primary); }
.head-actions { display: flex; gap: 8px; align-items: center; }
.hidden-file { display: none; }

button {
  padding: 7px 14px; cursor: pointer; font-size: 13px;
  border: 1px solid var(--fk-border); border-radius: 8px;
  background: var(--fk-card-bg); color: var(--fk-text-regular);
  display: inline-flex; align-items: center; gap: 6px;
  transition: border-color 0.15s ease, color 0.15s ease;
}
button:hover:not(:disabled) { border-color: var(--fk-primary); color: var(--fk-primary); }
button:disabled { opacity: 0.55; cursor: default; }
.btn-primary { background: var(--fk-primary); border-color: var(--fk-primary); color: #fff; }
.btn-primary:hover:not(:disabled) { opacity: 0.88; color: #fff; }
.btn-danger:hover:not(:disabled) { border-color: var(--fk-danger); color: var(--fk-danger); }
.btn-mini { padding: 2px 10px; font-size: 12px; }

.stats-row { display: grid; grid-template-columns: repeat(4, 1fr); gap: 10px; margin-bottom: 16px; }
.stat-card {
  background: var(--fk-card-bg); border: 1px solid var(--fk-border);
  border-radius: var(--fk-card-radius); padding: 12px 8px; text-align: center;
}
.stat-card.accent { border-color: var(--fk-primary); }
.stat-num { font-size: 22px; font-weight: 700; color: var(--fk-text-primary); }
.stat-num.ok { color: var(--fk-success); }
.stat-num.warn { color: var(--fk-warning); }
.stat-num.danger { color: var(--fk-danger); }
.stat-label { font-size: 12px; color: var(--fk-text-secondary); margin-top: 2px; }

.cand-list { display: flex; flex-direction: column; gap: 10px; }
.gap-section {
  background: var(--fk-card-bg); border: 1px solid var(--fk-border);
  border-radius: var(--fk-card-radius); padding: 12px 16px; margin-bottom: 16px;
}
.gap-head { display: flex; justify-content: space-between; align-items: center; }
.gap-head h3 { margin: 0; font-size: 14px; color: var(--fk-text-primary); }
.gap-hint { font-size: 12px; font-weight: 400; color: var(--fk-text-secondary); margin-left: 8px; }
.gap-list { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 10px; }
.gap-chip {
  display: flex; align-items: center; gap: 6px;
  background: var(--fk-warning-bg); border: 1px solid var(--fk-warning);
  border-radius: 16px; padding: 4px 10px; font-size: 12px;
}
.gap-q { color: var(--fk-text-regular); max-width: 360px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.gap-n { color: var(--fk-warning); font-weight: 600; }
.gap-chip .btn-mini { border-color: var(--fk-border); background: var(--fk-card-bg); }

.verify-list { display: flex; flex-direction: column; gap: 8px; margin-top: 10px; }
.verify-card {
  display: flex; justify-content: space-between; gap: 12px; align-items: center;
  border: 1px solid var(--fk-border); border-radius: 8px; padding: 10px 12px;
  background: var(--fk-surface-muted);
}
.verify-main { min-width: 0; }
.verify-title { font-size: 14px; font-weight: 600; color: var(--fk-text-primary); }
.verify-ai { font-size: 12px; color: var(--fk-text-secondary); margin-top: 4px; line-height: 1.6; }
.verify-ai.warn { color: var(--fk-warning); }
.verify-ai.muted { color: var(--fk-text-secondary); }
.badge.UNVERIFIED { background: var(--fk-surface-muted); color: var(--fk-text-secondary); border: 1px solid var(--fk-border); }
.badge.EXPIRED { background: var(--fk-warning-bg); color: var(--fk-warning); }
.badge.VERIFIED { background: var(--fk-success-bg); color: var(--fk-success); }
.btn-verify {
  background: var(--fk-success-bg); border: 1px solid var(--fk-success); color: var(--fk-success);
}
.btn-verify:hover:not(:disabled) { opacity: 0.85; color: var(--fk-success); }

.contrib-list { display: flex; flex-direction: column; gap: 6px; margin-top: 10px; }
.contrib-row { display: flex; gap: 10px; align-items: center; font-size: 13px; color: var(--fk-text-regular); }
.contrib-rank {
    width: 22px; height: 22px; border-radius: 50%; flex-shrink: 0;
    background: var(--fk-primary-light); color: var(--fk-primary);
    display: flex; align-items: center; justify-content: center; font-size: 11px; font-weight: 700;
}
.contrib-name { font-weight: 600; min-width: 80px; }
.contrib-detail { color: var(--fk-text-secondary); font-size: 12px; flex: 1; }
.contrib-score { color: var(--fk-primary); font-weight: 700; }
.cand-card {
  display: flex; justify-content: space-between; gap: 12px; align-items: flex-start;
  background: var(--fk-card-bg); border: 1px solid var(--fk-border);
  border-radius: var(--fk-card-radius); padding: 14px 16px;
}
.cand-main { min-width: 0; flex: 1; }
.cand-title { font-size: 15px; font-weight: 600; color: var(--fk-text-primary); }
.badge.ai {
  display: inline-block; font-size: 11px; font-weight: 500; margin-right: 6px;
  padding: 1px 8px; border-radius: 10px;
  background: var(--fk-primary-light); color: var(--fk-primary);
}
.cand-meta { font-size: 12px; color: var(--fk-text-secondary); margin-top: 4px; }
.cand-preview pre {
    margin: 8px 0 0; padding: 10px; font-size: 12px; white-space: pre-wrap;
    background: var(--fk-surface-muted); border: 1px solid var(--fk-border); border-radius: 8px;
    color: var(--fk-text-regular); max-height: 220px; overflow: auto;
}
.diff-view { margin-top: 8px; }
.diff-head { font-size: 12px; color: var(--fk-text-secondary); margin-bottom: 4px; }
.diff-legend i { font-style: normal; margin-left: 10px; font-size: 11px; }
.dl-add { color: var(--fk-success); }
.dl-del { color: var(--fk-danger); text-decoration: line-through; opacity: 0.8; }
.diff-body {
    margin: 0; padding: 10px; font-size: 12px;
    background: var(--fk-surface-muted); border: 1px solid var(--fk-border); border-radius: 8px;
    max-height: 300px; overflow: auto; white-space: pre-wrap;
}
.cand-actions { display: flex; gap: 6px; flex-shrink: 0; align-items: center; }

.empty {
  padding: 48px 0; text-align: center; color: var(--fk-text-secondary); font-size: 14px;
  background: var(--fk-card-bg); border: 1px dashed var(--fk-border); border-radius: var(--fk-card-radius);
}

.modal-mask {
  position: fixed; inset: 0; z-index: 50;
  background: rgba(0, 0, 0, 0.45);
  display: flex; align-items: center; justify-content: center;
}
.modal {
  width: 640px; max-width: 92vw; max-height: 88vh; overflow: auto;
  background: var(--fk-card-bg); border: 1px solid var(--fk-border);
  border-radius: var(--fk-card-radius); padding: 20px 22px;
}
.modal h3 { margin: 0 0 14px; font-size: 16px; color: var(--fk-text-primary); }
.fld { display: block; margin-bottom: 12px; }
.fld span { display: block; font-size: 13px; color: var(--fk-text-secondary); margin-bottom: 5px; }
.fld i { color: var(--fk-danger); font-style: normal; }
.fld input, .fld textarea {
  width: 100%; box-sizing: border-box; resize: vertical;
  border: 1px solid var(--fk-border); border-radius: 8px;
  background: var(--fk-bg, var(--fk-card-bg)); color: var(--fk-text-regular);
  padding: 8px 10px; font-size: 13px; font-family: inherit;
}
.fld input:focus, .fld textarea:focus { border-color: var(--fk-primary); outline: none; }
.fld.chk { flex-direction: row; align-items: center; gap: 8px; }
.fld.chk span { margin: 0; }
.fld.chk input { width: auto; }
.draft-progress { margin: 4px 0 10px; }
.dp-head {
  display: flex; justify-content: space-between; align-items: center;
  font-size: 13px; color: var(--fk-primary); margin-bottom: 6px;
}
.dp-body {
  margin: 0; padding: 10px; font-size: 12px; white-space: pre-wrap;
  background: var(--fk-surface-muted); border: 1px solid var(--fk-border); border-radius: 8px;
  color: var(--fk-text-regular); max-height: 200px; overflow: auto;
}
.draft-error { color: var(--fk-danger); font-size: 13px; margin: 6px 0; }
.modal-actions { display: flex; justify-content: flex-end; gap: 8px; margin-top: 6px; }
</style>
