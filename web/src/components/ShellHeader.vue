<script setup>
import { computed } from 'vue';
import { pathFor, permitted } from '../api.js';
import UiIcon from './UiIcon.vue';

const props = defineProps({
  account: { type: Object, default: null },
  routePath: { type: String, required: true },
  todoCount: { type: Number, default: 0 },
  demoEnabled: Boolean,
});

const navigation = computed(() => {
  const links = [['/', '首页', 'shield']];
  if (!props.account) return links;
  links.push(
    ['/todos', '我的待办', 'list'],
    ['/tasks', '检查任务', 'checklist'],
    ['/issues', '隐患台账', 'warning'],
    ['/stats', '统计', 'chart'],
  );
  if (permitted(props.account, 'manage')) links.push(['/settings', '基础配置', 'pin']);
  return links;
});

const accountPath = computed(() => {
  const detail = /^\/(tasks|issues)\/[A-Z]+-\d+$/.test(props.routePath);
  return pathFor('/login', { next: detail ? props.routePath : '' });
});

function current(path) {
  if (props.routePath === '/issues/new') return undefined;
  if (props.routePath === path || (path !== '/' && props.routePath.startsWith(path + '/'))) return 'page';
  return undefined;
}
</script>

<template>
  <header id="header">
    <div class="wrap header-row">
      <a class="brand" href="#/">
        <span class="brand__mark"><UiIcon name="shield" /></span>
        <span><strong>消防安全自查系统</strong><small>单位消防管理{{ demoEnabled ? ' · 演示环境' : '' }}</small></span>
      </a>
      <a class="account-link" :href="'#' + accountPath" :aria-current="routePath === '/login' ? 'page' : undefined">
        <UiIcon name="account" />{{ account ? `切换账号 · ${account.name}` : demoEnabled ? '演示登录' : '账号登录' }}
      </a>
    </div>
    <nav class="wrap nav" aria-label="主导航">
      <a v-for="[path, label, icon] in navigation" :key="path"
        :href="'#' + (path === '/settings' ? '/settings/places' : path)"
        :aria-current="current(path)"
        :aria-label="path === '/todos' && todoCount ? `我的待办，${todoCount} 项` : undefined">
        <UiIcon :name="icon" />{{ label }}
        <span v-if="path === '/todos' && todoCount" class="count-badge" aria-hidden="true">{{ todoCount > 99 ? '99+' : todoCount }}</span>
      </a>
      <a v-if="permitted(account, 'report')" class="nav-report" href="#/issues/new"
        :aria-current="routePath === '/issues/new' ? 'page' : undefined"><UiIcon name="warning" />上报隐患</a>
    </nav>
  </header>
</template>
