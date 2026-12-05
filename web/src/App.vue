<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, shallowRef } from 'vue';
import { api, getToken, go, setToken } from './api.js';
import PageFrame from './components/PageFrame.vue';
import ShellHeader from './components/ShellHeader.vue';
import HomePage from './pages/HomePage.vue';
import IssuesPage from './pages/IssuesPage.vue';
import LoginPage from './pages/LoginPage.vue';
import NoticeAdminPage from './pages/NoticeAdminPage.vue';
import SettingsPage from './pages/SettingsPage.vue';
import StatsPage from './pages/StatsPage.vue';
import TasksPage from './pages/TasksPage.vue';
import TodosPage from './pages/TodosPage.vue';

const hash = ref(location.hash.slice(1) || '/');
const route = computed(() => {
  const [path, search = ''] = hash.value.split('?');
  return { path, query: new URLSearchParams(search) };
});

const demoIntentKey = 'nfcc.demo-visited';
const demoEnabled = ref(false);
const account = ref(null);
const starting = ref(true);
const main = ref(null);
const message = ref('');
const config = shallowRef(null);
const configLoading = ref(false);
const configError = ref('');
const todos = shallowRef([]);
const todoLoading = ref(false);
const todoError = ref('');
let toastTimer;
let configRequest = 0;
let todoRequest = 0;

const needsLogin = computed(() => {
  const { path } = route.value;
  return path === '/login' || path === '/register' || (!account.value && path !== '/');
});
const view = computed(() => {
  const path = route.value.path;
  if (path === '/' || path === '/notices' || path.startsWith('/notices/')) return HomePage;
  if (path === '/manage/notices' || path.startsWith('/manage/notices/')) return NoticeAdminPage;
  if (path === '/todos') return TodosPage;
  if (path === '/stats') return StatsPage;
  if (path === '/settings' || path.startsWith('/settings/')) return SettingsPage;
  if (path === '/tasks' || path.startsWith('/tasks/')) return TasksPage;
  if (path === '/issues' || path.startsWith('/issues/')) return IssuesPage;
  return null;
});
const places = computed(() => config.value?.places ?? []);

function notify(text) {
  window.clearTimeout(toastTimer);
  message.value = text;
  toastTimer = window.setTimeout(() => { message.value = ''; }, 4500);
}

async function refreshTodos() {
  if (!account.value) return;
  const request = ++todoRequest;
  todoLoading.value = true;
  todoError.value = '';
  try {
    const result = await api('/todos');
    if (request === todoRequest) todos.value = result;
  } catch (error) {
    if (request === todoRequest) todoError.value = error.message || '暂时无法读取待办。';
  } finally {
    if (request === todoRequest) todoLoading.value = false;
  }
}

async function refreshConfig() {
  if (!account.value) return;
  const request = ++configRequest;
  configLoading.value = true;
  configError.value = '';
  try {
    const result = await api('/config');
    if (request === configRequest) config.value = result;
  } catch (error) {
    if (request === configRequest) configError.value = error.message || '暂时无法读取基础配置。';
  } finally {
    if (request === configRequest) configLoading.value = false;
  }
}

function selectAccount(next) {
  configRequest++;
  todoRequest++;
  config.value = null;
  configError.value = '';
  configLoading.value = false;
  todos.value = [];
  todoError.value = '';
  todoLoading.value = false;
  account.value = next;
  if (next) {
    void refreshConfig();
    void refreshTodos();
  }
}

function signedIn(response, destination, remember = false) {
  sessionStorage.setItem(demoIntentKey, '1');
  setToken(response.token, remember);
  selectAccount(response.account);
  go(destination);
}

function signedOut() {
  sessionStorage.setItem(demoIntentKey, '1');
  setToken(null);
  selectAccount(null);
  go('/login');
}

function sessionExpired() {
  sessionStorage.setItem(demoIntentKey, '1');
  selectAccount(null);
  notify('登录已失效，请重新登录。');
}

