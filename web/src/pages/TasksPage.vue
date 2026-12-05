<script setup>
import { computed, ref, watch } from 'vue';
import { api, go, hasSite, pathFor, permitted, uploadPhoto, when } from '../api.js';
import DataPairs from '../components/DataPairs.vue';
import EvidencePhotos from '../components/EvidencePhotos.vue';
import PageFrame from '../components/PageFrame.vue';
import PhotoField from '../components/PhotoField.vue';
import RecordTable from '../components/RecordTable.vue';
import StatusBadge from '../components/StatusBadge.vue';

const props = defineProps({ account: Object, routePath: String, query: URLSearchParams });
const emit = defineEmits(['updated', 'notify']);
const mode = computed(() => props.routePath === '/tasks' ? 'list' : props.routePath === '/tasks/new' ? 'publish' : 'detail');
const config = ref({ places: [], users: [], templates: [] });
const tasks = ref([]);
const task = ref(null);
const draft = ref([]);
const filter = ref({ place: '', state: '' });
const publish = ref({ place: '', template: '', inspector: '' });
const loading = ref(true);
const busy = ref(false);
const error = ref('');
const message = ref('');
const formRevision = ref(0);
const labels = [
  { key: 'template', label: '任务' }, { key: 'place', label: '场所' },
  { key: 'inspector', label: '检查人' }, { key: 'state', label: '状态' }, { key: 'submitted', label: '提交时间' },
];
const templates = computed(() => config.value.templates.filter(item => item.place === publish.value.place));
const template = computed(() => templates.value.find(item => item.id === publish.value.template));
const inspectors = computed(() => config.value.users.filter(user => user.role === 'inspector' && hasSite(user, publish.value.place)));
const points = computed(() => config.value.places.find(place => place.id === publish.value.place)?.points ?? []);
const editable = computed(() => task.value?.inspector === props.account?.id && !task.value?.submitted);
const placeName = id => config.value.places.find(place => place.id === id)?.name ?? id;
const userName = id => config.value.users.find(user => user.id === id)?.name ?? id;
const state = row => row.submitted ? '已完成' : '待检查';

function resetDraft(record) {
  task.value = record;
  draft.value = record.items.map(item => ({ ...item, file: null }));
  formRevision.value++;
}

watch(() => [props.routePath, props.query.toString(), props.account?.id], async (current, previous, onCleanup) => {
  let active = true;
  onCleanup(() => { active = false; });
  loading.value = true;
  error.value = '';
  message.value = '';
  task.value = null;
  filter.value = { place: props.query.get('place') || '', state: props.query.get('state') || '' };
  const request = mode.value === 'list' ? api(pathFor('/tasks', filter.value)) : mode.value === 'detail' ? api(props.routePath) : null;
  try {
    const [settings, data] = await Promise.all([api('/config'), request]);
    if (!active) return;
    config.value = settings;
    if (mode.value === 'list') tasks.value = data;
    if (mode.value === 'detail') resetDraft(data);
    if (mode.value === 'publish') {
      if (!permitted(props.account, 'publish')) throw new Error('当前账号没有发布任务权限。');
      const place = settings.places.find(row => row.id === props.query.get('place')) ?? settings.places[0];
      publish.value.place = place?.id ?? '';
      publish.value.template = templates.value.find(row => row.id === props.query.get('template'))?.id ?? templates.value[0]?.id ?? '';
      publish.value.inspector = inspectors.value.find(row => row.id === props.query.get('inspector'))?.id ?? '';
    }
  } catch (e) {
    if (active) error.value = e.message;
  } finally {
    if (active) loading.value = false;
  }
}, { immediate: true });

function setPlace() {
  publish.value.template = templates.value[0]?.id ?? '';
  publish.value.inspector = '';
}

