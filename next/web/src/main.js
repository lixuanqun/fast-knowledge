import { createApp } from 'vue';
import { createRouter, createWebHistory } from 'vue-router';
import App from './App.vue';
import EditorView from './views/EditorView.vue';
import QaView from './views/QaView.vue';

const router = createRouter({
    history: createWebHistory(),
    routes: [
        { path: '/', redirect: '/qa' },
        { path: '/qa', component: QaView },
        { path: '/editor', component: EditorView },
    ],
});

createApp(App).use(router).mount('#app');
