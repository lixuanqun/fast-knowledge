<template>
  <div class="login-bg">
    <div class="login-card">
      <div class="login-logo">
        <div class="logo-icon"><FkIcon name="logo" :size="22" /></div>
        <div>
          <div class="login-name">Kive</div>
          <div class="login-sub">知识工作平台 · 私有化部署</div>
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
      <button class="login-btn sso" v-if="sso.oidcEnabled" @click="ssoLogin" :disabled="busy">
        🔐 企业统一身份登录(OIDC)
      </button>
      <p class="hint" v-if="sso.ldapEnabled">已接入企业 LDAP:请直接使用域账号登录</p>
      <p class="hint">默认账号 admin / admin123 · 登录后点右上角头像自助改密</p>
    </div>
  </div>
</template>

<script>
import { ref, reactive, onMounted } from 'vue';
import { useRouter, useRoute } from 'vue-router';
import { login, getToken, storeAuth } from '../api/auth.js';
import FkIcon from '../components/FkIcon.vue';

export default {
  name: 'LoginView',
  components: { FkIcon },
  setup() {
    const router = useRouter();
    const route = useRoute();
    const username = ref('');
    const password = ref('');
    const error = ref('');
    const busy = ref(false);
    const sso = reactive({ oidcEnabled: false, ldapEnabled: false });

    onMounted(async () => {
      // M3-B OIDC 回调令牌:一次性 query → 存 localStorage → 清 URL → 进主界面
      const ssoToken = route.query.ssotoken;
      if (ssoToken) {
        storeAuth(String(ssoToken), { username: 'sso', displayName: 'SSO 用户', role: 'USER' });
        window.location.replace('/qa');
        return;
      }
      try {
        const resp = await fetch('/api/auth/sso-meta');
        if (resp.ok) Object.assign(sso, await resp.json());
      } catch { /* SSO 元信息不可用时仅本地登录 */ }
    });

    // 已登录直接跳过
    if (getToken()) router.replace('/qa');

    function ssoLogin() {
      window.location.href = '/api/auth/oidc/login';
    }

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

    return { username, password, error, busy, sso, doLogin, ssoLogin };
  },
};
</script>

<style scoped>
.login-bg {
    height: 100vh;
    display: flex; align-items: center; justify-content: center;
    background:
        radial-gradient(1100px 500px at 15% -10%, var(--fk-primary-light) 0%, transparent 60%),
        radial-gradient(900px 460px at 90% 110%, var(--fk-primary-light) 0%, transparent 55%),
        var(--fk-page-bg);
}
.login-card {
    width: 380px; padding: 40px;
    background: var(--fk-card-bg);
    border: 1px solid var(--fk-border);
    border-radius: 16px;
    box-shadow: var(--fk-card-shadow);
}
.login-logo { display: flex; align-items: center; gap: 12px; margin-bottom: 30px; }
.logo-icon {
    width: 46px; height: 46px; border-radius: 13px;
    background: var(--fk-primary); color: #fff;
    display: flex; align-items: center; justify-content: center;
    box-shadow: 0 4px 12px rgba(79, 70, 229, 0.3);
}
.login-name { font-size: 20px; font-weight: 700; color: var(--fk-text-primary); letter-spacing: 0.3px; }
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
.login-btn.sso { margin-top: 10px; background: var(--fk-card-bg); color: var(--fk-primary); border: 1px solid var(--fk-primary); }
.login-btn.sso:hover:not(:disabled) { background: var(--fk-primary-light); }
.hint { font-size: 12px; color: var(--fk-text-secondary); text-align: center; margin-top: 14px; }
</style>
