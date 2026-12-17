<template>
  <div class="layout">
    <aside class="aside">
      <div class="logo">
        <div class="logo-icon">FK</div>
        <div class="logo-text">
          <div class="logo-name">Fast Knowledge</div>
          <div class="logo-sub">3.0 · 知识工作平台</div>
        </div>
      </div>
      <nav class="side-menu">
        <router-link to="/qa" class="menu-item" :class="{ active: route.path === '/qa' }">
          <span class="mi-icon">💬</span><span>知识问答</span>
        </router-link>
        <router-link to="/review" class="menu-item" :class="{ active: route.path === '/review' }">
          <span class="mi-icon">✅</span><span>审核转正</span>
        </router-link>
        <router-link to="/editor" class="menu-item" :class="{ active: route.path === '/editor' }">
          <span class="mi-icon">📝</span><span>页面编辑</span>
        </router-link>
        <router-link to="/spaces" class="menu-item" :class="{ active: route.path === '/spaces' }">
          <span class="mi-icon">🗂</span><span>空间与成员</span>
        </router-link>
        <router-link to="/settings" class="menu-item" :class="{ active: route.path === '/settings' }">
          <span class="mi-icon">⚙️</span><span>系统设置</span>
        </router-link>
        <router-link to="/evals" class="menu-item" :class="{ active: route.path === '/evals' }">
          <span class="mi-icon">📊</span><span>评测门禁</span>
        </router-link>
      </nav>
      <div class="aside-note">
        <p>M0 骨架</p>
        <p class="aside-note__sub">develop_3.0.0</p>
      </div>
    </aside>
    <div class="main-shell">
      <header class="header">
        <span class="header-title">{{ pageTitle }}</span>
        <div class="header-right">
          <select class="space-select" v-model="space" @change="switchSpace" title="当前空间">
            <option v-for="s in spaceList" :key="s.id" :value="s.id">{{ s.name }}</option>
          </select>
          <span class="user-chip" v-if="user">
            <span class="user-avatar">{{ (user.displayName || user.username || '?').slice(0, 1) }}</span>
            {{ user.displayName || user.username }}
          </span>
          <button class="theme-btn" @click="toggleTheme" :title="theme === 'light' ? '切暗色' : '切浅色'">
            {{ theme === 'light' ? '🌙' : '☀️' }}
          </button>
          <button class="theme-btn" @click="doLogout" title="退出登录">⎋</button>
        </div>
      </header>
      <main class="main-content">
        <router-view />
      </main>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { getUser, logout } from './api/auth.js';
import { listSpaces, currentSpace, setCurrentSpace } from './api/spaces.js';

const route = useRoute();
const router = useRouter();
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

const pageTitle = computed(() => route.meta?.title || '知识问答');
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
    width: 32px; height: 32px; border-radius: 8px;
    background: var(--fk-primary); color: #fff;
    font-size: 12px; font-weight: 700;
    display: flex; align-items: center; justify-content: center;
    flex-shrink: 0;
}
.logo-name { color: var(--fk-text-primary); font-size: 14px; font-weight: 600; }
.logo-sub { color: var(--fk-text-secondary); font-size: 12px; }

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
.mi-icon { width: 20px; text-align: center; }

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
    background: none; border: 1px solid var(--fk-border); border-radius: 50%;
    width: 32px; height: 32px; cursor: pointer; font-size: 14px;
    color: var(--fk-text-regular);
}
.space-select {
    border: 1px solid var(--fk-border); border-radius: 8px; padding: 5px 8px;
    background: var(--fk-card-bg); color: var(--fk-text-regular); font-size: 13px;
    max-width: 160px;
}
.main-content { flex: 1; overflow: auto; padding: 20px 24px; }
</style>
