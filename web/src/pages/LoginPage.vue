<script setup>
import { computed, onMounted, ref, watch } from 'vue';
import { api, go, pathFor, roleLabels } from '../api.js';

const props = defineProps({
  account: { type: Object, default: null },
  query: { type: URLSearchParams, required: true },
  routePath: { type: String, required: true },
  places: { type: Array, required: true },
});

const emit = defineEmits(['signed-in', 'signed-out']);
const demos = ref([]);
const demoMode = ref(Boolean(props.account));
const pending = ref(false);
const error = ref('');
const confirmation = ref('');
const forgot = ref(false);
const selection = ref(props.account?.id ?? '');
const username = ref('');
const password = ref('');
const remember = ref(false);
const registration = ref({ name: '', username: '', email: '', password: '', confirm: '' });
const registering = computed(() => props.routePath === '/register');
const choosingDemo = computed(() => !registering.value && demoMode.value && demos.value.length > 0);
const loginPath = computed(() => '#' + pathFor('/login', { next: props.query.get('next') }));
const registerPath = computed(() => '#' + pathFor('/register', { next: props.query.get('next') }));

watch(registering, () => {
  error.value = '';
  password.value = '';
  forgot.value = false;
});
document.title = '我的账号 · 消防安全自查系统';

function accountLabel(row) {
  const scope = row.sites.includes('*') ? '全部场所' : row.sites.map(id =>
    props.places.find(place => place.id === id)?.name ?? ({ 'P-01': '教学楼', 'P-02': '商业楼宇' })[id] ?? id,
  ).join('、');
  return [row.name, roleLabels[row.role], scope].filter(Boolean).join(' · ');
}

function destination() {
  const next = props.query.get('next') ?? (props.routePath === '/login' || registering.value
    ? '/' : pathFor(props.routePath, Object.fromEntries(props.query)));
  return /^\/(?![\/\\])/.test(next) && !/^\/(login|register)(?:\?|$)/.test(next) ? next : '/';
}

onMounted(async () => {
  demos.value = await api('/demo/accounts').catch(() => []);
  if (!demos.value.some(row => row.id === selection.value)) selection.value = '';
});

async function submit() {
  if (pending.value) return;
  pending.value = true;
  error.value = '';
  confirmation.value = '';
  try {
    if (registering.value) {
      const { confirm, ...input } = registration.value;
      if (input.password !== confirm) throw new Error('两次输入的密码不一致。');
      await api('/auth/register', { method: 'POST', body: input });
      username.value = input.username;
      registration.value = { name: '', username: '', email: '', password: '', confirm: '' };
      demoMode.value = false;
      confirmation.value = '注册成功。登录后可查看通告，业务权限由消防安全管理人分配。';
      go(loginPath.value.slice(1));
      return;
    }
    const persistent = !choosingDemo.value && remember.value;
    const response = choosingDemo.value
      ? await api('/auth/demo', { method: 'POST', body: { account: selection.value } })
      : await api('/auth/login', { method: 'POST', body: { account: username.value.trim(), password: password.value, remember: persistent } });
    emit('signed-in', response, destination(), persistent);
  } catch (failure) {
    error.value = failure.message;
  } finally {
    pending.value = false;
  }
}

async function logout() {
  if (pending.value) return;
  pending.value = true;
  error.value = '';
  try {
    await api('/auth/logout', { method: 'POST' });
    emit('signed-out');
  } catch (failure) {
    error.value = failure.message;
  } finally {
    pending.value = false;
  }
}

function switchMode() {
  demoMode.value = !demoMode.value;
  error.value = '';
  confirmation.value = '';
  forgot.value = false;
}
</script>

