<script setup>
import { computed, ref, watch } from 'vue';
import { api, go, hasSite, permitted, roleLabels } from '../api.js';
import PageFrame from '../components/PageFrame.vue';
import UiIcon from '../components/UiIcon.vue';

const props = defineProps({
  account: { type: Object, required: true },
  routePath: { type: String, required: true },
  query: { type: URLSearchParams, required: true },
  config: { type: Object, default: null },
  loading: Boolean,
  error: { type: String, default: '' },
  demoEnabled: Boolean,
});

const emit = defineEmits(['updated', 'notify']);

const tabs = [
  ['places', '场所与点位'],
  ['templates', '检查模板'],
  ['accounts', '账号与角色'],
];
const editLabels = {
  places: ['新增场所', '编辑场所', '保存场所'],
  templates: ['新增检查模板', '编辑检查模板', '保存模板'],
  accounts: ['新增演示账号', '编辑演示账号', '保存账号'],
};
const createLabels = { places: '新增场所', templates: '新增模板', accounts: '新增账号' };
const peopleFields = [
  ['manager', '消防管理岗', 'assign'],
  ['reviewer', '默认复验人', 'review'],
  ['primary', '主接报联系人', 'receive'],
  ['backup', '备用接报联系人', 'receive'],
];

const route = computed(() => /^\/settings(?:\/(places|templates|accounts)(?:\/([A-Z]+-\d+|new))?)?$/.exec(props.routePath));
const type = computed(() => route.value?.[1] || 'places');
const id = computed(() => route.value?.[2]);
const creating = computed(() => id.value === 'new');
const admin = computed(() => permitted(props.account, 'manage'));
const globalAdmin = computed(() => hasSite(props.account, '*'));
const canCreate = computed(() => type.value === 'templates' || globalAdmin.value);
const canEdit = computed(() => type.value !== 'accounts' || globalAdmin.value);
const pathForSettings = (category, entry = '') => '/settings/' + category + (entry ? '/' + entry : '');

const places = computed(() => props.config?.places ?? []);
const users = computed(() => props.config?.users ?? []);
const templates = computed(() => props.config?.templates ?? []);
const rows = computed(() => ({ places: places.value, templates: templates.value, accounts: users.value })[type.value]);
const item = computed(() => rows.value.find((row) => row.id === id.value));
const title = computed(() => {
  if (!id.value) return tabs.find(([key]) => key === type.value)[1];
  if (type.value === 'accounts' && !props.demoEnabled) return creating.value ? '新增账号' : '编辑账号';
  return editLabels[type.value][creating.value ? 0 : 1];
});

const errorMessage = computed(() => {
  if (!route.value) return '链接不存在，请从首页或主导航进入。';
  if (!admin.value) return '基础配置仅对具备管理权限的账号开放。';
  if (props.error) return props.error;
  if (props.loading) return '';
  if (creating.value && !canCreate.value) return '当前账号没有新增该类配置的权限。';
  if (id.value && !creating.value && !canEdit.value) return '账号配置需要具备全部场所管理权限。';
  if (id.value && !creating.value && !item.value) return '配置不存在，或当前账号无权访问。';
  if (id.value && type.value === 'templates' && !places.value.length) return '请先配置场所与检查点。';
  return '';
});

const form = ref({});
const snapshot = ref(null);
const pending = ref(false);
const saveError = ref('');
let nextKey = 0;

function placeName(placeId) {
  return places.value.find((place) => place.id === placeId)?.name ?? '—';
}

function userName(userId) {
  return users.value.find((user) => user.id === userId)?.name ?? '—';
}

function detail(row) {
  if (type.value === 'places') return `${row.points.length} 个检查点 · 默认复验人 ${userName(row.reviewer)} · 主接报人 ${userName(row.primary)}`;
  if (type.value === 'templates') return `${placeName(row.place)} · ${row.items.length} 个检查项`;
  const scope = row.sites.includes('*') ? '全部场所' : row.sites.map(placeName).join('、');
  return `${row.id} · ${roleLabels[row.role] || row.role} · ${scope}`;
}

function pointEditor(point = {}) {
  return { key: nextKey++, id: point.id, name: point.name ?? '' };
}

function templateEditor(row = {}) {
  return { key: nextKey++, point: row.point ?? '', label: row.label ?? '', photo: !!row.photo };
}

function people(permission) {
  return users.value.filter((user) => permitted(user, permission)
    && (creating.value ? hasSite(user, '*') : hasSite(user, id.value))
    && (permission !== 'receive' || user.phone));
}

