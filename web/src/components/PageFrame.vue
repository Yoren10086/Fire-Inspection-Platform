<script setup>
import { watchEffect } from 'vue';

const props = defineProps({
  title: { type: String, required: true },
  detail: { type: String, default: '' },
});

watchEffect(() => {
  document.title = `${props.title} · 消防安全自查系统`;
});
</script>

<template>
  <div class="page-banner"><h1 class="wrap">{{ title }}</h1></div>
  <div class="wrap page">
    <div v-if="$slots.crumbs || detail || $slots.actions" class="page-meta">
      <slot name="crumbs" />
      <p v-if="detail" class="muted">{{ detail }}</p>
      <div v-if="$slots.actions" class="actions"><slot name="actions" /></div>
    </div>
    <slot />
  </div>
</template>
