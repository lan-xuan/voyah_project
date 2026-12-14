<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { currency, storePath, storeRequest, type Page, type StoreCustomer, type StoreItem, type StoreModel, type StoreProject } from '../../store/api'
import { useStoreTask } from '../../store/task'

const props = defineProps<{ storeId: number; owner: boolean; section: 'items' | 'projects' | 'customers' }>()
type Entry = StoreItem | StoreProject | StoreCustomer
const { busy, error, feedback, run } = useStoreTask()
const data = ref<Page<Entry>>()
const search = ref('')
const page = ref(1)
const editing = ref<number | null>()
const form = ref(newForm())
const selected = ref<StoreCustomer>()
const ledger = ref<StoreModel['StoreBenefit'][]>([])
const packages = ref<StoreModel['StorePackage'][]>([])
const projects = ref<StoreProject[]>([])
const benefit = ref({ kind: 'WALLET', delta: 0, reason: '' })
const bundle = ref({ projectId: 0, uses: 1, reason: '' })
const title = computed(() => ({ items: '物品与材料', projects: '服务项目', customers: '会员档案' })[props.section])

function newForm() {
  return { code: '', name: '', kind: 'GOODS', unit: '', priceCents: 0, memberPriceCents: null as number | string | null,
    commissionBps: 0, phone: '', enabled: true }
}

function load() {
  return storeRequest<Page<Entry>>(storePath(props.storeId, props.section, { search: search.value.trim(), page: page.value }))
    .then((result) => { data.value = result })
}

function start(row?: Entry) {
  selected.value = undefined
  editing.value = row?.id ?? null
  form.value = { ...newForm(), ...row, phone: row && 'phone' in row ? (row.phone || '') : '' }
}

function save() {
  return run(async () => {
    const value = form.value
    const common = { code: value.code, name: value.name, enabled: value.enabled }
    const body = props.section === 'items' ? { ...common, kind: value.kind, unit: value.unit, priceCents: value.priceCents }
      : props.section === 'projects' ? { ...common, priceCents: value.priceCents,
        memberPriceCents: value.memberPriceCents === '' ? null : value.memberPriceCents, commissionBps: value.commissionBps }
        : { ...common, phone: value.phone || null }
    const id = editing.value
    await storeRequest(storePath(props.storeId, `${props.section}${id ? `/${id}` : ''}`), id ? 'PUT' : 'POST', body)
    editing.value = undefined
    await load()
  }, '已保存')
}

async function loadBenefits(customer: StoreCustomer) {
  const [logs, plans, offers] = await Promise.all([
    storeRequest<Page<StoreModel['StoreBenefit']>>(storePath(props.storeId, `customers/${customer.id}/benefits`)),
    storeRequest<Page<StoreModel['StorePackage']>>(storePath(props.storeId, `customers/${customer.id}/packages`)),
    storeRequest<Page<StoreProject>>(storePath(props.storeId, 'projects', { size: 100 })),
  ])
  selected.value = customer
  ledger.value = logs.items
  packages.value = plans.items
  projects.value = offers.items
}

function saveBenefit(isPackage: boolean) {
  return run(async () => {
    if (!selected.value) return
    const id = selected.value.id
    await storeRequest(storePath(props.storeId, `customers/${id}/${isPackage ? 'packages' : 'benefits'}`), 'POST', isPackage ? bundle.value : benefit.value)
    benefit.value = { kind: 'WALLET', delta: 0, reason: '' }
    bundle.value = { projectId: 0, uses: 1, reason: '' }
    const refreshed = await storeRequest<Page<StoreCustomer>>(storePath(props.storeId, 'customers', { search: selected.value.code }))
    await loadBenefits(refreshed.items.find((row) => row.id === id) ?? selected.value)
    await load()
  }, '已登记会员权益')
}

onMounted(() => void run(load))
</script>

