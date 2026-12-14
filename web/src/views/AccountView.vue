<script setup lang="ts">
import { useSession } from '../session'
import { displayLabel } from '../pages'

const session = useSession()
</script>

<template>
  <header class="page-heading"><div><p class="eyebrow">PROFILE</p><h1>我的账号</h1><p class="muted">查看当前登录身份。</p></div></header>
  <dl v-if="session.account" class="panel details">
    <div><dt>登录账号</dt><dd>{{ session.account.username }}</dd></div>
    <div><dt>显示名称</dt><dd>{{ displayLabel(session.account.displayName) }}</dd></div>
    <div><dt>账号权限</dt><dd>{{ session.account.administrator ? '管理员' : '普通成员' }}</dd></div>
  </dl>
</template>
