<script setup>
import { computed, ref, watch } from 'vue';
import { api, pathFor, permitted } from '../api.js';
import { noticeDate, sampleUrl } from '../notices.js';
import PhotoPreview from '../components/PhotoPreview.vue';
import PageFrame from '../components/PageFrame.vue';
import UiIcon from '../components/UiIcon.vue';

const props = defineProps({
  account: { type: Object, default: null },
  routePath: { type: String, required: true },
});

const slides = [
  {
    photo: 'hero',
    title: '开展消防安全自查',
    description: '按场所和点位完成检查，发现隐患立即上报，并跟进整改、复验和签认。',
    path: pathFor('/tasks', { state: '待检查' }),
    name: '现场检查',
  },
  {
    photo: 'aisle',
    title: '跟进隐患整改与复验',
    description: '查看工单责任人和期限，核对整改记录并确认复验结果。',
    path: pathFor('/issues', { open: '1' }),
    name: '隐患整改',
  },
  {
    photo: 'door',
    title: '查看近期消防检查计划',
    description: '查看各场所的检查任务、适用清单和完成情况。',
    path: '/tasks',
    name: '检查计划',
  },
];

const announcements = ref([]);
const article = ref(null);
const loading = ref(true);
const error = ref('');
const preview = ref(null);

const activeSlide = ref(0);
const slide = computed(() => slides[activeSlide.value]);
const visibleNotices = computed(() => props.routePath === '/' ? announcements.value.slice(0, 4) : announcements.value);
const canManage = computed(() => permitted(props.account, 'manage'));
const canReport = computed(() => permitted(props.account, 'report'));
const reportPath = computed(() => canReport.value ? '/issues/new' : pathFor('/login', { next: '/issues/new' }));

watch(() => [props.routePath, props.account?.id], async ([route, accountId], previous, onCleanup) => {
  let active = true;
  onCleanup(() => { active = false; });
  loading.value = true;
  error.value = '';
  article.value = null;
  const detail = route.startsWith('/notices/');
  if (route === '/') document.title = '首页 · 消防安全自查系统';
  if (!accountId) {
    announcements.value = [];
    loading.value = false;
    return;
  }
  try {
    const result = await api(detail ? '/notices/' + encodeURIComponent(route.slice('/notices/'.length)) : '/notices');
    if (!active) return;
    if (detail) article.value = result;
    else announcements.value = result;
  } catch (failure) {
    if (active) error.value = failure.message;
  } finally {
    if (active) loading.value = false;
  }
}, { immediate: true });
</script>