<template>
  <div class="store-area">
    <section class="store-panel">
      <h2>{{ title }}</h2>
      <p v-if="error" class="notice error" role="alert">{{ error }}</p>
      <p v-if="feedback" class="notice" role="status">{{ feedback }}</p>
      <form class="store-form" @submit.prevent="page = 1; run(load)">
        <label>{{ section === 'customers' && !owner ? '会员编号或完整手机号' : '名称或编码' }}<input v-model="search"></label>
        <button :disabled="busy">查询</button>
        <button v-if="owner || section === 'customers'" type="button" :disabled="busy" @click="start()">新增</button>
      </form>
      <div class="store-scroll">
        <table>
          <thead><tr><th>编码</th><th>名称</th><th>信息</th><th>状态</th><th v-if="owner">操作</th></tr></thead>
          <tbody><tr v-for="row in data?.items || []" :key="row.id">
            <td>{{ row.code }}</td><td>{{ row.name }}</td>
            <td v-if="'kind' in row">{{ row.kind === 'GOODS' ? '商品' : '耗材' }} / {{ row.unit }} · {{ currency(row.priceCents) }}</td>
            <td v-else-if="'priceCents' in row">{{ currency(row.priceCents) }} / 会员价 {{ currency(row.memberPriceCents) }}</td>
            <td v-else>{{ row.phone || '—' }}<span v-if="owner"> · 储值 {{ currency(row.walletCents) }} · 积分 {{ row.points }}</span></td>
            <td>{{ row.enabled ? '启用' : '停用' }}</td>
            <td v-if="owner"><div class="store-actions">
              <button type="button" :disabled="busy" @click="start(row)">编辑</button>
              <button v-if="'walletCents' in row" type="button" :disabled="busy" @click="editing = undefined; run(() => loadBenefits(row))">会员权益</button>
            </div></td>
          </tr></tbody>
        </table>
      </div>
      <p v-if="!busy && !data?.items.length">{{ section === 'customers' && !owner ? '请按会员编号或完整手机号查询。' : '没有匹配记录。' }}</p>
      <div class="store-actions">
        <button :disabled="busy || page <= 1" @click="page--; run(load)">上一页</button>
        <span>第 {{ page }} 页 · {{ data?.total || 0 }} 条</span>
        <button :disabled="busy || !data || page * data.size >= data.total" @click="page++; run(load)">下一页</button>
      </div>
    </section>
    <form v-if="editing !== undefined" class="store-panel store-form" @submit.prevent="save">
      <h3>{{ editing ? '编辑' : '新增' }}{{ title }}</h3>
      <label>编码<input v-model.trim="form.code" pattern="[a-zA-Z0-9][a-zA-Z0-9._\-]{0,31}" required></label>
      <label>名称<input v-model.trim="form.name" maxlength="100" required></label>
      <template v-if="section === 'items'">
        <label>类型<select v-model="form.kind"><option value="GOODS">商品</option><option value="MATERIAL">耗材</option></select></label>
        <label>单位<input v-model.trim="form.unit" maxlength="16" required></label>
      </template>
      <label v-if="section !== 'customers'">参考售价（分）<input v-model.number="form.priceCents" type="number" min="0" max="100000000" required></label>
      <template v-if="section === 'projects'">
        <label>会员价（分，可选）<input v-model.number="form.memberPriceCents" type="number" min="0" max="100000000"></label>
        <label>提成（万分比，如 500 = 5%）<input v-model.number="form.commissionBps" type="number" min="0" max="10000" required></label>
      </template>
      <label v-if="section === 'customers'">联系方式<input v-model.trim="form.phone" type="tel" maxlength="32"></label>
      <label v-if="owner">启用<input v-model="form.enabled" type="checkbox"></label>
      <button :disabled="busy">保存</button><button type="button" :disabled="busy" @click="editing = undefined">取消</button>
    </form>
    <section v-if="selected" class="store-panel">
      <h3>{{ selected.name }} · 会员权益</h3>
      <p>储值 {{ currency(selected.walletCents) }} · 积分 {{ selected.points }}</p>
      <form class="store-form" @submit.prevent="saveBenefit(false)">
        <label>权益<select v-model="benefit.kind"><option value="WALLET">储值（分）</option><option value="POINTS">积分</option></select></label>
        <label>变化量（正数增加，负数扣减）<input v-model.number="benefit.delta" type="number" required></label>
        <label>原因<input v-model.trim="benefit.reason" maxlength="250" required></label><button :disabled="busy">登记调整</button>
      </form>
      <form class="store-form" @submit.prevent="saveBenefit(true)">
        <label>套餐对应项目<select v-model.number="bundle.projectId" required>
          <option disabled :value="0">请选择项目</option><option v-for="project in projects.filter((row) => row.enabled)" :key="project.id" :value="project.id">{{ project.name }}</option>
        </select></label>
        <label>次数<input v-model.number="bundle.uses" type="number" min="1" max="1000" required></label>
        <label>原因<input v-model.trim="bundle.reason" maxlength="250" required></label><button :disabled="busy || !bundle.projectId">登记套餐</button>
      </form>
      <div class="store-scroll">
        <table><thead><tr><th>套餐 ID</th><th>项目</th><th>剩余 / 总次数</th></tr></thead>
          <tbody><tr v-for="row in packages" :key="row.id"><td>{{ row.id }}</td><td>{{ projects.find((project) => project.id === row.projectId)?.name || `#${row.projectId}` }}</td><td>{{ row.remainingUses }} / {{ row.purchasedUses }}</td></tr></tbody>
        </table>
        <table><thead><tr><th>记录时间</th><th>权益</th><th>变化</th><th>原因</th></tr></thead>
          <tbody><tr v-for="row in ledger" :key="row.id"><td>{{ row.recordedAt }}</td><td>{{ row.kind }}</td><td>{{ row.kind === 'WALLET' ? currency(row.delta) : row.delta }}</td><td>{{ row.reason }}</td></tr></tbody>
        </table>
      </div>
    </section>
  </div>
</template>