async function publishTask() {
  if (busy.value) return;
  busy.value = true;
  message.value = '';
  try {
    const row = await api('/tasks', { method: 'POST', body: publish.value });
    emit('updated');
    emit('notify', '已发布检查任务，检查员可在待办中查看。');
    go(`/tasks/${row.id}`);
  } catch (e) {
    message.value = e.message;
  } finally {
    busy.value = false;
  }
}

async function saveChecklist(event) {
  if (busy.value) return;
  busy.value = true;
  message.value = '';
  const intent = event.submitter?.value || 'draft';
  try {
    const items = [];
    for (const item of draft.value) {
      const update = { id: item.id, result: item.result || '', reason: item.reason || '' };
      if (item.file && item.result !== '不适用') {
        item.upload ??= await uploadPhoto(item.file);
        update.photoIds = [item.upload.id];
      }
      items.push(update);
    }
    const record = await api(`/tasks/${task.value.id}/checklist`, { method: 'PUT', body: { version: task.value.version, items, intent } });
    resetDraft(record);
    emit('updated');
    emit('notify', intent === 'submit' ? '检查任务已归档。' : '检查草稿已保存。');
    if (intent.startsWith('report:')) go(pathFor('/issues/new', { task: record.id, item: intent.slice(7) }));
  } catch (e) {
    message.value = e.message;
  } finally {
    busy.value = false;
  }
}
</script>

