import { createApp } from 'vue';
import { createRouter, createWebHistory } from 'vue-router';
import App from './App.vue';
import EditorView from './views/EditorView.vue';
import QaView from './views/QaView.vue';
import ReviewView from './views/ReviewView.vue';
import SpacesView from './views/SpacesView.vue';
import SettingsView from './views/SettingsView.vue';
import EvalsView from './views/EvalsView.vue';
import AgentsView from './views/AgentsView.vue';
import LoginView from './views/LoginView.vue';
import { getToken } from './api/auth.js';
import './styles/tokens.css';

const router = createRouter({
    history: createWebHistory(),
    routes: [
        { path: '/login', component: LoginView },
        { path: '/', redirect: '/qa' },
        { path: '/qa', component: QaView, meta: { auth: true, title: '知识问答' } },
        { path: '/review', component: ReviewView, meta: { auth: true, title: '审核转正' } },
        { path: '/spaces', component: SpacesView, meta: { auth: true, title: '空间与成员' } },
        { path: '/settings', component: SettingsView, meta: { auth: true, title: '系统设置' } },
        { path: '/evals', component: EvalsView, meta: { auth: true, title: '评测门禁' } },
        { path: '/agents', component: AgentsView, meta: { auth: true, title: 'Agent 工作台' } },
        { path: '/editor', component: EditorView, meta: { auth: true, title: '页面编辑' } },
    ],
});

// 路由守卫：未登录 → /login
router.beforeEach((to) => {
    if (to.meta.auth && !getToken()) return '/login';
    if (to.path === '/login' && getToken()) return '/qa';
    return true;
});

createApp(App).use(router).mount('#app');
