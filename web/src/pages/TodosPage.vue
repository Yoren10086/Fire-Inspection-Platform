<script setup>
import { computed } from 'vue';
import { pathFor, roleLabels } from '../api.js';
import PageFrame from '../components/PageFrame.vue';
import StatusBadge from '../components/StatusBadge.vue';
import UiIcon from '../components/UiIcon.vue';

const props = defineProps({
  account: { type: Object, required: true },
  query: { type: URLSearchParams, required: true },
  todos: { type: Array, required: true },
  places: { type: Array, required: true },
  loading: Boolean,
  error: { type: String, default: '' },
});

const kinds = ['', '检查', '受理', '整改', '复验', '签认', '接报'];
const selected = computed(() => props.query.get('kind') || '');
const all = computed(() => props.todos);
const visible = computed(() => all.value.filter((row) => !selected.value || row.kind === selected.value));
const tabs = computed(() => kinds.map((kind) => ({
  kind,
  label: kind || '全部',
  count: all.value.filter((row) => !kind || row.kind === kind).length,
})));

function placeName(id) {
  return props.places.find((place) => place.id === id)?.name ?? '—';
}
</script>

<template>
  <PageFrame title="我的待办" :detail="`${account.name} · ${roleLabels[account.role] || account.role}`">
    <div class="todo-layout">
      <nav class="todo-tabs" aria-label="按待办类型筛选">
        <a v-for="tab in tabs" :key="tab.kind" :href="'#' + pathFor('/todos', { kind: tab.kind })"
          :aria-current="tab.kind === selected ? 'page' : undefined"
          :aria-label="tab.count ? `${tab.label}，${tab.count} 项` : undefined">
          <span>{{ tab.label }}</span>
          <span v-if="tab.count" class="count-badge" aria-hidden="true">{{ tab.count > 99 ? '99+' : tab.count }}</span>
        </a>
      </nav>
      <section class="panel" aria-label="待办列表" :aria-busy="loading">
        <p v-if="error" class="notice notice--alert" role="alert">{{ error }}</p>
        <p v-else-if="loading" class="empty">正在加载待办。</p>
        <p v-else-if="!visible.length" class="empty">当前账号没有符合条件的待办。</p>
        <ul v-else class="item-list">
          <li v-for="row in visible" :key="row.path + ':' + row.kind">
            <a class="list-row" :href="'#' + row.path">
              <span><span class="row-title">{{ row.title }}</span><span class="muted">{{ placeName(row.place) }} · {{ row.context }}</span></span>
              <span class="row-side">
                <StatusBadge :label="row.status" />
                <StatusBadge v-if="row.late" label="超期" />
                <UiIcon name="arrow" />
              </span>
            </a>
          </li>
        </ul>
      </section>
    </div>
  </PageFrame>
</template>
