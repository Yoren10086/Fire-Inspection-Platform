<script setup>
import { computed, ref } from 'vue';
import { when } from '../api.js';
import DataPairs from './DataPairs.vue';
import EmergencyContacts from './EmergencyContacts.vue';
import EvidencePhotos from './EvidencePhotos.vue';
import IssueActionForm from './IssueActionForm.vue';
import PageFrame from './PageFrame.vue';
import StatusBadge from './StatusBadge.vue';

const props = defineProps({ account: Object, issue: Object, config: Object });
defineEmits(['saved']);
const busy = ref(false);
const place = computed(() => props.config.places.find(row => row.id === props.issue.place));
const actions = computed(() => ['receive', 'assign', 'repair', 'review', 'reassign', 'sign', 'supplement'].filter(action => props.issue.actions?.[action]));
const userName = id => props.config.users.find(user => user.id === id)?.name ?? id ?? '—';
const info = computed(() => {
  const issue = props.issue;
  return [
    ['工单编号', issue.id], ['场所与点位', `${place.value?.name ?? issue.place} · ${issue.pointName}`],
    ['来源', issue.source ? `${issue.source.task} · ${issue.source.label || '检查异常'}` : '现场独立上报'],
    ['上报时间（北京时间）', when(issue.found)], ['上报人', userName(issue.reporter)],
    ['整改责任人', userName(issue.assignee)], ['整改期限（北京时间）', when(issue.due)], ['复验人', userName(issue.reviewer)],
  ];
});
const history = computed(() => [...props.issue.events].reverse());
</script>

<template>
  <PageFrame :title="issue.title">
    <template #crumbs>
      <nav class="breadcrumb" aria-label="当前位置"><a href="#/issues">隐患台账</a><span aria-hidden="true">›</span><span>{{ issue.id }}</span></nav>
    </template>
    <template #actions>
      <StatusBadge :label="issue.priority" :tone="issue.priority === '紧急' ? 'alert' : 'neutral'" /><StatusBadge :label="issue.state" /><StatusBadge v-if="issue.late" label="超期" />
    </template>
    <div class="work-grid">
      <div class="stack">
        <section class="panel stack">
          <div class="panel-header"><h2>工单信息</h2></div>
          <DataPairs :rows="info" />
          <div v-if="issue.source?.readable"><a :href="`#/tasks/${issue.source.task}`" class="text-link">查看来源任务 {{ issue.source.task }}</a></div>
          <div><h3>问题描述</h3><p class="copy">{{ issue.description }}</p></div>
        </section>
        <section class="panel">
          <div class="panel-header"><h2>处置时间线</h2></div>
          <ol class="timeline">
            <li v-for="(record, index) in history" :key="record.id ?? index">
              <strong>{{ record.action }}</strong>
              <p class="muted">{{ record.name }}（{{ record.actor }}） · {{ when(record.time) }}</p>
              <p v-if="record.text" class="copy">{{ record.text }}</p>
              <EvidencePhotos :photos="record.photos" />
            </li>
          </ol>
        </section>
      </div>
      <aside class="stack">
        <section v-if="issue.priority === '紧急'" class="panel stack">
          <div class="panel-header"><h2>紧急接报</h2></div>
          <EmergencyContacts :contacts="issue.contacts" />
          <template v-if="issue.receipt">
            <StatusBadge label="已确认接报" tone="done" />
            <DataPairs :rows="[['确认人', `${issue.receipt.name}（${issue.receipt.actor}）`], ['确认时间（北京时间）', when(issue.receipt.time)]]" />
          </template>
          <StatusBadge v-else label="待确认接报" />
          <p class="notice notice--alert">紧急隐患请按单位应急预案立即报告。发现火灾请立即报警并启动单位应急预案。</p>
        </section>
        <p v-if="issue.state === '待复验' && issue.lastRepairer === account.id" class="notice notice--alert">当前账号是当轮整改人，复验须由另一授权账号执行。</p>
        <IssueActionForm v-for="action in actions" :key="`${action}:${issue.version}`" :action="action" :account="account" :issue="issue" :place="place" :users="config.users" :disabled="busy" @pending="busy = $event" @saved="(record, message) => $emit('saved', record, message)" />
        <p v-if="!actions.length && issue.priority !== '紧急'" class="notice">{{ issue.state === '已销项' ? '本工单已完成签认。' : '当前账号可查看该工单，处理操作由对应责任人执行。' }}</p>
      </aside>
    </div>
  </PageFrame>
</template>
