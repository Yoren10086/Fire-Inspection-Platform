<script setup>
import { computed } from 'vue';

const props = defineProps({
  label: { type: String, required: true },
  tone: { type: String, default: '' },
});

const tones = {
  紧急: 'alert',
  待确认接报: 'alert',
  超期: 'alert',
  待受理: 'neutral',
  待整改: 'alert',
  待复验: 'review',
  已完成: 'done',
  已销项: 'done',
  正常: 'done',
  异常: 'alert',
  不适用: 'neutral',
  未填写: 'neutral',
};

const statusTone = computed(() => props.tone || tones[props.label]);
</script>

<template>
  <span class="status" :class="statusTone && 'status--' + statusTone">{{ label }}</span>
</template>
