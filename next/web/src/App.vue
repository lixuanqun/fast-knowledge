<template>
  <div class="layout">
    <aside class="aside" v-if="showShell">
      <div class="logo">
        <span class="logo-icon"><FkIcon name="logo" :size="17" /></span>
        <div class="logo-text">
          <div class="logo-name">Kive</div>
          <div class="logo-sub">知识工作平台</div>
        </div>
      </div>
      <nav class="side-menu">
        <router-link to="/qa" class="menu-item" :class="{ active: route.path === '/qa' }">
          <span class="mi-icon"><FkIcon name="chat" :size="17" /></span><span>知识问答</span>
        </router-link>
        <router-link to="/review" class="menu-item" :class="{ active: route.path === '/review' }">
          <span class="mi-icon"><FkIcon name="review" :size="17" /></span><span>审核转正</span>
        </router-link>
        <router-link to="/editor" class="menu-item" :class="{ active: route.path === '/editor' }">
          <span class="mi-icon"><FkIcon name="editor" :size="17" /></span><span>页面编辑</span>
        </router-link>
        <router-link to="/spaces" class="menu-item" :class="{ active: route.path === '/spaces' }">
          <span class="mi-icon"><FkIcon name="spaces" :size="17" /></span><span>空间与成员</span>
        </router-link>
        <router-link to="/evals" class="menu-item" :class="{ active: route.path === '/evals' }">
          <span class="mi-icon"><FkIcon name="evals" :size="17" /></span><span>评测门禁</span>
        </router-link>
        <router-link to="/agents" class="menu-item" :class="{ active: route.path === '/agents' }">
          <span class="mi-icon"><FkIcon name="agents" :size="17" /></span><span>Agent 工作台</span>
        </router-link>
        <router-link to="/settings" class="menu-item" :class="{ active: route.path === '/settings' }">
          <span class="mi-icon"><FkIcon name="settings" :size="17" /></span><span>系统设置</span>
        </router-link>
      </nav>
      <div class="aside-note">
        <p>Kive 3.0</p>
        <p class="aside-note__sub">develop_3.0.0</p>
      </div>
    </aside>
    <div class="main-shell">
      <header class="header" v-if="showShell">
        <span class="header-title">{{ pageTitle }}</span>
        <div class="header-right">
          <select class="space-select" v-model="space" @change="switchSpace" title="当前空间">
            <option v-for="s in spaceList" :key="s.id" :value="s.id">{{ s.name }}</option>
          </select>
          <button class="theme-btn bell" @click="toggleBell" title="站内通知">
            <FkIcon name="bell" :size="16" /><span class="bell-badge" v-if="notifCount > 0">{{ notifCount }}</span>
          </button>
          <div class="bell-panel" v-if="bellOpen">
            <div class="bell-head">
              <span>站内通知</span>
              <button class="btn-mini" @click="markRead">全部已读</button>
            </div>
            <div class="bell-list">
              <div class="bell-item" v-for="n in notifs" :key="n.ID ?? n.id">
                <span class="bell-kind">{{ n.KIND ?? n.kind }}</span>
                <span class="bell-payload">{{ n.PAYLOAD ?? n.payload }}</span>
              </div>
              <div class="bell-empty" v-if="!notifs.length">暂无未读通知</div>
            </div>
          </div>
          <span class="user-chip" v-if="user" @click="changePwd" title="点击修改密码">
            <span class="user-avatar">{{ (user.displayName || user.username || '?').slice(0, 1) }}</span>
            {{ user.displayName || user.username }}
          </span>
          <button class="theme-btn" @click="toggleTheme" :title="theme === 'light' ? '切暗色' : '切浅色'">
            <FkIcon :name="theme === 'light' ? 'moon' : 'sun'" :size="16" />
          </button>
          <button class="theme-btn" @click="doLogout" title="退出登录"><FkIcon name="logout" :size="16" /></button>
        </div>
      </header>
      <main class="main-content">
        <router-view />
      </main>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { getUser, logout } from './api/auth.js';