<template>
  <section class="account-page" aria-labelledby="account-heading">
    <h1 id="account-heading">我的账号</h1>
    <div class="account-card">
      <h2>{{ registering ? '注册' : choosingDemo ? '演示账号' : '登录' }}</h2>
      <form class="account-form" @submit.prevent="submit">
        <template v-if="registering">
          <label class="account-field"><span>姓名 <b>*</b></span><input v-model.trim="registration.name" class="field-control" autocomplete="name" maxlength="100" required></label>
          <label class="account-field"><span>用户名 <b>*</b></span><input v-model.trim="registration.username" class="field-control" autocomplete="username" minlength="3" maxlength="40" required></label>
          <label class="account-field"><span>工作邮箱</span><input v-model.trim="registration.email" class="field-control" autocomplete="email" type="email" maxlength="254"></label>
          <label class="account-field"><span>密码 <b>*</b></span><input v-model="registration.password" class="field-control" autocomplete="new-password" type="password" minlength="8" maxlength="128" required></label>
          <label class="account-field"><span>确认密码 <b>*</b></span><input v-model="registration.confirm" class="field-control" autocomplete="new-password" type="password" minlength="8" maxlength="128" required></label>
        </template>
        <label v-else-if="choosingDemo" class="account-field"><span>选择账号</span>
          <select v-model="selection" class="field-control select" required>
            <option value="">请选择演示账号</option>
            <option v-for="row in demos" :key="row.id" :value="row.id">{{ accountLabel(row) }}</option>
          </select>
        </label>
        <template v-else>
          <label class="account-field"><span>用户名或工作邮箱 <b>*</b></span><input v-model="username" class="field-control" autocomplete="username" maxlength="254" required></label>
          <label class="account-field"><span>密码 <b>*</b></span><input v-model="password" class="field-control" type="password" autocomplete="current-password" maxlength="128" required></label>
          <div class="account-options">
            <label><input v-model="remember" type="checkbox">记住我</label>
            <button class="account-link-button" type="button" :aria-expanded="forgot" @click="forgot = !forgot">忘记密码？</button>
          </div>
          <p v-if="forgot" class="notice">请联系本单位消防安全管理人，在账号与角色中重置登录密码。</p>
        </template>
        <p v-if="error" class="notice notice--alert" role="alert">{{ error }}</p>
        <p v-if="confirmation && !registering" class="notice" role="status">{{ confirmation }}</p>
        <button class="button button--red account-submit" :disabled="pending">{{ registering ? '注册' : choosingDemo ? account ? '切换到该账号' : '进入首页' : '登录' }}</button>
        <a v-if="registering" class="account-switch" :href="loginPath">返回登录</a>
        <a v-else-if="!choosingDemo" class="account-switch" :href="registerPath">注册账号</a>
      </form>
    </div>
    <div v-if="account || (!registering && demos.length)" class="account-secondary">
      <button v-if="!registering && demos.length" class="account-link-button" type="button" @click="switchMode">
        {{ choosingDemo ? '账号密码登录' : '使用演示账号' }}
      </button>
      <button v-if="account" class="account-link-button" type="button" :disabled="pending" @click="logout">退出当前账号</button>
    </div>
  </section>
</template>

<style scoped>
.account-page { width: min(496px, calc(100% - 32px)); margin: 61px auto 34px; }
.account-page h1 { margin-bottom: 22px; font-size: 36px; text-align: center; }
.account-card { padding: 49px 48px 48px; background: #f8f8f8; border: 1px solid #cfd0d0; }
.account-card h2 { margin-bottom: 16px; font-size: 26px; }
.account-form { display: grid; gap: 16px; font-size: 14px; }
.account-field { display: grid; gap: 7px; }
.account-field span { font-weight: 700; }
.account-field b { color: #ba0000; }
.account-options { display: flex; justify-content: space-between; align-items: center; gap: 12px; padding-top: 3px; }
.account-options label { display: flex; align-items: center; gap: 8px; }
.account-options input { width: 17px; height: 17px; margin: 0; accent-color: #ba0000; }
.account-link-button { padding: 0; border: 0; background: none; color: var(--ink); text-decoration: underline; text-underline-offset: 2px; }
.account-submit { min-height: 48px; background: #bd0000; border-color: #bd0000; font-size: 16px; }
.account-switch { justify-self: center; margin-top: 4px; color: var(--ink); text-underline-offset: 2px; }
.account-secondary { display: flex; flex-wrap: wrap; justify-content: center; gap: 12px 18px; margin-top: 16px; font-size: 13px; }
@media (max-width: 520px) {
  .account-page { margin-top: 32px; }
  .account-page h1 { font-size: 31px; }
  .account-card { padding: 28px 24px 30px; }
}
</style>
