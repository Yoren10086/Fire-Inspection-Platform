<script setup>
defineProps({ rows: { type: Array, required: true } });
</script>

<template>
  <dl class="data-pairs">
    <div v-for="[label, value] in rows" :key="label">
      <dt>{{ label }}</dt>
      <dd>{{ value || '—' }}</dd>
    </div>
  </dl>
</template>