import { listSpaces, currentSpace, setCurrentSpace } from './api/spaces.js';
import { getNotifications, markNotificationsRead } from './api/notifications.js';
import FkIcon from './components/FkIcon.vue';

const route = useRoute();
const router = useRouter();
const notifCount = ref(0);
const notifs = ref([]);
const bellOpen = ref(false);
let bellTimer = null;

async function pollNotifs() {
    try {
        const r = await getNotifications(20);
        notifCount.value = r.count || 0;
        notifs.value = r.items || [];
    } catch { /* 未登录忽略 */ }
}
onMounted(() => { pollNotifs(); bellTimer = setInterval(pollNotifs, 30000); });
onBeforeUnmount(() => clearInterval(bellTimer));

async function toggleBell() {
    bellOpen.value = !bellOpen.value;
    if (bellOpen.value) await pollNotifs();
}
async function markRead() {
    await markNotificationsRead();
    await pollNotifs();
}
const space = ref(currentSpace());
const spaceList = ref([{ id: space.value, name: space.value }]);
onMounted(async () => {
    try {
        const list = await listSpaces();
        if (list && list.length) {
            spaceList.value = list;
            if (!list.find(s => s.id === space.value)) {
                space.value = list[0].id;
                setCurrentSpace(space.value);
            }
        }
    } catch { /* 未登录或接口不可用时保持默认空间 */ }
});
const switchSpace = () => { setCurrentSpace(space.value); window.location.reload(); };

// 主题：修复 M0 遗留断链（原 window.__toggleTheme 未定义、data-theme 从未落到 <html>，暗色不可达）。
// 移植 2.x theme store 的最小实现（不引 pinia）：tokens.css 以 [data-theme] 选择器切换双主题。
function applyTheme(t) {
    document.documentElement.setAttribute('data-theme', t);
    localStorage.setItem('fk-theme', t);
}
const theme = ref(localStorage.getItem('fk-theme') || 'light');
applyTheme(theme.value);
const toggleTheme = () => {
    theme.value = theme.value === 'light' ? 'dark' : 'light';
    applyTheme(theme.value);
};

const user = ref(getUser());
const doLogout = () => { logout(); router.replace('/login'); };

/** 自助改密(M0 首登改密承诺):头像点击触发 */
async function changePwd() {
    const oldPwd = window.prompt('当前密码:');
    if (oldPwd === null) return;
    const newPwd = window.prompt('新密码(≥6 位):');
    if (newPwd === null || newPwd.length < 6) return;
    const resp = await fetch('/api/auth/password', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + localStorage.getItem('fk-token') },
        body: JSON.stringify({ oldPassword: oldPwd, newPassword: newPwd }),
    });
    const body = await resp.json().catch(() => ({}));
    alert(resp.ok ? '密码已修改' : '修改失败: ' + (body.error || resp.status));
}

const pageTitle = computed(() => route.meta?.title || '知识问答');
const showShell = computed(() => route.path !== '/login');
</script>

<style scoped>
.layout { display: flex; height: 100vh; background: var(--fk-page-bg); }

.aside {
    width: var(--fk-sidebar-width);
    background: var(--fk-sidebar-bg);
    border-right: 1px solid var(--fk-border);
    display: flex;
    flex-direction: column;
}
.logo {
    display: flex; align-items: center; gap: 10px;
    padding: 18px 16px; border-bottom: 1px solid var(--fk-border);
}
.logo-icon {
    width: 34px; height: 34px; border-radius: 10px;
    background: var(--fk-primary); color: #fff;
    display: flex; align-items: center; justify-content: center;
    flex-shrink: 0;
    box-shadow: 0 2px 6px rgba(79, 70, 229, 0.35);
}
.logo-name { color: var(--fk-text-primary); font-size: 16px; font-weight: 700; letter-spacing: 0.2px; }
.logo-sub { color: var(--fk-text-secondary); font-size: 11.5px; }