<template>
  <PageFrame v-if="article" :title="article.title">
    <template #crumbs>
      <nav class="breadcrumb" aria-label="当前位置">
        <a href="#/notices">通告</a><span aria-hidden="true">›</span><span>{{ article.title }}</span>
      </nav>
    </template>
    <template v-if="canManage" #actions><a class="button" :href="'#/manage/notices/' + article.id">编辑通告</a></template>
    <article class="panel stack notice-article">
      <time class="muted" :datetime="article.publishedAt">{{ noticeDate(article.publishedAt) }}</time>
      <div v-if="article.sample" class="photo notice-figure" :class="'photo--' + article.sample">
        <button type="button" aria-label="查看通告配图" @click="preview.show({ src: sampleUrl(article.sample), name: article.title })"></button>
      </div>
      <p class="copy notice-copy">{{ article.body }}</p>
      <button v-for="image in article.images" :key="image.id" type="button" class="notice-figure notice-figure--uploaded"
        :aria-label="'预览 ' + image.name" @click="preview.show({ src: image.url, name: image.name })">
        <img :src="image.url" :alt="image.name" loading="lazy">
      </button>
      <PhotoPreview ref="preview" />
      <div v-if="article.path" class="actions">
        <a v-if="article.path === '/issues/new'" class="button button--red" :href="'#' + reportPath">
          {{ canReport ? article.action : '切换到可上报的账号' }} <UiIcon name="arrow" />
        </a>
        <a v-else class="button button--navy" :href="'#' + article.path">{{ article.action }}</a>
      </div>
    </article>
  </PageFrame>

  <component :is="routePath === '/' ? 'div' : PageFrame" v-else-if="routePath === '/' || routePath === '/notices'"
    v-bind="routePath === '/' ? { class: 'home' } : { title: '通告' }">
    <template v-if="routePath === '/notices' && canManage" #actions><a class="button button--navy" href="#/manage/notices">通告管理</a></template>
    <section v-if="routePath === '/'" class="carousel" aria-label="巡查导航轮播">
      <div id="cover" class="cover">
        <div id="cover-photo" class="cover__photo photo" :class="'photo--' + slide.photo"></div>
        <div class="cover__band">
          <div class="cover__copy" aria-live="polite">
            <h1 id="cover-title">{{ slide.title }}</h1>
            <p id="cover-description">{{ slide.description }}</p>
          </div>
          <a id="cover-link" class="cover__link" :href="'#' + slide.path" :aria-label="'前往' + slide.name"><UiIcon name="arrow" /></a>
        </div>
      </div>
      <div class="cover__dots" aria-label="轮播切换">
        <button v-for="(item, index) in slides" :key="item.name" type="button" :aria-label="item.name"
          aria-controls="cover" :aria-pressed="index === activeSlide" @click="activeSlide = index"></button>
      </div>
    </section>
    <component v-if="account" :is="routePath === '/' ? 'section' : 'div'"
      v-bind="routePath === '/' ? { class: 'wrap notice-section', 'aria-labelledby': 'notices-title' } : {}">
      <div v-if="routePath === '/'" class="section-head">
        <h2 id="notices-title">通告</h2>
        <a class="section-link" href="#/notices">查看全部通告<span class="section-arrow"><UiIcon name="arrow" /></span></a>
      </div>
      <p v-if="loading" class="empty" role="status">正在加载通告…</p>
      <p v-else-if="error" class="notice notice--alert" role="alert">{{ error }}</p>
      <p v-else-if="!visibleNotices.length" class="empty">暂无已发布通告。</p>
      <div v-else class="news-grid">
        <article v-for="item in visibleNotices" :key="item.id" class="photo-card">
          <a class="photo-card__media photo" :class="item.sample && 'photo--' + item.sample" :href="'#/notices/' + item.id"
            :aria-label="'查看通告：' + item.title">
            <img v-if="!item.sample && item.images[0]" :src="item.images[0].url" alt="" loading="lazy">
            <span class="photo-card__bar"><time :datetime="item.publishedAt">{{ noticeDate(item.publishedAt) }}</time><span class="photo-card__arrow"><UiIcon name="arrow" /></span></span>
          </a>
          <h3>{{ item.title }}</h3><a class="text-link" :href="'#/notices/' + item.id">查看通告</a>
        </article>
      </div>
    </component>
    <section v-if="routePath === '/'" class="callout" aria-labelledby="callout-title">
      <div class="callout__photo photo photo--door"></div>
      <div class="callout__content">
        <h2 id="callout-title">发现隐患，及时上报</h2>
        <p>记录场所、点位和异常情况。已当场改正的隐患也可以上报，供后续复验。</p>
        <a class="button button--white" :href="'#' + reportPath">{{ canReport ? '打开隐患上报' : account ? '切换到可上报的账号' : '登录后上报隐患' }}<UiIcon name="arrow" /></a>
      </div>
    </section>
  </component>
  <PageFrame v-else-if="loading" title="通告"><p class="empty" role="status">正在加载通告…</p></PageFrame>
  <PageFrame v-else title="页面不可用">
    <div class="stack">
      <p class="notice notice--alert">{{ error || '通告不存在。' }}</p>
      <div><a class="button button--navy" href="#/notices">返回上一级</a></div>
    </div>
  </PageFrame>
</template>
