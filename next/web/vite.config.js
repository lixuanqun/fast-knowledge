import { defineConfig } from 'vite';
import vue from '@vitejs/plugin-vue';

export default defineConfig({
    plugins: [vue()],
    server: {
        port: 5188,
        proxy: {
            // M0 开发态：API 走本地 next/server（18080）
            '/api': { target: 'http://127.0.0.1:18080', changeOrigin: true },
            '/agui': { target: 'http://127.0.0.1:18080', changeOrigin: true },
        },
    },
});