<template>
  <PageFrame :title="mode === 'publish' ? '发布检查任务' : task?.template || '检查任务'">
    <template v-if="mode !== 'list'" #crumbs>
      <nav class="breadcrumb" aria-label="当前位置"><a href="#/tasks">检查任务</a><span aria-hidden="true">›</span><span>{{ mode === 'publish' ? '发布任务' : task?.id || '任务详情' }}</span></nav>
    </template>
    <template v-if="mode === 'list' && permitted(account, 'publish')" #actions>
      <a class="button button--red" href="#/tasks/new">发布检查任务</a>
    </template>

    <p v-if="loading" class="empty" role="status">正在加载…</p>
    <p v-else-if="error" class="notice notice--alert" role="alert">{{ error }}</p>
    <template v-else-if="mode === 'list'">
      <form class="filters" @submit.prevent="go(pathFor('/tasks', filter))">
        <label class="field">场所<select v-model="filter.place" class="field-control select"><option value="">全部场所</option><option v-for="place in config.places" :key="place.id" :value="place.id">{{ place.name }}</option></select></label>
        <label class="field">状态<select v-model="filter.state" class="field-control select"><option value="">全部状态</option><option>待检查</option><option>已完成</option></select></label>
        <button class="button button--navy">筛选</button><a class="button" href="#/tasks">清空筛选</a>
      </form>
      <p class="muted">共 {{ tasks.length }} 项</p>
      <RecordTable :columns="labels" :rows="tasks" label="检查任务列表" empty="没有符合条件的检查任务。">
        <template #template="{ row }"><a :href="`#/tasks/${row.id}`">{{ row.template }}</a><p class="muted">{{ row.id }}</p></template>
        <template #place="{ row }">{{ placeName(row.place) }}</template>
        <template #inspector="{ row }">{{ userName(row.inspector) }}</template>
        <template #state="{ row }"><StatusBadge :label="state(row)" /></template>
        <template #submitted="{ row }">{{ when(row.submitted) }}</template>
      </RecordTable>
    </template>

    <div v-else-if="mode === 'publish'" class="work-grid">
      <form class="panel stack" @submit.prevent="publishTask">
        <label class="field">场所<select v-model="publish.place" class="field-control select" required @change="setPlace"><option v-for="place in config.places" :key="place.id" :value="place.id">{{ place.name }}</option></select></label>
        <label class="field">检查模板<select v-model="publish.template" class="field-control select" required><option value="">请选择模板</option><option v-for="row in templates" :key="row.id" :value="row.id">{{ row.name }}</option></select></label>
        <label class="field">检查人<select v-model="publish.inspector" class="field-control select" required><option value="">请选择检查人</option><option v-for="row in inspectors" :key="row.id" :value="row.id">{{ row.name }}</option></select></label>
        <p v-if="!templates.length" class="notice">请先在基础配置中为场所建立检查模板。</p>
        <p v-if="!inspectors.length" class="notice">请先为此场所授权检查员。</p>
        <p v-if="message" class="notice notice--alert" role="alert">{{ message }}</p>
        <div class="actions"><button class="button button--red" :disabled="busy || !templates.length || !inspectors.length">发布任务</button><a href="#/tasks" class="button">返回列表</a></div>
      </form>
      <section class="panel">
        <div class="panel-header"><h2>清单预览</h2><p class="muted">发布后保存当前模板内容及点位快照。</p></div>
        <ul v-if="template" class="item-list">
          <li v-for="item in template.items" :key="item.id || item.label" class="list-row"><span><strong>{{ item.label }}</strong><span class="muted"> · {{ points.find(point => point.id === item.point)?.name }}</span></span><StatusBadge v-if="item.photo" label="需照片" tone="neutral" /></li>
        </ul>
        <p v-else class="empty">该场所暂无模板。</p>
      </section>
    </div>

    <div v-else-if="task" class="work-grid">
      <form :key="formRevision" class="stack" @submit.prevent="saveChecklist">
        <article v-for="item in draft" :key="item.id" class="panel stack">
          <div class="check-head"><div><h3>{{ item.label }}</h3><p class="muted">{{ item.pointName }}</p></div><StatusBadge v-if="item.photo" label="需照片" tone="neutral" /></div>
          <template v-if="!editable || item.issueId">
            <div class="actions"><StatusBadge :label="item.result || '未填写'" /><a v-if="item.issueId" :href="`#/issues/${item.issueId}`" class="text-link">查看工单 {{ item.issueId }}</a></div>
            <p v-if="item.reason" class="muted copy">{{ item.reason }}</p>
          </template>
          <template v-else>
            <fieldset class="choices"><legend>检查结论</legend><div class="choices__grid">
              <label v-for="result in ['正常', '异常', '不适用']" :key="result" class="choice"><input v-model="item.result" type="radio" :name="`result_${item.id}`" :value="result" :disabled="busy"><span>{{ result }}</span></label>
            </div></fieldset>
            <div v-show="item.result === '不适用'"><label class="field">不适用原因<textarea v-model="item.reason" class="field-control" maxlength="500" :disabled="busy"></textarea></label></div>
            <div v-show="item.result === '异常'"><button class="button button--red" :value="`report:${item.id}`" :disabled="busy">保存并上报此项异常</button></div>
          </template>
          <EvidencePhotos :photos="item.photos" />
          <div v-if="editable" v-show="item.result !== '不适用'" class="check-photo">
            <PhotoField :name="`photo_${item.id}`" :label="item.photos.length ? '更换检查照片' : '检查照片'" @change="file => { item.file = file; item.upload = null; }" />
          </div>
        </article>
        <p v-if="message" class="notice notice--alert" role="alert">{{ message }}</p>
        <div v-if="editable" class="actions"><button class="button" value="draft" :disabled="busy">保存草稿</button><button class="button button--red" value="submit" :disabled="busy">提交并归档</button></div>
      </form>
      <aside class="panel stack">
        <div class="panel-header"><h2>任务信息</h2></div>
        <DataPairs :rows="[['任务编号', task.id], ['场所', placeName(task.place)], ['检查人', userName(task.inspector)], ['已填项目', `${task.items.filter(item => item.result).length} / ${task.items.length}`], ['发布时间', when(task.created)], ['提交时间', when(task.submitted)]]" />
        <StatusBadge :label="state(task)" />
        <p v-if="editable" class="notice">填完所有项目并上报各项异常后可提交。隐患工单会继续独立处理。</p>
      </aside>
    </div>
  </PageFrame>
</template>
