<script setup>
import { computed, ref, watch } from 'vue';
import { api, go, may, uploadPhoto } from '../api.js';
import DataPairs from './DataPairs.vue';
import EmergencyContacts from './EmergencyContacts.vue';
import PageFrame from './PageFrame.vue';
import PhotoField from './PhotoField.vue';

const props = defineProps({ account: Object, config: Object, task: Object, item: Object, query: URLSearchParams });
const emit = defineEmits(['updated', 'notify']);
const places = computed(() => props.config.places.filter(place => may(props.account, 'report', place.id)));
const placeId = ref(props.task?.place ?? places.value.find(place => place.id === props.query.get('place'))?.id ?? places.value[0]?.id ?? '');
const place = computed(() => places.value.find(row => row.id === placeId.value));
const contacts = computed(() => [['主联系人', place.value?.primary], ['备用联系人', place.value?.backup]].flatMap(([label, id]) => {
  const user = props.config.users.find(row => row.id === id);
  return user ? [{ label, id, name: user.name, phone: user.phone }] : [];
}));
const eligible = computed(() => props.config.users.filter(user => may(user, 'report', placeId.value) || may(user, 'repair', placeId.value)));
const point = ref('');
const title = ref(props.item?.label ?? '');
const description = ref('');
const priority = ref('普通');
const onsite = ref(false);
const onsiteBy = ref(props.account.id);
const onsiteText = ref('');
const request = globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random()}`;
const files = { before: null, onsite: null };
const uploads = { before: null, onsite: null };
const error = ref('');
const busy = ref(false);
const returnPath = computed(() => props.task ? `/tasks/${props.task.id}` : '/issues');
const linkedIssue = computed(() => props.item?.issueId);
const invalidTask = computed(() => props.task && (props.task.submitted || props.task.inspector !== props.account.id || props.item?.result !== '异常'));
const needsPhoto = computed(() => priority.value !== '紧急' && (!props.item || (props.item.photo && !props.item.photos?.length)));

watch(placeId, () => { point.value = ''; onsiteBy.value = props.account.id; });

function saveFile(key, file) {
  files[key] = file;
  uploads[key] = null;
}

async function submitReport() {
  if (busy.value) return;
  busy.value = true;
  error.value = '';
  try {
    if (files.before) uploads.before ??= await uploadPhoto(files.before);
    if (onsite.value && files.onsite) uploads.onsite ??= await uploadPhoto(files.onsite);
    const body = {
      place: placeId.value, point: point.value, task: props.task?.id, item: props.item?.id, request,
      title: title.value, description: description.value, priority: priority.value,
      beforeIds: uploads.before ? [uploads.before.id] : [], onsite: onsite.value,
      onsiteBy: onsite.value ? onsiteBy.value : undefined, onsiteText: onsite.value ? onsiteText.value : undefined,
      onsitePhotoIds: onsite.value && uploads.onsite ? [uploads.onsite.id] : [],
    };
    const issue = await api('/issues', { method: 'POST', body });
    emit('updated');
    emit('notify', priority.value === '紧急' ? '工单已上报，主、备用接报人均可查看待确认事项。' : '工单已创建，等待受理。');
    go(`/issues/${issue.id}`);
  } catch (e) {
    error.value = e.message;
  } finally {
    busy.value = false;
  }
}
</script>

<template>
  <PageFrame :title="linkedIssue ? '异常已上报' : item ? '检查异常上报' : '独立上报隐患'">
    <template #crumbs>
      <nav class="breadcrumb" aria-label="当前位置"><a :href="`#${returnPath}`">{{ task ? '检查任务' : '隐患台账' }}</a><span aria-hidden="true">›</span><span>{{ task ? '异常上报' : '独立上报' }}</span></nav>
    </template>
    <div v-if="linkedIssue" class="stack">
      <p class="notice">此异常已有工单，可继续查看处置进度。</p>
      <div class="actions"><a :href="`#/issues/${linkedIssue}`" class="button button--navy">查看 {{ linkedIssue }}</a><a :href="`#${returnPath}`" class="button">返回检查任务</a></div>
    </div>
    <p v-else-if="invalidTask" class="notice notice--alert">请由检查人在检查任务中将此项保存为异常后上报。</p>
    <p v-else-if="!place" class="notice notice--alert">当前账号没有可上报的场所。</p>
    <div v-else class="work-grid">
      <form class="panel stack" @submit.prevent="submitReport">
        <DataPairs v-if="item" :rows="[['场所', place.name], ['点位', item.pointName], ['检查项', item.label]]" />
        <div v-else class="form-grid">
          <label class="field">场所<select v-model="placeId" class="field-control select" required><option v-for="row in places" :key="row.id" :value="row.id">{{ row.name }}</option></select></label>
          <label class="field">检查点位<select v-model="point" class="field-control select" required><option value="">请选择点位</option><option v-for="row in place.points" :key="row.id" :value="row.id">{{ row.name }}</option></select></label>
        </div>
        <label class="field">隐患名称<input v-model="title" class="field-control" maxlength="100" :required="priority !== '紧急'"></label>
        <label class="field">问题描述<textarea v-model="description" class="field-control" maxlength="1200" required></textarea></label>
        <label class="field">优先级<select v-model="priority" class="field-control select"><option>普通</option><option>紧急</option></select></label>
        <div><PhotoField name="before" label="现场照片" :required="needsPhoto" @change="saveFile('before', $event)" /><p v-if="item?.photos?.length" class="notice">已关联此检查项的现场照片。</p></div>
        <label class="check"><input v-model="onsite" type="checkbox">已当场改正</label>
        <div v-show="onsite" class="stack">
          <label class="field">当场处置人<select v-model="onsiteBy" class="field-control select" :required="onsite"><option value="">请选择处置人</option><option v-for="user in eligible" :key="user.id" :value="user.id">{{ user.name }}</option></select></label>
          <label class="field">当场处置措施<textarea v-model="onsiteText" class="field-control" maxlength="1200" :required="onsite"></textarea></label>
          <PhotoField name="onsitePhoto" label="当场改正证据" :required="onsite" @change="saveFile('onsite', $event)" />
        </div>
        <p v-if="error" class="notice notice--alert" role="alert">{{ error }}</p>
        <div class="actions"><button class="button button--red" :disabled="busy">提交隐患工单</button><a :href="`#${returnPath}`" class="button">取消</a></div>
      </form>
      <aside class="panel stack">
        <div><div class="panel-header"><h2>紧急接报联系人</h2><p class="muted">{{ place.name }}</p></div><EmergencyContacts :contacts="contacts" /></div>
        <p class="notice notice--alert">紧急隐患请按单位应急预案立即报告。发现火灾请立即报警并启动单位应急预案。</p>
        <p class="muted">这里显示演示联系电话。紧急上报可先提交地点和问题描述，照片可在工单中补录。</p>
      </aside>
    </div>
  </PageFrame>
</template>