async function routeChanged() {
  hash.value = location.hash.slice(1) || '/';
  if (!todoLoading.value) void refreshTodos();
  await nextTick();
  main.value?.focus({ preventScroll: true });
  window.scrollTo(0, 0);
}

async function initialize() {
  const demos = await api('/demo/accounts').catch(() => []);
  demoEnabled.value = Boolean(demos?.length);
  try {
    if (getToken()) {
      const current = await api('/auth/me');
      selectAccount(current);
    } else if (hash.value === '/' && !sessionStorage.getItem(demoIntentKey) && demos?.some((user) => user.id === 'U-01')) {
      const demo = await api('/auth/demo', { method: 'POST', body: { account: 'U-01' } });
      signedIn(demo, '/');
    }
  } catch (error) {
    if (error.status !== 401) notify(error.message || '暂时无法连接服务。');
  } finally {
    starting.value = false;
  }
}

async function refreshAccount() {
  const token = getToken();
  try {
    const current = await api('/auth/me');
    if (token === getToken()) account.value = current;
  } catch (error) {
    if (error.status !== 401) notify(error.message || '暂时无法刷新账号信息。');
  }
}

function refreshAfterUpdate() {
  if (view.value === SettingsPage) {
    void refreshConfig();
    void refreshAccount();
  }
  void refreshTodos();
}

function foregroundChanged() {
  if (document.visibilityState === 'visible') void refreshTodos();
}

onMounted(() => {
  window.addEventListener('hashchange', routeChanged);
  window.addEventListener('nfcc:session-expired', sessionExpired);
  document.addEventListener('visibilitychange', foregroundChanged);
  void initialize();
});
onUnmounted(() => {
  window.removeEventListener('hashchange', routeChanged);
  window.removeEventListener('nfcc:session-expired', sessionExpired);
  document.removeEventListener('visibilitychange', foregroundChanged);
  window.clearTimeout(toastTimer);
});
</script>

<template>
  <a id="skip" class="skip button" href="#main" @click.prevent="main?.focus()">跳到主要内容</a>
  <ShellHeader :account="account" :route-path="route.path" :todo-count="todos.length" :demo-enabled="demoEnabled" />
  <main id="main" ref="main" tabindex="-1" :class="{ 'account-main': needsLogin && !starting }">
    <div v-if="starting" class="wrap page">
      <p class="empty" role="status">正在加载系统。</p>
    </div>
    <LoginPage v-else-if="needsLogin" :key="account?.id || 'signed-out'" :account="account" :route-path="route.path" :query="route.query" :places="places"
      @signed-in="signedIn" @signed-out="signedOut" />
    <TodosPage v-else-if="view === TodosPage" :account="account" :query="route.query" :todos="todos" :places="places"
      :loading="todoLoading && !todos.length" :error="todoError" />
    <SettingsPage v-else-if="view === SettingsPage" :account="account" :route-path="route.path" :query="route.query"
      :config="config" :loading="configLoading && !config" :error="configError" :demo-enabled="demoEnabled"
      @updated="refreshAfterUpdate" @notify="notify" />
    <component :is="view" v-else-if="view" :account="account" :route-path="route.path" :query="route.query"
      @updated="refreshAfterUpdate" @notify="notify" />
    <PageFrame v-else title="页面不可用">
      <div class="stack">
        <p class="notice notice--alert">链接不存在，请从首页或主导航进入。</p>
        <div><a class="button button--navy" href="#/">返回上一级</a></div>
      </div>
    </PageFrame>
  </main>
  <footer>
    <div class="wrap footer-row"><span>消防安全自查系统{{ demoEnabled ? ' · 本地演示' : '' }}</span><a href="#/">返回首页</a></div>
  </footer>
  <div id="live" role="status" aria-live="polite"><p v-if="message" class="notice">{{ message }}</p></div>
</template>
