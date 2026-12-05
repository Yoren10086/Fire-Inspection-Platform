<script setup>
import { ref, watch } from 'vue';
import { getToken } from '../api.js';
import PhotoPreview from './PhotoPreview.vue';

const props = defineProps({ photos: { type: Array, default: () => [] } });
const photosWithUrls = ref([]);
const preview = ref(null);

watch(() => props.photos, async (photos, previous, onCleanup) => {
  const abort = new AbortController();
  const urls = [];
  onCleanup(() => {
    abort.abort();
    urls.forEach(URL.revokeObjectURL);
  });
  photosWithUrls.value = [];
  const token = getToken();
  const entries = await Promise.all(photos.map(async photo => {
    if (photo.sample && /^[a-z]+$/.test(photo.sample)) {
      return { ...photo, src: `/samples/${photo.sample}.webp` };
    }
    if (!photo.url?.startsWith('/api/') || !token) return null;
    try {
      const response = await fetch(photo.url, { headers: { Authorization: `Bearer ${token}` }, signal: abort.signal });
      if (!response.ok || !response.headers.get('Content-Type')?.startsWith('image/')) return null;
      const blob = await response.blob();
      if (abort.signal.aborted) return null;
      const src = URL.createObjectURL(blob);
      urls.push(src);
      return { ...photo, src };
    } catch {
      return null;
    }
  }));
  if (!abort.signal.aborted) photosWithUrls.value = entries.filter(Boolean);
}, { immediate: true });

</script>

<template>
  <div v-if="photosWithUrls.length" class="thumbs">
    <button v-for="photo in photosWithUrls" :key="photo.id || photo.src" type="button" class="thumb" @click="preview.show(photo)">
      <img :src="photo.src" alt="">
      <span>{{ photo.name }}</span>
    </button>
  </div>
  <PhotoPreview ref="preview" />
</template>