.side-menu { padding: 8px; display: flex; flex-direction: column; gap: 2px; }
.menu-item {
    display: flex; align-items: center; gap: 10px;
    padding: 10px 12px; margin: 2px 0;
    border-radius: 8px;
    color: var(--fk-text-regular); text-decoration: none;
    font-size: 14px;
    transition: background-color 0.2s ease, border-right-color 0.2s ease;
    border-right: 3px solid transparent;
}
.menu-item:hover { background: var(--fk-menu-hover-bg); }
.menu-item.active {
    background: var(--fk-menu-active-bg);
    border-right: 3px solid var(--fk-primary);
    color: var(--fk-primary); font-weight: 600;
}
.mi-icon { width: 20px; display: flex; align-items: center; justify-content: center; color: var(--fk-text-secondary); }
.menu-item.active .mi-icon { color: var(--fk-primary); }

.aside-note {
    margin-top: auto; padding: 14px 16px;
    border-top: 1px solid var(--fk-border);
    color: var(--fk-text-secondary); font-size: 12px;
}
.aside-note p { margin: 2px 0; }
.aside-note__sub { opacity: 0.7; }

.main-shell { flex: 1; display: flex; flex-direction: column; min-width: 0; }
.header {
    display: flex; justify-content: space-between; align-items: center;
    height: var(--fk-header-height); padding: 0 20px;
    background: var(--fk-header-bg);
    backdrop-filter: blur(8px);
    border-bottom: 1px solid var(--fk-border);
    flex-shrink: 0;
}
.header-title { font-size: 16px; font-weight: 600; color: var(--fk-text-primary); }
.header-right { display: flex; align-items: center; gap: 10px; }
.user-chip {
    display: flex; align-items: center; gap: 6px;
    font-size: 13px; color: var(--fk-text-regular);
}
.user-avatar {
    width: 26px; height: 26px; border-radius: 50%;
    background: var(--fk-primary-light); color: var(--fk-primary);
    font-size: 12px; font-weight: 600;
    display: flex; align-items: center; justify-content: center;
}
.theme-btn {
    background: none; border: 1px solid transparent; border-radius: 8px;
    width: 32px; height: 32px; cursor: pointer; font-size: 14px;
    color: var(--fk-text-secondary);
    display: inline-flex; align-items: center; justify-content: center;
    transition: background-color 0.15s ease, color 0.15s ease;
}
.theme-btn:hover { background: var(--fk-menu-hover-bg); color: var(--fk-text-primary); }
.space-select {
    border: 1px solid var(--fk-border); border-radius: 8px; padding: 5px 8px;
    background: var(--fk-card-bg); color: var(--fk-text-regular); font-size: 13px;
    max-width: 160px;
}
.bell { position: relative; }
.bell-badge {
    position: absolute; top: -4px; right: -4px;
    background: var(--fk-danger); color: #fff; border-radius: 10px;
    font-size: 10px; padding: 0 5px; line-height: 16px;
}
.bell-panel {
    position: absolute; top: 52px; right: 16px; z-index: 60; width: 380px;
    background: var(--fk-card-bg); border: 1px solid var(--fk-border);
    border-radius: var(--fk-card-radius); box-shadow: var(--fk-card-shadow);
    padding: 10px 12px;
}
.bell-head { display: flex; justify-content: space-between; align-items: center;
    font-size: 13px; font-weight: 600; color: var(--fk-text-primary); margin-bottom: 8px; }
.bell-list { max-height: 320px; overflow: auto; display: flex; flex-direction: column; gap: 6px; }
.bell-item { font-size: 12px; color: var(--fk-text-regular); display: flex; gap: 6px; }
.bell-kind { flex-shrink: 0; color: var(--fk-primary); font-weight: 600; }
.bell-empty { font-size: 12px; color: var(--fk-text-secondary); text-align: center; padding: 12px 0; }
.btn-mini { padding: 2px 10px; font-size: 12px; border: 1px solid var(--fk-border);
    border-radius: 6px; background: var(--fk-card-bg); color: var(--fk-text-regular); cursor: pointer; }
.main-content { flex: 1; overflow: auto; padding: 20px 24px; }
</style>
