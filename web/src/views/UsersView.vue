<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAdminTask } from '../admin-task'
import { api, unwrap, type Models } from '../api/client'
import { displayLabel } from '../pages'
import { useSession } from '../session'

const session = useSession()
const router = useRouter()
const { busy, error, status, run } = useAdminTask()
const rows = ref<Models['UserPage']>({ items: [], total: 0, page: 1, pageSize: 20 })
const roles = ref<Models['Role'][]>([])
const query = ref('')
const appliedQuery = ref('')
const editing = ref<Models['User'] | null>()
const editor = ref<HTMLElement>()
const draft = ref({ username: '', displayName: '', password: '', enabled: true, roleIds: [] as number[] })
const fixedAdministrator = computed(() => !!editing.value && (editing.value.protectedAccount || editing.value.id === session.account?.id))
const lastPage = computed(() => Math.max(1, Math.ceil(rows.value.total / rows.value.pageSize)))

async function load(page: number, search = appliedQuery.value) {
  rows.value = unwrap(await api.GET('/api/admin/users', { params: { query: { page, pageSize: 20, query: search } } }))
  appliedQuery.value = search
}

onMounted(() => run(async () => {
  await Promise.all([load(1), api.GET('/api/admin/roles').then((result) => { roles.value = unwrap(result) })])
}))

async function edit(user: Models['User'] | null) {
  editing.value = user
  draft.value = {
    username: user?.username ?? '', displayName: user?.displayName ?? '', password: '', enabled: user?.enabled ?? true,
    roleIds: user ? [...user.roleIds] : roles.value.filter((role) => role.code === 'USER').map((role) => role.id),
  }
  await nextTick()
  editor.value?.focus()
}

function save() {
  void run(async () => {
    const user = editing.value
    const { username, password, ...fields } = draft.value
    if (user) {
      unwrap(await api.PUT('/api/admin/users/{id}', {
        params: { path: { id: user.id } }, body: { ...fields, ...(password ? { password } : {}) },
      }))
    } else {
      unwrap(await api.POST('/api/admin/users', { body: { ...fields, username, password } }))
    }
    editing.value = undefined
    draft.value.password = ''
    if (user?.id === session.account?.id && password) {
      session.account = null
      await router.replace('/login')
    } else {
      await load(rows.value.page)
    }
  }, '用户已保存。')
}
</script>

<template>
  <header class="page-heading"><div><p class="eyebrow">USER MANAGEMENT</p><h1>用户管理</h1>
    <p class="muted">创建账号、分配角色、启停用账号或重置密码。</p></div>
    <button class="primary" type="button" :disabled="busy || !roles.length" @click="edit(null)">＋ 新建用户</button>
  </header>
  <p v-if="error" class="notice error" role="alert">{{ error }}</p>
  <p v-if="status" class="notice success" role="status">{{ status }}</p>
  <section v-if="editing !== undefined" ref="editor" class="panel editor" tabindex="-1" aria-label="用户编辑">
    <h2>{{ editing ? '编辑用户' : '新建用户' }}</h2>
    <form class="stack" @submit.prevent="save">
      <div class="form-grid">
        <label>账号<input v-model.trim="draft.username" :disabled="!!editing" pattern="[a-z0-9][a-z0-9.\x5f\x2d]{2,31}" title="3–32 位小写字母、数字、点、下划线或连字符" required maxlength="32" /></label>
        <label>显示名称<input v-model.trim="draft.displayName" required maxlength="80" /></label>
        <label>{{ editing ? '重置密码（留空则不更改）' : '初始密码' }}
          <input v-model="draft.password" type="password" autocomplete="new-password" :required="!editing" minlength="12" maxlength="72" />
        </label>
        <label class="check option"><input v-model="draft.enabled" type="checkbox" :disabled="fixedAdministrator" /> 启用账号</label>
      </div>
      <fieldset><legend>角色</legend><div class="checks">
        <label v-for="role in roles" :key="role.id" class="check"><input v-model="draft.roleIds" type="checkbox" :value="role.id"
          :disabled="fixedAdministrator && role.code === 'ADMIN'" /> {{ displayLabel(role.name) }}</label>
      </div></fieldset>
      <div class="actions"><button class="primary" type="submit" :disabled="busy || !draft.roleIds.length">保存</button>
        <button type="button" :disabled="busy" @click="editing = undefined; draft.password = ''">取消</button></div>
    </form>
  </section>
  <section class="panel">
    <form class="toolbar" @submit.prevent="run(() => load(1, query.trim()))">
      <label class="sr-only" for="user-query">搜索用户</label><input id="user-query" v-model="query" placeholder="搜索账号或显示名称" maxlength="80" />
      <button type="submit" :disabled="busy">搜索</button>
    </form>
    <div class="table-scroll">
      <table><thead><tr><th>ID</th><th>账号</th><th>显示名称</th><th>角色</th><th>状态</th><th>操作</th></tr></thead>
        <tbody>
          <tr v-for="user in rows.items" :key="user.id"><td>{{ user.id }}</td><td class="identity-cell">{{ user.username }}</td>
            <td>{{ displayLabel(user.displayName) }}</td><td>{{ roles.filter((role) => user.roleIds.includes(role.id)).map((role) => displayLabel(role.name)).join('、') || '—' }}</td>
            <td><span class="badge" :class="user.enabled ? 'positive' : ''">{{ user.enabled ? '已启用' : '已停用' }}</span></td>
            <td><button class="text-button" type="button" :disabled="busy || !roles.length" @click="edit(user)">编辑</button></td>
          </tr>
          <tr v-if="!rows.items.length"><td colspan="5" class="empty">{{ busy ? '加载中…' : '没有匹配的用户' }}</td></tr>
        </tbody>
      </table>
    </div>
    <footer class="table-footer"><span>共 {{ rows.total }} 条 · 第 {{ rows.page }} / {{ lastPage }} 页</span>
      <div class="actions"><button type="button" :disabled="busy || rows.page <= 1" @click="run(() => load(rows.page - 1))">上一页</button>
        <button type="button" :disabled="busy || rows.page >= lastPage" @click="run(() => load(rows.page + 1))">下一页</button></div></footer>
  </section>
</template>
