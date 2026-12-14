<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { displayLabel, pages } from '../pages'
import { useSession } from '../session'

const session = useSession()
const route = useRoute()
const shortcuts = computed(() => session.account?.menus.filter((entry) => entry.pageKey && entry.pageKey !== route.meta.page) ?? [])
</script>

<template>
  <p v-if="route.query.denied === '1'" class="notice error" role="alert">当前账号没有访问该页面的权限。</p>
  <section class="overview-hero">
    <p class="eyebrow">LAN WORKSPACE</p>
    <h1>{{ route.meta.page === 'dashboard' ? '工作台' : `你好，${displayLabel(session.account?.displayName || '')}` }}</h1>
    <p>从已授权的页面开始工作。</p>
  </section>
  <section class="shortcuts" aria-label="快捷入口">
    <template v-for="entry in shortcuts" :key="entry.id">
      <RouterLink v-if="entry.pageKey" :to="pages[entry.pageKey].to" class="shortcut panel">
        <span class="shortcut-icon" aria-hidden="true">{{ pages[entry.pageKey].icon }}</span>
        <strong>{{ displayLabel(entry.label) }}</strong><span aria-hidden="true">↗</span>
      </RouterLink>
    </template>
    <p v-if="!shortcuts.length" class="muted">暂无可访问的其他页面。需要更多权限时，请联系管理员。</p>
  </section>
</template>