watch([() => props.routePath, () => props.config, () => props.query], () => {
  const existing = item.value;
  const placeId = existing?.place ?? props.query.get('place');
  saveError.value = '';
  snapshot.value = existing ? JSON.parse(JSON.stringify(existing)) : null;
  if (type.value === 'places') {
    form.value = {
      name: existing?.name ?? '',
      manager: existing?.manager ?? '',
      reviewer: existing?.reviewer ?? '',
      primary: existing?.primary ?? '',
      backup: existing?.backup ?? '',
      points: (existing?.points ?? [{}]).map(pointEditor),
    };
  } else if (type.value === 'templates') {
    form.value = {
      name: existing?.name ?? props.query.get('name') ?? '',
      place: places.value.find((place) => place.id === placeId)?.id ?? places.value[0]?.id ?? '',
      items: (existing?.items ?? [{}]).map(templateEditor),
    };
  } else {
    form.value = {
      name: existing?.name ?? '',
      role: existing?.role ?? '',
      phone: existing?.phone ?? '',
      sites: [...(existing?.sites ?? [])],
      password: '',
    };
  }
}, { immediate: true });

const selectedPlace = computed(() => places.value.find((place) => place.id === form.value.place));

function submitPayload() {
  const data = { ...form.value, name: form.value.name.trim() };
  if (!data.name) throw new Error('请填写名称。');
  if (type.value === 'places') {
    data.points = data.points.map(({ id: pointId, name }) => ({ id: pointId, name: name.trim() }));
    if (!data.points.length || data.points.some((point) => !point.name)
      || new Set(data.points.map((point) => point.name)).size !== data.points.length) {
      throw new Error('请配置至少一个名称互不重复的检查点。');
    }
    if (data.primary === data.backup) throw new Error('请选择两位不同的接报联系人。');
  } else if (type.value === 'templates') {
    data.items = data.items.map(({ point, label, photo }) => ({ point, label: label.trim(), photo }));
    if (!data.items.length || data.items.some((row) => !row.point || !row.label)) {
      throw new Error('请配置至少一个包含检查内容和点位的条目。');
    }
  } else {
    data.phone = data.phone.trim();
    if (!data.sites.length) throw new Error('请选择至少一个授权场所。');
    if (data.sites.includes('*')) data.sites = ['*'];
    if (!data.password) delete data.password;
  }
  if (snapshot.value) data.snapshot = snapshot.value;
  return data;
}

async function save() {
  if (pending.value) return;
  const category = type.value;
  const isNew = creating.value;
  const endpoint = '/config/' + category + (isNew ? '' : '/' + id.value);
  pending.value = true;
  saveError.value = '';
  try {
    await api(endpoint, { method: isNew ? 'POST' : 'PUT', body: submitPayload() });
    emit('updated');
    emit('notify', '配置已保存。');
    go(pathForSettings(category));
  } catch (failure) {
    saveError.value = failure.message || '无法保存配置，请重试。';
  } finally {
    pending.value = false;
  }
}
</script>

