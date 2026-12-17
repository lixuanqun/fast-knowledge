import { createApp, ref, onMounted } from 'vue';
import { Crepe } from '@milkdown/crepe';
import '@milkdown/crepe/theme/common/style.css';
import '@milkdown/crepe/theme/frame.css';
import { streaming, startStreamingCmd, pushChunkCmd, endStreamingCmd, abortStreamingCmd } from '@milkdown/plugin-streaming';
import App from './App.vue';

createApp(App).mount('#app');

export { Crepe, streaming, startStreamingCmd, pushChunkCmd, endStreamingCmd, abortStreamingCmd, ref, onMounted };
