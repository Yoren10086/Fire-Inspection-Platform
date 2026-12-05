<script setup>
import { computed, ref, watch } from 'vue';
import { api, go, permitted, uploadPhoto, when } from '../api.js';
import { sampleUrl } from '../notices.js';
import PageFrame from '../components/PageFrame.vue';
import RecordTable from '../components/RecordTable.vue';
import StatusBadge from '../components/StatusBadge.vue';

const props = defineProps({ account: Object, routePath: String });
const emit = defineEmits(['notify']);
const base = '/manage/notices';
const id = computed(() => props.routePath === base ? '' : props.routePath.slice(base.length + 1));
const editing = computed(() => Boolean(id.value));
const creating = computed(() => id.value === 'new');
const canManage = computed(() => permitted(props.account, 'manage'));
const rows = ref([]);
const record = ref(null);
const form = ref(null);
const loading = ref(false);
const saving = ref(false);
const failure = ref('');
const feedback = ref('');
const columns = [
  { key: 'title', label: '通告标题' },
  { key: 'status', label: '状态' },
  { key: 'updatedAt', label: '更新时间' },
  { key: 'publishedAt', label: '发布时间' },
];

watch(() => [id.value, props.account.id], async ([currentId], previous, onCleanup) => {
  let active = true;
  onCleanup(() => { active = false; });
  failure.value = '';
  feedback.value = '';
  record.value = null;
  form.value = null;
  if (!canManage.value) return;
  loading.value = true;
  try {
    if (!currentId) {
      const data = await api(base);
      if (active) rows.value = data;
      return;
    }
    const data = currentId === 'new' ? null : await api(base + '/' + encodeURIComponent(currentId));
    if (!active) return;
    record.value = data;
    form.value = { title: data?.title ?? '', body: data?.body ?? '', keepSample: Boolean(data?.sample), images: [...(data?.images ?? [])] };
  } catch (error) {
    if (active) failure.value = error.message;
  } finally {
    if (active) loading.value = false;
  }
}, { immediate: true });

async function addImages(event) {
  if (saving.value) return;
  const files = Array.from(event.target.files);
  event.target.value = '';
  if (!files.length) return;
  feedback.value = '';
  const draft = form.value;
  if (files.length + draft.images.length > 8) {
    feedback.value = '每条通告最多上传 8 张图片。';
    return;
  }
  saving.value = true;
  try {
    for (const file of files) {
      const image = await uploadPhoto(file, base + '/images');
      if (form.value !== draft) return;
      draft.images.push(image);
    }
  } catch (error) {
    if (form.value === draft) feedback.value = error.message;
  } finally {
    saving.value = false;
  }
}

async function save(event) {
  if (saving.value) return;
  const draft = form.value;
  const current = record.value;
  const published = event.submitter?.value === 'published';
  const { title, body, keepSample, images } = draft;
  saving.value = true;
  feedback.value = '';
  try {
    await api(current ? base + '/' + current.id : base, {
      method: current ? 'PUT' : 'POST',
      body: { title, body, keepSample, published, version: current?.version ?? 0, imageIds: images.map(image => image.id) },
    });
    if (form.value !== draft) return;
    emit('notify', published ? current?.publishedAt ? '已更新通告。' : '通告已发布。' : current?.publishedAt ? '已撤回通告并保存草稿。' : '草稿已保存。');
    go(base);
  } catch (error) {
    if (form.value === draft) feedback.value = error.message;
  } finally {
    saving.value = false;
  }
}

async function remove() {
  if (saving.value || !window.confirm('确定删除这条通告及其配图吗？')) return;
  const current = record.value;
  saving.value = true;
  feedback.value = '';
  try {
    await api(base + '/' + current.id + '?version=' + current.version, { method: 'DELETE' });
    if (record.value !== current) return;
    emit('notify', '已删除通告。');
    go(base);
  } catch (error) {
    if (record.value === current) feedback.value = error.message;
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <PageFrame :title="editing ? creating ? '新建通告' : '编辑通告' : '通告管理'">
    <template #crumbs>
      <nav class="breadcrumb" aria-label="当前位置">
        <a href="#/notices">通告</a><span aria-hidden="true">›</span>
        <template v-if="editing">
          <a href="#/manage/notices">通告管理</a><span aria-hidden="true">›</span><span>{{ creating ? '新建' : '编辑' }}</span>
        </template>
        <span v-else>通告管理</span>
      </nav>
    </template>
    <template v-if="canManage && !editing" #actions><a class="button button--red" href="#/manage/notices/new">新建通告</a></template>
    <p v-if="!canManage" class="notice notice--alert" role="alert">仅消防安全管理人可以管理通告。</p>
    <p v-else-if="loading" class="empty" role="status">正在加载通告…</p>
    <p v-else-if="failure" class="notice notice--alert" role="alert">{{ failure }}</p>
    <RecordTable v-else-if="!editing" :columns="columns" :rows="rows" label="通告管理列表" empty="还没有通告。">
      <template #title="{ row }"><a :href="'#/manage/notices/' + row.id">{{ row.title }}</a></template>
      <template #status="{ row }"><StatusBadge :label="row.publishedAt ? '已发布' : '草稿'" :tone="row.publishedAt ? 'done' : 'neutral'" /></template>
      <template #updatedAt="{ row }">{{ when(row.updatedAt) }}</template>
      <template #publishedAt="{ row }">{{ when(row.publishedAt) }}</template>
    </RecordTable>
    <form v-else-if="form" class="panel stack notice-editor" @submit.prevent="save">
      <label class="field">通告标题<input v-model.trim="form.title" class="field-control" maxlength="100" required></label>
      <label class="field">通告正文<textarea v-model.trim="form.body" class="field-control" maxlength="12000" rows="9" required></textarea></label>
      <label class="field">通告图片
        <input type="file" multiple accept="image/jpeg,image/png,image/webp" :disabled="saving" @change="addImages">
        <small>首次发布需要配图。最多上传 8 张 JPG、PNG 或 WebP，单张最多 10 MB。第一张图作为封面。</small>
      </label>
      <ul v-if="form.keepSample || form.images.length" class="notice-image-list">
        <li v-if="form.keepSample">
          <img :src="sampleUrl(record.sample)" alt="原通告配图">
          <span>原通告配图</span>
          <button type="button" class="button" :disabled="saving" aria-label="移除原通告配图" @click="form.keepSample = false">移除</button>
        </li>
        <li v-for="(image, index) in form.images" :key="image.id">
          <img :src="image.url" :alt="image.name">
          <span>{{ image.name }}</span>
          <button type="button" class="button" :disabled="saving" :aria-label="'移除 ' + image.name" @click="form.images.splice(index, 1)">移除</button>
        </li>
      </ul>
      <p v-if="feedback" class="notice notice--alert" role="alert">{{ feedback }}</p>
      <div class="actions">
        <button class="button button--red" value="published" :disabled="saving">{{ record?.publishedAt ? '保存修改' : '发布通告' }}</button>
        <button class="button" value="draft" :disabled="saving">{{ record?.publishedAt ? '撤回并保存草稿' : '保存草稿' }}</button>
        <a v-if="record?.publishedAt" class="button" :href="'#/notices/' + record.id">查看通告</a>
        <button v-if="record" class="button" type="button" :disabled="saving" @click="remove">删除通告</button>
      </div>
    </form>
  </PageFrame>
</template>
