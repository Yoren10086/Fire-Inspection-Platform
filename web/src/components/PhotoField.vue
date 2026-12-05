<script setup>
defineProps({
  label: { type: String, required: true },
  name: { type: String, required: true },
  required: Boolean,
});
defineEmits(['change']);
</script>

<template>
  <label class="field">
    {{ label }}
    <input :name="name" type="file" accept="image/jpeg,image/png,image/webp" :required="required" @change="$emit('change', $event.target.files[0])">
    <small>JPG、PNG 或 WebP，单张最多 10 MB</small>
  </label>
</template>
