import { defineConfig } from 'vite';
import vue from '@vitejs/plugin-vue';

export default defineConfig({
    plugins: [vue()],
    server: { port: 5180 },
    optimizeDeps: {
        // 单实例化（强制共享同一预打包副本）：$Command.run 挂载在插件对象上，
        // 多实例 = 命令注册/调用分裂（spike 实锤）。include 让所有 import 方共享同一份。
        include: [
            '@milkdown/plugin-streaming',
            '@milkdown/crepe',
        ],
    },
});
