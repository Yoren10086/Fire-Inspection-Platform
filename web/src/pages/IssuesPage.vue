<script setup>
import { computed, ref, watch } from 'vue';
import { api, go, pathFor, permitted, when } from '../api.js';
import IssueDetail from '../components/IssueDetail.vue';
import IssueReport from '../components/IssueReport.vue';
import PageFrame from '../components/PageFrame.vue';
import RecordTable from '../components/RecordTable.vue';
import StatusBadge from '../components/StatusBadge.vue';

const props = defineProps({ account: Object, routePath: String, query: URLSearchParams });
const emit = defineEmits(['updated', 'notify']);
const mode = computed(() => props.routePath === '/issues' ? 'list' : props.routePath === '/issues/new' ? 'report' : 'detail');
const config = ref({ users: [], places: [], templates: [] });
const issues = ref([]);
const issue = ref(null);
const task = ref(null);
const item = ref(null);
const filters = ref({});
const loading = ref(true);
const error = ref('');
const labels = [
  { key: 'title', label: '工单' }, { key: 'place', label: '场所与点位' }, { key: 'priority', label: '优先级' },
  { key: 'state', label: '状态' }, { key: 'currentOwner', label: '责任人' }, { key: 'due', label: '整改期限（北京时间）' },
];
const states = ['待受理', '待整改', '待复验', '待签认', '已销项'];
const name = id => config.value.places.find(place => place.id === id)?.name ?? id;

watch(() => [props.routePath, props.query.toString(), props.account?.id], async (current, previous, onCleanup) => {
  let active = true;
  onCleanup(() => { active = false; });
  const currentMode = mode.value;
  const query = props.query;
  loading.value = true;
  error.value = '';
  const taskId = query.get('task');
  filters.value = { keyword: query.get('keyword') || '', place: query.get('place') || '', state: query.has('open') ? 'open' : query.get('state') || '', late: query.get('late') || '' };
  try {
    let request;
    if (currentMode === 'list') {
      const filter = { ...filters.value };
      if (filter.state === 'open') Object.assign(filter, { state: '', open: '1' });
      request = api(pathFor('/issues', filter));
    }
    if (currentMode === 'detail') request = api(props.routePath);
    if (currentMode === 'report' && (query.has('task') || query.has('item'))) {
      if (!taskId || !query.get('item')) throw new Error('无法访问此检查项。');
      request = api(`/tasks/${encodeURIComponent(taskId)}`);
    }
    const [settings, data] = await Promise.all([api('/config'), request]);
    if (!active) return;
    config.value = settings;
    if (currentMode === 'list') issues.value = data;
    if (currentMode === 'detail') issue.value = data;
    if (currentMode === 'report') {
      task.value = data ?? null;
      item.value = data?.items.find(row => row.id === query.get('item')) ?? null;
      if (data && !item.value) throw new Error('无法访问此检查项。');
    }
  } catch (e) {
    if (active) error.value = e.message;
  } finally {
    if (active) loading.value = false;
  }
}, { immediate: true });

function changeFilters() {
  const values = { ...filters.value, keyword: filters.value.keyword.trim() };
  if (values.state === 'open') Object.assign(values, { open: '1', state: '' });
  go(pathFor('/issues', values));
}

function saved(record, message) {
  issue.value = record;
  emit('updated');
  emit('notify', message);
}
</script>

<template>
  <PageFrame v-if="loading || error || mode === 'list'" title="隐患台账">
    <template v-if="mode === 'list' && permitted(account, 'report')" #actions><a class="button button--red" href="#/issues/new">上报隐患</a></template>
    <p v-if="loading" class="empty" role="status">正在加载…</p>
    <p v-else-if="error" class="notice notice--alert" role="alert">{{ error }}</p>
    <template v-else>
      <form class="filters" @submit.prevent="changeFilters">
        <label class="field search">搜索工单<input v-model="filters.keyword" class="field-control" type="search" maxlength="100" placeholder="工单号、隐患或点位"></label>
        <label class="field">场所<select v-model="filters.place" class="field-control select"><option value="">全部场所</option><option v-for="place in config.places" :key="place.id" :value="place.id">{{ place.name }}</option></select></label>
        <label class="field">工单状态<select v-model="filters.state" class="field-control select"><option value="">全部状态</option><option value="open">全部未销项</option><option v-for="state in states" :key="state">{{ state }}</option></select></label>
        <label class="field">整改超期<select v-model="filters.late" class="field-control select"><option value="">全部</option><option value="1">仅已超期</option></select></label>
        <button class="button button--navy">筛选</button><a class="button" href="#/issues">清空筛选</a>
      </form>
      <p class="muted">共 {{ issues.length }} 张工单</p>
      <RecordTable :columns="labels" :rows="issues" label="隐患工单列表" empty="没有符合条件的工单。">
        <template #title="{ row }"><a :href="`#/issues/${row.id}`">{{ row.title }}</a><p class="muted">{{ row.id }}</p></template>
        <template #place="{ row }">{{ name(row.place) }}<p class="muted">{{ row.pointName }}</p></template>
        <template #priority="{ row }"><StatusBadge :label="row.priority" :tone="row.priority === '紧急' ? 'alert' : 'neutral'" /></template>
        <template #state="{ row }"><div class="actions"><StatusBadge :label="row.state" /><StatusBadge v-if="row.late" label="超期" /></div></template>
        <template #due="{ row }">{{ when(row.due) }}</template>
      </RecordTable>
    </template>
  </PageFrame>
  <IssueReport v-else-if="mode === 'report'" :account="account" :config="config" :task="task" :item="item" :query="query" @updated="$emit('updated')" @notify="$emit('notify', $event)" />
  <IssueDetail v-else-if="issue" :account="account" :issue="issue" :config="config" @saved="saved" />
</template>
