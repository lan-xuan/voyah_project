<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useAdminTask } from '../admin-task'
import { api, unwrap, type Models } from '../api/client'
import { displayLabel, pages, sections } from '../pages'
import { useSession } from '../session'

const session = useSession()
const { busy, error, status, run } = useAdminTask()
const menus = ref<Models['Menu'][]>([])
const ordered = computed(() => sections(menus.value).flatMap((entry) => [entry, ...entry.children]))
const folders = computed(() => menus.value.filter((entry) => !entry.systemEntry && entry.pageKey === null && entry.id !== editing.value?.id))
const editing = ref<Models['Menu'] | null>()
const editor = ref<HTMLElement>()
const draft = ref<Models['MenuEdit']>({ parentId: null, label: '', pageKey: null, sortOrder: 10, enabled: true })

watch(() => draft.value.pageKey, (pageKey) => { if (!pageKey) draft.value.parentId = null })

async function load() {
  menus.value = unwrap(await api.GET('/api/admin/menus'))
}

onMounted(() => run(load))

async function edit(entry: Models['Menu'] | null) {
  editing.value = entry
  draft.value = { parentId: entry?.parentId ?? null, label: entry?.label ?? '', pageKey: entry?.pageKey ?? null,
    sortOrder: entry?.sortOrder ?? 10, enabled: entry?.enabled ?? true }
  await nextTick()
  editor.value?.focus()
}

function save() {
  void run(async () => {
    if (editing.value) {
      unwrap(await api.PUT('/api/admin/menus/{id}', { params: { path: { id: editing.value.id } }, body: draft.value }))
    } else {
      unwrap(await api.POST('/api/admin/menus', { body: draft.value }))
    }
    editing.value = undefined
    await Promise.all([load(), session.refresh()])
  }, '菜单已保存。')
}

function remove(entry: Models['Menu']) {
  if (!window.confirm(`确定删除菜单「${displayLabel(entry.label)}」？`)) return
  void run(async () => {
    unwrap(await api.DELETE('/api/admin/menus/{id}', { params: { path: { id: entry.id } } }))
    if (editing.value?.id === entry.id) editing.value = undefined
    await Promise.all([load(), session.refresh()])
  }, '菜单已删除。')
}
</script>

<template>
  <header class="page-heading"><div><p class="eyebrow">PAGE &amp; MENU MANAGEMENT</p><h1>页面与菜单</h1>
    <p class="muted">组织两级导航并关联已有页面。页面的角色授权在「角色管理」中设置。</p></div>
    <button class="primary" type="button" :disabled="busy" @click="edit(null)">＋ 新建菜单</button>
  </header>
  <p v-if="error" class="notice error" role="alert">{{ error }}</p>
  <p v-if="status" class="notice success" role="status">{{ status }}</p>
  <section v-if="editing !== undefined" ref="editor" class="panel editor" tabindex="-1" aria-label="菜单编辑">
    <h2>{{ editing ? '编辑菜单' : '新建菜单' }}</h2>
    <p v-if="editing?.systemEntry" class="muted">系统菜单只允许修改名称和顺序。</p>
    <form class="stack" @submit.prevent="save">
      <div class="form-grid">
        <label>菜单名称<input v-model.trim="draft.label" required maxlength="80" /></label>
        <label>排序（从小到大）<input v-model.number="draft.sortOrder" type="number" required min="0" max="9999" /></label>
        <label>关联页面<select v-model="draft.pageKey" :disabled="editing?.systemEntry">
          <option :value="null">不关联页面（文件夹）</option><option value="dashboard">工作台</option><option value="account">我的账号</option>
          <option v-if="editing?.systemEntry && editing.pageKey" :value="editing.pageKey">{{ pages[editing.pageKey].label }}</option>
        </select></label>
        <label>父级菜单<select v-model="draft.parentId" :disabled="!draft.pageKey || editing?.systemEntry">
          <option :value="null">顶级菜单</option>
          <option v-for="folder in folders" :key="folder.id" :value="folder.id">{{ displayLabel(folder.label) }}</option>
          <option v-if="editing?.systemEntry && editing.parentId !== null" :value="editing.parentId">系统管理</option>
        </select></label>
        <label class="check"><input v-model="draft.enabled" type="checkbox" :disabled="editing?.systemEntry" /> 启用菜单</label>
      </div>
      <div class="actions"><button class="primary" type="submit" :disabled="busy">保存</button>
        <button type="button" :disabled="busy" @click="editing = undefined">取消</button></div>
    </form>
  </section>
  <section class="panel table-scroll">
    <table><thead><tr><th>菜单名称</th><th>关联页面</th><th>排序</th><th>状态</th><th>操作</th></tr></thead><tbody>
      <tr v-for="entry in ordered" :key="entry.id">
        <td :class="{ 'child-cell': entry.parentId !== null }"><span v-if="entry.parentId !== null" aria-hidden="true">↳ </span>{{ displayLabel(entry.label) }}
          <span v-if="entry.systemEntry" class="badge">系统</span></td>
        <td>{{ entry.pageKey ? pages[entry.pageKey].label : '文件夹' }}</td><td>{{ entry.sortOrder }}</td>
        <td><span class="badge" :class="entry.enabled ? 'positive' : ''">{{ entry.enabled ? '已启用' : '已停用' }}</span></td>
        <td><div class="actions"><button class="text-button" type="button" :disabled="busy" @click="edit(entry)">编辑</button>
          <button v-if="!entry.systemEntry" class="text-button danger" type="button" :disabled="busy" @click="remove(entry)">删除</button></div></td>
      </tr>
      <tr v-if="!ordered.length"><td colspan="5" class="empty">{{ busy ? '加载中…' : '暂无菜单' }}</td></tr>
    </tbody></table>
  </section>
</template>
