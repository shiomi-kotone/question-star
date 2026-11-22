<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import BrandMark from '@/components/BrandMark.vue'
import StatePill from '@/components/StatePill.vue'
import ThemeToggle from '@/components/ThemeToggle.vue'
import AccountMenu from '@/auth/AccountMenu.vue'
import type { ApiError } from '@/api/http'
import { visibleNav } from '@/router/navigation'
import { useEditorStore } from '@/stores/editor'
import { usePackStore } from '@/stores/packs'
import { useSurveyStore } from '@/stores/survey'

const route = useRoute()
const store = useSurveyStore()
const editor = useEditorStore()
const packs = usePackStore()
const failure = ref('')

/** 编辑器里刚改的类型还没回到问卷详情，所以优先看编辑器里同一份问卷的草稿。 */
const kind = computed(() => {
  const id = String(route.params.surveyId)
  if (editor.surveyId === id && editor.definition) return editor.definition.meta.kind
  return store.current?.kind
})
// 场景包没取到之前只显示通用页面，取到后补上包的专用页面。
const nav = computed(() => visibleNav(packs.packs ? packs.pagesOf(kind.value) : []))

const wide = computed(() => route.meta.wide === true)

/**
 * 内容滚到顶栏下面时，顶栏出现阴影。
 * 两种情况：整页滚动（多数页面），或者紧贴顶栏的内部滚动区在滚（编辑器的画布和两侧面板）。
 */
const topbar = ref<HTMLElement | null>(null)
const lifted = ref(false)
const scrolledInside = new Set<Element>()

function updateLifted() {
  for (const element of scrolledInside) if (!element.isConnected || element.scrollTop <= 0) scrolledInside.delete(element)
  lifted.value = window.scrollY > 0 || scrolledInside.size > 0
}

function onScroll(event: Event) {
  const target = event.target
  if (target instanceof Element && topbar.value && !topbar.value.contains(target)) {
    // 只管顶边贴着顶栏的滚动区，页面中间的表格、文本框滚动不算。
    const touching = target.getBoundingClientRect().top <= topbar.value.getBoundingClientRect().bottom + 1
    if (touching && target.scrollTop > 0) scrolledInside.add(target)
    else scrolledInside.delete(target)
  }
  updateLifted()
}

onMounted(() => {
  void packs.ensure()
  // scroll 事件不冒泡，在捕获阶段才能同时收到整页和内部滚动区的滚动。
  window.addEventListener('scroll', onScroll, { capture: true, passive: true })
  updateLifted()
})

onBeforeUnmount(() => window.removeEventListener('scroll', onScroll, { capture: true }))

watch(
  () => route.fullPath,
  async () => {
    scrolledInside.clear()
    await nextTick()
    updateLifted()
  },
)

watch(
  () => route.params.surveyId,
  async (id) => {
    if (!id) return
    failure.value = ''
    try {
      await store.open(String(id))
    } catch (cause) {
      failure.value = (cause as ApiError).message
    }
  },
  { immediate: true },
)
</script>

<template>
  <div class="layout">
    <div ref="topbar" class="topbar" :class="{ 'is-lifted': lifted }" data-print="hide">
      <header class="header">
        <div class="identity">
          <RouterLink to="/app" class="back" aria-label="返回工作台">
            <BrandMark :size="24" />
          </RouterLink>
          <span class="title">{{ store.current?.title ?? '问卷' }}</span>
          <StatePill v-if="store.current" :state="store.current.state" />
        </div>
        <div id="survey-header-actions" class="actions" />
        <AccountMenu compact class="account" />
      </header>
      <nav class="tabs sans" aria-label="问卷导航">
        <RouterLink
          v-for="item in nav"
          :key="item.name"
          :to="{ name: item.name, params: route.params }"
          active-class="is-active"
        >
          {{ item.label }}
        </RouterLink>
        <!-- 不常用，放在导航行末尾，不和各页面传送到标题栏的按钮抢位置。 -->
        <ThemeToggle class="tabs-toggle" />
      </nav>
    </div>
    <p v-if="failure" class="failure sans" role="alert">{{ failure }}</p>
    <main :class="wide ? 'wide' : 'content'">
      <RouterView v-if="store.current" />
    </main>
  </div>
</template>

<style scoped>
.layout {
  display: flex;
  flex-direction: column;
  min-height: 100vh;
}

/* 标题栏和导航一起吸在顶部，盖在页面内容和编辑器的面板之上。 */
.topbar {
  position: sticky;
  top: 0;
  z-index: var(--z-sticky);
  flex: none;
  background: var(--bg);
  transition: box-shadow var(--dur) var(--ease-out);
}

.topbar.is-lifted {
  box-shadow: var(--elev-3);
}

.header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  min-height: 56px;
  padding: var(--space-2) var(--space-6);
  border-bottom: 1px solid var(--line);
}

.identity {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  min-width: 0;
}

.back {
  display: flex;
  flex: none;
}

.title {
  overflow: hidden;
  font-weight: 500;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.tabs-toggle {
  align-self: center;
  margin-left: auto;
}

.actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  /* 页面按钮和账号菜单靠右放在一起。 */
  margin-left: auto;
}

.account {
  flex: none;
}

.tabs {
  display: flex;
  flex: none;
  gap: 2px;
  height: 42px;
  padding: 0 var(--space-4);
  overflow-x: auto;
  border-bottom: 1px solid var(--line);
  font-size: var(--text-label);
  font-weight: 500;
  /* 窄屏时横向滚动。滚动条会盖住活动项的下划线，隐藏它；右边被截断的标签已经说明可以滑动。 */
  scrollbar-width: none;
}

.tabs::-webkit-scrollbar {
  display: none;
}

.tabs a {
  display: flex;
  flex: none;
  align-items: center;
  padding: 0 var(--space-3);
  color: var(--ink-muted);
  border-bottom: 2px solid transparent;
  transition:
    border-color var(--dur) var(--ease-out),
    color var(--dur-fast) var(--ease-out);
}

.tabs a:hover {
  color: var(--ink);
}

.tabs a.is-active {
  color: var(--ink);
  border-bottom-color: var(--clay);
}

.failure {
  padding: var(--space-3) var(--space-6);
  color: var(--danger);
}

.content {
  width: 100%;
  max-width: var(--content-max);
  margin: 0 auto;
  padding: var(--space-8);
}

.wide {
  display: flex;
  flex: 1;
  min-height: 0;
  flex-direction: column;
}
</style>
