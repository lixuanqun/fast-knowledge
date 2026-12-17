<template>
  <div class="spaces-page">
    <div class="sp-head">
      <h2>空间与成员</h2>
      <div class="head-actions">
        <input v-model="newName" placeholder="新空间名称" class="sp-input" />
        <button class="btn-primary" @click="create" :disabled="!newName.trim()">+ 创建空间</button>
      </div>
    </div>

    <div class="sp-list">
      <div class="sp-card" v-for="s in spaces" :key="s.id"
           :class="{ current: s.id === current }">
        <div class="sp-main">
          <div class="sp-title">
            {{ s.name }}
            <span class="badge role">{{ s.role }}</span>
            <span class="badge current-b" v-if="s.id === current">当前</span>
          </div>
          <div class="sp-desc">{{ s.description || '(无描述)' }} · {{ s.id }}</div>
          <div class="sp-members" v-if="expanded === s.id">
            <div class="member-row" v-for="m in members" :key="m.userId">
              <span>{{ m.username }}</span>
              <span class="badge role">{{ m.role }}</span>
              <button class="btn-mini" @click="remove(s.id, m.userId)" v-if="s.role === 'ADMIN'">移除</button>
            </div>
            <div class="member-add" v-if="s.role === 'ADMIN'">
              <input v-model="addUsername" placeholder="用户名" class="sp-input small" />
              <select v-model="addRole" class="sp-input small">
                <option value="READ">READ</option>
                <option value="WRITE">WRITE</option>
                <option value="ADMIN">ADMIN</option>
              </select>
              <button @click="add(s.id)">添加成员</button>
            </div>
          </div>
        </div>
        <div class="cand-actions">
          <button @click="toggle(s.id)">{{ expanded === s.id ? '收起成员' : '成员管理' }}</button>
          <button class="btn-primary" @click="switchTo(s.id)" v-if="s.id !== current">切为当前</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script>
import { ref, onMounted } from 'vue';
import { listSpaces, createSpace, listMembers, addMember, removeMember, currentSpace, setCurrentSpace } from '../api/spaces.js';

export default {
  name: 'SpacesView',
  setup() {
    const spaces = ref([]);
    const members = ref([]);
    const expanded = ref('');
    const current = ref(currentSpace());
    const newName = ref('');
    const addUsername = ref('');
    const addRole = ref('READ');

    async function refresh() {
      spaces.value = await listSpaces();
      if (expanded.value) members.value = await listMembers(expanded.value);
    }
    onMounted(refresh);

    async function create() {
      const r = await createSpace(newName.value.trim(), '');
      if (!r.ok) { alert('创建失败(HTTP ' + r.status + ')'); return; }
      newName.value = '';
      await refresh();
    }

    async function toggle(id) {
      expanded.value = expanded.value === id ? '' : id;
      if (expanded.value) members.value = await listMembers(id);
    }

    async function add(spaceId) {
      const r = await addMember(spaceId, addUsername.value.trim(), addRole.value);
      if (!r.ok) { alert('添加失败(HTTP ' + r.status + ')'); return; }
      addUsername.value = '';
      members.value = r.body;
    }

    async function remove(spaceId, userId) {
      if (!window.confirm('移除该成员?')) return;
      const r = await removeMember(spaceId, userId);
      if (r.ok) members.value = r.body;
    }

    function switchTo(id) {
      setCurrentSpace(id);
      window.location.reload(); // M0 模式:切换空间整页重取
    }

    return { spaces, members, expanded, current, newName, addUsername, addRole,
             create, toggle, add, remove, switchTo };
  },
};
</script>

<style scoped>
.spaces-page { max-width: 900px; margin: 0 auto; }
.sp-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.sp-head h2 { margin: 0; font-size: 18px; color: var(--fk-text-primary); }
.head-actions { display: flex; gap: 8px; }
.sp-input {
  border: 1px solid var(--fk-border); border-radius: 8px; padding: 7px 10px;
  background: var(--fk-card-bg); color: var(--fk-text-regular); font-size: 13px;
}
.sp-input.small { padding: 4px 8px; font-size: 12px; width: 120px; }
button {
  padding: 7px 14px; cursor: pointer; font-size: 13px;
  border: 1px solid var(--fk-border); border-radius: 8px;
  background: var(--fk-card-bg); color: var(--fk-text-regular);
}
button:hover:not(:disabled) { border-color: var(--fk-primary); color: var(--fk-primary); }
button:disabled { opacity: 0.55; cursor: default; }
.btn-primary { background: var(--fk-primary); border-color: var(--fk-primary); color: #fff; }
.btn-primary:hover:not(:disabled) { opacity: 0.88; color: #fff; }
.btn-mini { padding: 2px 10px; font-size: 12px; }
.sp-list { display: flex; flex-direction: column; gap: 10px; }
.sp-card {
  display: flex; justify-content: space-between; gap: 12px;
  background: var(--fk-card-bg); border: 1px solid var(--fk-border);
  border-radius: var(--fk-card-radius); padding: 14px 16px;
}
.sp-card.current { border-color: var(--fk-primary); }
.sp-title { font-size: 15px; font-weight: 600; color: var(--fk-text-primary); }
.sp-desc { font-size: 12px; color: var(--fk-text-secondary); margin-top: 4px; }
.badge {
  display: inline-block; font-size: 11px; padding: 1px 8px; border-radius: 10px;
  background: var(--fk-primary-light); color: var(--fk-primary); margin-left: 6px;
}
.badge.current-b { background: var(--fk-success-bg); color: var(--fk-success); }
.sp-members { margin-top: 10px; display: flex; flex-direction: column; gap: 6px; }
.member-row { display: flex; gap: 8px; align-items: center; font-size: 13px; color: var(--fk-text-regular); }
.member-add { display: flex; gap: 6px; margin-top: 6px; }
.cand-actions { display: flex; gap: 6px; align-items: flex-start; }
</style>
