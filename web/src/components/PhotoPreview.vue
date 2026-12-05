<script setup>
import { nextTick, ref } from 'vue';

const dialog = ref(null);
const current = ref(null);

async function show(photo) {
  current.value = photo;
  await nextTick();
  if (dialog.value && !dialog.value.open) dialog.value.showModal();
}

defineExpose({ show });
</script>

<template>
  <dialog ref="dialog" class="photo-preview" aria-label="照片预览" @close="current = null">
    <template v-if="current">
      <div class="photo-preview__header">
        <h2>{{ current.name }}</h2>
        <form method="dialog">
          <button class="photo-preview__close" type="submit" aria-label="关闭" title="关闭" autofocus>
            <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
              <path d="m6 6 12 12M18 6 6 18" stroke-linecap="round" />
            </svg>
          </button>
        </form>
      </div>
      <img :src="current.src" :alt="current.name">
    </template>
  </dialog>
</template>
