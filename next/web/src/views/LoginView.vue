<template>
  <div class="login-bg">
    <div class="login-card">
      <div class="login-logo">
        <div class="logo-icon">FK</div>
        <div>
          <div class="login-name">Fast Knowledge</div>
          <div class="login-sub">3.0 · 知识工作平台</div>
        </div>
      </div>

      <div class="field">
        <label>用户名</label>
        <input v-model="username" placeholder="用户名" @keyup.enter="doLogin" />
      </div>
      <div class="field">
        <label>密码</label>
        <input v-model="password" type="password" placeholder="密码" @keyup.enter="doLogin" />
      </div>

      <p class="err" v-if="error">{{ error }}</p>

      <button class="login-btn" @click="doLogin" :disabled="busy">
        {{ busy ? '登录中…' : '登 录' }}
      </button>
      <p class="hint">M0 默认账号：admin / admin123（首登改密 M1 提供）</p>
    </div>
  </div>
</template>

<script>
import { ref } from 'vue';
import { useRouter } from 'vue-router';
import { login, getToken } from '../api/auth.js';

export default {
  name: 'LoginView',
  setup() {
    const router = useRouter();
    const username = ref('');
    const password = ref('');
    const error = ref('');
    const busy = ref(false);

    // 已登录直接跳过
    if (getToken()) router.replace('/qa');

    async function doLogin() {
      if (busy.value) return;
      error.value = '';
      busy.value = true;
      try {
        await login(username.value.trim(), password.value);
        // 整页跳转：App 重新挂载后 header 用户信息/主题都会重算
        window.location.replace('/qa');
      } catch (e) {
        error.value = e.message;
        busy.value = false;
      }
    }

    return { username, password, error, busy, doLogin };
  },
};
</script>

<style scoped>
.login-bg {
    height: 100vh;
    display: flex; align-items: center; justify-content: center;
    background: linear-gradient(160deg, #e8f3ff 0%, #f5f7fa 45%, #f0f5ff 100%);
}
.login-card {
    width: 380px; padding: 36px 40px;
    background: var(--fk-card-bg);
    border-radius: var(--fk-card-radius);
    box-shadow: var(--fk-card-shadow);
}
.login-logo { display: flex; align-items: center; gap: 12px; margin-bottom: 28px; }
.logo-icon {
    width: 44px; height: 44px; border-radius: 10px;
    background: var(--fk-primary); color: #fff;
    font-size: 15px; font-weight: 700;
    display: flex; align-items: center; justify-content: center;
}
.login-name { font-size: 18px; font-weight: 700; color: var(--fk-text-primary); }
.login-sub { font-size: 12px; color: var(--fk-text-secondary); }

.field { margin-bottom: 16px; }
.field label { display: block; font-size: 13px; color: var(--fk-text-regular); margin-bottom: 6px; }
.field input {
    width: 100%; padding: 10px 12px; font-size: 14px;
    border: 1px solid var(--fk-border); border-radius: 8px;
    background: var(--fk-surface); color: var(--fk-text-primary);
    outline: none; box-sizing: border-box;
}
.field input:focus { border-color: var(--fk-primary); }

.err { color: var(--fk-danger); font-size: 13px; margin: 4px 0 8px; }

.login-btn {
    width: 100%; padding: 11px 0; font-size: 15px;
    background: var(--fk-primary); color: #fff;
    border: 0; border-radius: 8px; cursor: pointer;
}
.login-btn:hover:not(:disabled) { background: var(--fk-primary-hover); }
.login-btn:disabled { opacity: 0.6; }
.hint { font-size: 12px; color: var(--fk-text-secondary); text-align: center; margin-top: 14px; }
</style>
