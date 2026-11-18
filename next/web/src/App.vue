<template>
  <div class="shell">
    <aside class="side">
      <h1>FK 3.0</h1>
      <nav>
        <router-link to="/qa">问答</router-link>
        <router-link to="/editor">编辑器</router-link>
      </nav>
      <p class="ver">M0 骨架 · develop_3.0.0</p>
    </aside>
    <main class="main">
      <router-view />
    </main>
  </div>
</template>

<script setup>
</script>

<style>
* { box-sizing: border-box; }
body { margin: 0; font-family: system-ui, "Segoe UI", "Microsoft YaHei", sans-serif; }
.shell { display: flex; height: 100vh; }
.side {
    width: 200px; padding: 16px; background: #1c2430; color: #cbd5e1;
    display: flex; flex-direction: column; gap: 12px;
}
.side h1 { color: #fff; font-size: 18px; margin: 4px 0; }
.side nav { display: flex; flex-direction: column; gap: 4px; }
.side nav a { color: #cbd5e1; text-decoration: none; padding: 8px 10px; border-radius: 6px; }
.side nav a.router-link-active { background: #2c3a4d; color: #fff; }
.side .ver { margin-top: auto; font-size: 12px; opacity: 0.5; }
.main { flex: 1; overflow: auto; padding: 24px; background: #f7f8fa; }
</style>
