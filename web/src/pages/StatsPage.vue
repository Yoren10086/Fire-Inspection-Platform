<script setup>
import { ref, watch } from 'vue';
import { api, go, pathFor } from '../api.js';
import PageFrame from '../components/PageFrame.vue';
import RecordTable from '../components/RecordTable.vue';

const props = defineProps({ account: Object, routePath: String, query: URLSearchParams });
const selected = ref('');
const stats = ref([]);
const places = ref([]);
const error = ref('');
const loading = ref(true);
const columns = [
  { key: 'name', label: '场所' }, { key: 'planned', label: '计划检查' }, { key: 'done', label: '已完成检查' },
  { key: 'open', label: '未销项工单' }, { key: 'waiting', label: '待复验工单' }, { key: 'late', label: '当前超期整改' },
];

watch(() => [props.query.toString(), props.account?.id], async (current, previous, onCleanup) => {
  let active = true;
  onCleanup(() => { active = false; });
  selected.value = props.query.get('place') || '';
  loading.value = true;
  error.value = '';
  try {
    const [config, rows] = await Promise.all([api('/config'), api(pathFor('/stats', { place: selected.value }))]);
    if (!active) return;
    places.value = config.places;
    stats.value = rows;
  } catch (e) {
    if (active) error.value = e.message;
  } finally {
    if (active) loading.value = false;
  }
}, { immediate: true });
</script>

<template>
  <PageFrame title="分场所统计">
    <p v-if="loading" class="empty" role="status">正在加载…</p>
    <p v-else-if="error" class="notice notice--alert" role="alert">{{ error }}</p>
    <template v-else>
      <form class="filters" @submit.prevent="go(pathFor('/stats', { place: selected }))">
        <label class="field">场所<select v-model="selected" class="field-control select"><option value="">全部场所</option><option v-for="place in places" :key="place.id" :value="place.id">{{ place.name }}</option></select></label>
        <button class="button button--navy">查看统计</button><a class="button" href="#/stats">全部场所</a>
      </form>
      <div class="stack">
        <RecordTable :columns="columns" :rows="stats" label="场所统计表" empty="没有可查看的场所数据。">
          <template #open="{ row }"><a :href="`#${pathFor('/issues', { place: row.id, open: '1' })}`">{{ row.open }}</a></template>
          <template #waiting="{ row }"><a :href="`#${pathFor('/issues', { place: row.id, state: '待复验' })}`">{{ row.waiting }}</a></template>
          <template #late="{ row }"><a :class="{ 'text-link': row.late }" :href="`#${pathFor('/issues', { place: row.id, late: '1' })}`">{{ row.late }}</a></template>
        </RecordTable>
        <p class="notice">超期整改按当前处于待整改且已超过整改期限的工单计算。</p>
      </div>
    </template>
  </PageFrame>
</template>