<template>
  <PageFrame v-if="errorMessage" title="页面不可用">
    <div class="stack">
      <p class="notice notice--alert" role="alert">{{ errorMessage }}</p>
      <div><a class="button button--navy" :href="admin && id ? '#' + pathForSettings(type) : '#/'">返回上一级</a></div>
    </div>
  </PageFrame>
  <PageFrame v-else :title="title">
    <template #crumbs>
      <nav class="breadcrumb" aria-label="当前位置"><a href="#/">首页</a><span aria-hidden="true">›</span><span>基础配置</span></nav>
    </template>
    <template v-if="!id && canCreate" #actions>
      <a class="button button--red" :href="'#' + pathForSettings(type, 'new')">{{ createLabels[type] }}</a>
    </template>

    <nav class="tab-row" aria-label="配置分类">
      <a v-for="[key, label] in tabs" :key="key" :href="'#' + pathForSettings(key)"
        :aria-current="key === type ? 'page' : undefined">{{ label }}</a>
    </nav>
    <p v-if="loading" class="empty">正在加载基础配置。</p>
    <div v-else-if="!id" class="panel">
      <ul v-if="rows.length" class="item-list">
        <li v-for="row in rows" :key="row.id">
          <a v-if="canEdit" class="list-row" :href="'#' + pathForSettings(type, row.id)">
            <span><span class="row-title">{{ row.name }}</span><span class="muted">{{ detail(row) }}</span></span>
            <span class="row-side"><UiIcon name="arrow" /></span>
          </a>
          <div v-else class="list-row">
            <span><span class="row-title">{{ row.name }}</span><span class="muted">{{ detail(row) }}</span></span>
          </div>
        </li>
      </ul>
      <p v-else class="empty">暂无配置记录。</p>
    </div>
    <form v-else class="panel stack" @submit.prevent="save">
      <template v-if="type === 'places'">
        <label class="field">场所名称<input v-model="form.name" class="field-control" required maxlength="100"></label>
        <div class="form-grid">
          <label v-for="[key, label, permission] in peopleFields" :key="key" class="field">{{ label }}
            <select v-model="form[key]" class="field-control select" required>
              <option value="">请选择账号</option>
              <option v-for="person in people(permission)" :key="person.id" :value="person.id">{{ person.name }}</option>
            </select>
          </label>
        </div>
        <p v-if="creating" class="notice">新场所可选择已授权全部场所的账号作为初始负责人。</p>
        <div class="section-head"><h2>检查点</h2><button type="button" class="button" @click="form.points.push(pointEditor())">添加点位</button></div>
        <div class="stack">
          <div v-for="(point, index) in form.points" :key="point.key" class="editor-row point-editor">
            <label class="field">点位名称<input v-model="point.name" class="field-control" required maxlength="100"></label>
            <button type="button" class="button" @click="form.points.splice(index, 1)">移除此点位</button>
          </div>
        </div>
      </template>

      <template v-else-if="type === 'templates'">
        <div class="form-grid">
          <label class="field">模板名称<input v-model="form.name" class="field-control" required maxlength="100"></label>
          <label v-if="creating" class="field">适用场所
            <select v-model="form.place" class="field-control select" required @change="form.items.forEach((row) => { row.point = ''; })">
              <option v-for="place in places" :key="place.id" :value="place.id">{{ place.name }}</option>
            </select>
          </label>
          <div v-else><dl class="data-pairs"><div><dt>适用场所</dt><dd>{{ selectedPlace?.name }}</dd></div></dl></div>
        </div>
        <div class="section-head"><h2>检查清单</h2><button type="button" class="button" @click="form.items.push(templateEditor())">添加检查项</button></div>
        <div class="stack">
          <div v-for="(row, index) in form.items" :key="row.key" class="editor-row">
            <label class="field">检查点位
              <select v-model="row.point" class="field-control select" required>
                <option value="">请选择点位</option>
                <option v-for="point in selectedPlace?.points" :key="point.id" :value="point.id">{{ point.name }}</option>
              </select>
            </label>
            <label class="field">检查项内容<input v-model="row.label" class="field-control" required maxlength="120"></label>
            <label class="check"><input v-model="row.photo" type="checkbox">要求拍照</label>
            <button type="button" class="button" aria-label="移除此检查项" @click="form.items.splice(index, 1)">移除</button>
          </div>
        </div>
      </template>

      <template v-else>
        <div class="form-grid">
          <label class="field">姓名<input v-model="form.name" class="field-control" required maxlength="60"></label>
          <label class="field">角色
            <select v-model="form.role" class="field-control select" required>
              <option value="">请选择角色</option>
              <option v-if="form.role === 'pending'" value="pending" disabled>待授权，请选择角色</option>
              <template v-for="(label, key) in roleLabels" :key="key">
                <option v-if="key !== 'pending'" :value="key">{{ label }}</option>
              </template>
            </select>
          </label>
          <label class="field">{{ demoEnabled ? '演示联系电话' : '联系电话' }}
            <input v-model="form.phone" class="field-control" type="tel" maxlength="30">
          </label>
          <label class="field">{{ creating ? '登录密码' : '设置新密码' }}
            <input v-model="form.password" class="field-control" type="password" autocomplete="new-password"
              :required="creating && !demoEnabled" minlength="8" maxlength="128">
            <small v-if="creating && demoEnabled">留空时可通过演示账号入口登录。</small>
          </label>
        </div>
        <fieldset class="choices"><legend>场所授权</legend>
          <div class="stack">
            <label class="check"><input v-model="form.sites" type="checkbox" value="*">全部场所（包含后续新增）</label>
            <label v-for="place in places" :key="place.id" class="check"><input v-model="form.sites" type="checkbox" :value="place.id">{{ place.name }}</label>
          </div>
        </fieldset>
      </template>
      <p v-if="saveError" class="notice notice--alert" role="alert">{{ saveError }}</p>
      <div class="actions">
        <button class="button button--red" :disabled="pending">{{ pending ? '正在保存…' : editLabels[type][2] }}</button>
        <a class="button" :href="'#' + pathForSettings(type)">返回列表</a>
      </div>
    </form>
  </PageFrame>
</template>
