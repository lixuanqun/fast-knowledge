import { createApp, ref } from 'vue';
import { createRouter, createWebHistory } from 'vue-router';
import App from './App.vue';
import EditorView from './views/EditorView.vue';
import QaView from './views/QaView.vue';
import './styles/tokens.css';

const router = createRouter({
    history: createWebHistory(),
    routes: [
        { path: '/', redirect: '/qa' },
        { path: '/qa', component: QaView },
        { path: '/editor', component: EditorView },
    ],
});

// 主题切换（沿 2.x theme store 模式：data-theme 属性 + localStorage）
const theme = ref(localStorage.getItem('fk-theme') || 'light');
document.documentElement.setAttribute('data-theme', theme.value);
window.__toggleTheme = () => {
    theme.value = theme.value === 'light' ? 'dark' : 'light';
    document.documentElement.setAttribute('data-theme', theme.value);
    localStorage.setItem('fk-theme', theme.value);
};

createApp(App).use(router).mount('#app');
