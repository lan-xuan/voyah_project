<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { useAdminTask } from '../admin-task'
import { api, unwrap, type Models } from '../api/client'
import { displayLabel } from '../pages'
import { useSession } from '../session'

const session = useSession()
const { busy, error, status, run } = useAdminTask()
const roles = ref<Models['Role'][]>([])
const menus = ref<Models['Menu'][]>([])
const assignable = computed(() => menus.value.filter((entry) => !entry.systemEntry && entry.pageKey !== null))
const editing = ref<Models['Role'] | null>()
const editor = ref<HTMLElement>()
const draft = ref({ code: '', name: '', menuIds: [] as number[] })

async function load() {
  const [roleResult, menuResult] = await Promise.all([api.GET('/api/admin/roles'), api.GET('/api/admin/menus')])
  roles.value = unwrap(roleResult)
  menus.value = unwrap(menuResult)
}

onMounted(() => run(load))

async function edit(role: Models['Role'] | null) {
  editing.value = role
  draft.value = { code: role?.code ?? '', name: role?.name ?? '', menuIds: [...(role?.menuIds ?? [])] }
  await nextTick()
  editor.value?.focus()
}

function save() {
  void run(async () => {
    const { code, ...body } = draft.value
    if (editing.value) {
      unwrap(await api.PUT('/api/admin/roles/{id}', { params: { path: { id: editing.value.id } }, body }))
    } else {
      unwrap(await api.POST('/api/admin/roles', { body: { ...body, code } }))
    }
    editing.value = undefined
    await Promise.all([load(), session.refresh()])
  }, '角色已保存。')
}

function remove(role: Models['Role']) {
  if (!window.confirm(`确定删除角色「${displayLabel(role.name)}」？`)) return
  void run(async () => {
    unwrap(await api.DELETE('/api/admin/roles/{id}', { params: { path: { id: role.id } } }))
    if (editing.value?.id === role.id) editing.value = undefined
    await load()
  }, '角色已删除。')
}
</script>

<template>
  <header class="page-heading"><div><p class="eyebrow">ROLE MANAGEMENT</p><h1>角色管理</h1>
    <p class="muted">通过角色为用户分配可访问的页面。系统管理只对管理员开放。</p></div>
    <button class="primary" type="button" :disabled="busy" @click="edit(null)">＋ 新建角色</button>
  </header>
  <p v-if="error" class="notice error" role="alert">{{ error }}</p>
  <p v-if="status" class="notice success" role="status">{{ status }}</p>
  <section v-if="editing !== undefined" ref="editor" class="panel editor" tabindex="-1" aria-label="角色编辑">
    <h2>{{ editing ? '编辑角色' : '新建角色' }}</h2>
    <form class="stack" @submit.prevent="save">
      <div class="form-grid">
        <label>角色代码<input v-model.trim="draft.code" :disabled="!!editing" required pattern="[A-Z][A-Z0-9_]{1,31}" title="2–32 位大写英文字母、数字或下划线" maxlength="32" /></label>
        <label>角色名称<input v-model.trim="draft.name" required maxlength="80" /></label>
      </div>
      <fieldset><legend>页面授权</legend>
        <p v-if="editing?.code === 'ADMIN'" class="muted">管理员自动拥有所有启用页面和系统接口权限。</p>
        <div v-else class="checks">
          <label v-for="entry in assignable" :key="entry.id" class="check">
            <input v-model="draft.menuIds" type="checkbox" :value="entry.id" /> {{ displayLabel(entry.label) }}{{ entry.enabled ? '' : '（已停用）' }}
          </label>
          <span v-if="!assignable.length" class="muted">没有可分配的页面。</span>
        </div>
      </fieldset>
      <div class="actions"><button class="primary" type="submit" :disabled="busy">保存</button>
        <button type="button" :disabled="busy" @click="editing = undefined">取消</button></div>
    </form>
  </section>
  <section class="panel table-scroll">
    <table><thead><tr><th>名称</th><th>角色代码</th><th>页面权限</th><th>操作</th></tr></thead><tbody>
      <tr v-for="role in roles" :key="role.id"><td>{{ displayLabel(role.name) }} <span v-if="role.builtIn" class="badge">内置</span></td>
        <td class="identity-cell">{{ role.code }}</td>
        <td>{{ role.code === 'ADMIN' ? '所有启用页面' : assignable.filter((entry) => role.menuIds.includes(entry.id)).map((entry) => displayLabel(entry.label)).join('、') || '未授权' }}</td>
        <td><div class="actions"><button type="button" class="text-button" :disabled="busy" @click="edit(role)">编辑</button>
          <button v-if="!role.builtIn" type="button" class="text-button danger" :disabled="busy" @click="remove(role)">删除</button></div></td>
      </tr>
      <tr v-if="!roles.length"><td colspan="4" class="empty">{{ busy ? '加载中…' : '暂无角色' }}</td></tr>
    </tbody></table>
  </section>
</template>
