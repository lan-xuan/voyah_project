<script setup lang="ts">
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError, errorMessage } from '../api/client'
import { useSession } from '../session'

const route = useRoute()
const router = useRouter()
const session = useSession()
const username = ref('')
const password = ref('')
const busy = ref(false)
const error = ref('')

async function submit() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    await session.login(username.value.trim(), password.value)
    const next = route.query.next
    const safe = typeof next === 'string' && next.startsWith('/') && !next.startsWith('//') && !next.includes('\\')
    await router.replace(safe ? next : '/')
  } catch (failure) {
    error.value = failure instanceof ApiError && failure.status === 401 ? '登录失败，请检查账号、密码和账号状态。' : errorMessage(failure)
  } finally {
    password.value = ''
    busy.value = false
  }
}
</script>

<template>
  <main class="login-shell">
    <section class="login-banner" aria-label="LAN 管理后台">
      <div class="brand"><span class="brand-mark">L</span><span>LAN <small>ADMIN</small></span></div>
      <div class="login-heading"><p class="eyebrow">ADMINISTRATION CENTER</p><h1>LAN 管理后台</h1>
        <p>在一个工作区管理账号、角色与页面权限。</p>
      </div>
    </section>
    <section class="login-form panel">
      <p class="eyebrow">ACCOUNT ACCESS</p><h2>登录工作区</h2><p class="muted">使用已分配的账号和密码继续。</p>
      <form class="stack" @submit.prevent="submit">
        <label>账号<input v-model="username" name="username" autocomplete="username" placeholder="请输入账号" required maxlength="32" /></label>
        <label>密码<input v-model="password" name="password" autocomplete="current-password" type="password" placeholder="请输入密码" required maxlength="72" /></label>
        <p v-if="error || session.issue" class="notice error" role="alert">{{ error || session.issue }}</p>
        <button class="primary" type="submit" :disabled="busy">{{ busy ? '正在登录…' : '登录' }}</button>
      </form>
    </section>
  </main>
</template>
