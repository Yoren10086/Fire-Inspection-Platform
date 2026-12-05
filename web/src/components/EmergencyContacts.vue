<script setup>
defineProps({ contacts: { type: Array, default: () => [] } });
</script>

<template>
  <ul class="item-list">
    <li v-for="contact in contacts" :key="contact.id" class="list-row">
      <span><strong>{{ contact.name }}</strong><span class="muted"> · {{ contact.label }}</span></span>
      <span>{{ contact.phone }}</span>
    </li>
  </ul>
</template>
