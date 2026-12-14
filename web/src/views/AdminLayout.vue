<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { errorMessage } from '../api/client'
import { displayLabel, pages, sections, type PageKey } from '../pages'
import { useSession } from '../session'

const router = useRouter()
const route = useRoute()
const session = useSession()
const navigation = computed(() => sections(session.account?.menus ?? []))
const title = computed(() => route.meta.page ? pages[route.meta.page as PageKey].label : route.meta.title || '首页')
const busy = ref(false)
const error = ref('')

async function logout() {
  busy.value = true
  error.value = ''
  try {
    await session.logout()
    await router.replace('/login')
  } catch (failure) {
    error.value = errorMessage(failure)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div v-if="session.account" class="app-shell">
    <a class="skip-link" href="#main-content">跳到主要内容</a>
    <aside class="sidebar">
      <RouterLink to="/" class="brand"><span class="brand-mark">L</span><span>LAN <small>ADMIN</small></span></RouterLink>
      <nav aria-label="后台导航">
        <p class="nav-caption">工作区</p>
        <RouterLink to="/" class="nav-link"><span aria-hidden="true">⌂</span> 首页</RouterLink>
        <RouterLink to="/store" class="nav-link"><span aria-hidden="true">◈</span> 门店工作台</RouterLink>
        <template v-for="entry in navigation" :key="entry.id">
          <RouterLink v-if="entry.pageKey" class="nav-link" :to="pages[entry.pageKey].to">
            <span aria-hidden="true">{{ pages[entry.pageKey].icon }}</span> {{ displayLabel(entry.label) }}
          </RouterLink>
          <template v-else>
            <p class="nav-caption">{{ displayLabel(entry.label) }}</p>
            <template v-for="child in entry.children" :key="child.id">
              <RouterLink v-if="child.pageKey" class="nav-link" :to="pages[child.pageKey].to">
                <span aria-hidden="true">{{ pages[child.pageKey].icon }}</span> {{ displayLabel(child.label) }}
              </RouterLink>
            </template>
          </template>
        </template>
      </nav>
    </aside>
    <div class="app-main">
      <header class="topbar">
        <span class="breadcrumb">工作区 <span aria-hidden="true">/</span> {{ title }}</span>
        <div class="identity"><span>{{ displayLabel(session.account.displayName) }}</span>
          <button type="button" :disabled="busy" @click="logout">退出登录</button></div>
      </header>
      <main id="main-content" class="content" tabindex="-1">
        <p v-if="error" class="notice error" role="alert">{{ error }}</p>
        <RouterView />
      </main>
    </div>
  </div>
</template>
