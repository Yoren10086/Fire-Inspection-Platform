<script setup>
import { computed, ref } from 'vue';
import { api, may, permitted, uploadPhoto } from '../api.js';
import PhotoField from './PhotoField.vue';

const props = defineProps({ account: Object, issue: Object, place: Object, users: Array, action: String, disabled: Boolean });
const emit = defineEmits(['saved', 'pending']);
const messages = {
  receive: ['确认收到紧急隐患', '确认收到', '已确认接报。'],
  assign: ['受理派单', '确认派单', '已派单，等待整改。'],
  repair: ['提交整改', '提交整改结果', '整改结果已提交，等待复验。'],
  review: ['填写复验', '提交复验', '复验结果已保存。'],
  reassign: ['改派复验人', '确认改派', '复验人已更新。'],
  sign: ['签认销项', '确认签认并销项', '已完成签认销项。'],
  supplement: ['补录现场照片', '保存照片', '补录照片已保存。'],
};
const copy = computed(() => props.action === 'assign' && props.issue.onsite ? ['受理当场改正', '受理并转复验', '已受理当场改正，等待复验。'] : messages[props.action]);
const text = ref('');
const precaution = ref('');
const assignee = ref('');
const reviewer = ref(props.action === 'assign' ? props.place?.reviewer ?? '' : '');
const due = ref(new Date(Date.now() + 56 * 3600000).toISOString().slice(0, 16));
const outcome = ref('通过');
const combined = ref(false);
const error = ref('');
let file;
let upload;
const needAssignment = computed(() => (props.action === 'assign' && !props.issue.onsite) || (props.action === 'review' && outcome.value === '退回' && (!props.issue.assignee || !props.issue.due)));
const repairers = computed(() => props.users.filter(user => may(user, 'repair', props.issue.place) && (props.action !== 'review' || user.id !== props.issue.reviewer)));
const reviewers = computed(() => props.users.filter(user => {
  if (!may(user, 'review', props.issue.place)) return false;
  if (props.action === 'reassign') return user.id !== props.issue.lastRepairer && user.id !== props.issue.reviewer;
  return user.id !== (props.issue.onsite?.by || assignee.value);
}));

function onAssigneeChanged() {
  if (reviewer.value === assignee.value) reviewer.value = '';
}

function saveFile(newFile) {
  file = newFile;
  upload = null;
}

async function submit() {
  if (props.disabled) return;
  error.value = '';
  emit('pending', true);
  try {
    if (file) upload ??= await uploadPhoto(file);
    const deadline = needAssignment.value ? new Date(`${due.value}:00+08:00`).toISOString() : undefined;
    const body = {
      version: props.issue.version, reviewer: reviewer.value || undefined, assignee: assignee.value || undefined,
      due: deadline, text: text.value, precaution: precaution.value, outcome: outcome.value,
      combined: outcome.value === '通过' && combined.value, photoIds: upload ? [upload.id] : [],
    };
    const issue = await api(`/issues/${props.issue.id}/actions/${props.action}`, { method: 'POST', body });
    const message = props.action === 'review' && outcome.value === '退回' ? '原工单已退回整改，历史证据已保留。' : copy.value[2];
    emit('saved', issue, message);
  } catch (e) {
    error.value = e.message;
  } finally {
    emit('pending', false);
  }
}
</script>

<template>
  <form class="panel stack" @submit.prevent="submit">
    <h2>{{ copy[0] }}</h2>
    <p v-if="action === 'receive'" class="notice">确认后记录接报人及接报时间，工单继续按当前阶段流转。</p>

    <template v-if="action === 'review'">
      <label class="field">复验结论<select v-model="outcome" class="field-control select"><option>通过</option><option value="退回">退回整改</option></select></label>
      <label class="field">复验说明<textarea v-model="text" class="field-control" maxlength="1200" placeholder="填写复测结果或退回原因" required></textarea></label>
      <PhotoField name="reviewPhoto" label="复验照片（选填）" @change="saveFile" />
    </template>

    <div v-if="needAssignment" class="form-grid">
      <label class="field">整改人<select v-model="assignee" class="field-control select" required @change="onAssigneeChanged"><option value="">请选择整改人</option><option v-for="user in repairers" :key="user.id" :value="user.id">{{ user.name }}</option></select></label>
      <label class="field">整改期限（北京时间）<input v-model="due" type="datetime-local" class="field-control" required></label>
    </div>
    <label v-if="action === 'assign' || action === 'reassign'" class="field">{{ action === 'assign' ? '复验人' : '授权复验人' }}<select v-model="reviewer" class="field-control select" required><option value="">请选择复验人</option><option v-for="user in reviewers" :key="user.id" :value="user.id">{{ user.name }}</option></select></label>

    <template v-if="action === 'repair'">
      <label class="field">整改措施及结果<textarea v-model="text" class="field-control" maxlength="1200" required></textarea></label>
      <label v-if="issue.priority === '紧急'" class="field">临时防范措施<textarea v-model="precaution" class="field-control" maxlength="1000" required></textarea></label>
      <PhotoField name="repairPhoto" label="整改证据" required @change="saveFile" />
    </template>
    <label v-if="action === 'review' && outcome === '通过' && permitted(account, 'sign')" class="check"><input v-model="combined" type="checkbox">通过后同时签认销项</label>
    <p v-if="action === 'sign'" class="notice">本次签认记录将保存账号 {{ account.id }}、姓名 {{ account.name }} 和签认时间。</p>
    <PhotoField v-if="action === 'supplement'" name="supplementPhoto" label="现场照片" required @change="saveFile" />

    <p v-if="error" class="notice notice--alert" role="alert">{{ error }}</p>
    <div class="actions"><button class="button" :class="['assign', 'receive'].includes(action) ? 'button--red' : 'button--navy'" :disabled="disabled">{{ copy[1] }}</button></div>
  </form>
</template>
