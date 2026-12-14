<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { currency, localDateTime, storePath, storeRequest, type Page, type StoreItem, type StoreModel } from '../../store/api'
import { useStoreTask } from '../../store/task'

const props = defineProps<{ storeId: number; owner: boolean; section: string }>()
const { busy, error, feedback, run } = useStoreTask()
const staff = ref<StoreModel['StoreStaff'][]>([])
const staffForm = ref({ username: '', displayName: '', password: '' })
const stock = ref<Page<StoreModel['StoreStock']>>()
const movements = ref<Page<StoreModel['StoreMovement']>>()
const audit = ref<Page<StoreModel['StoreAudit']>>()
const items = ref<StoreItem[]>([])
const movementFilter = ref({ itemId: '', action: '', from: '', until: '' })
const stockActions: Record<string, string> = { OPENING: '期初', RECEIPT: '入库', ADJUSTMENT: '盘点调整', SALE: '消费出库', RETURN: '冲销退库' }
const stockForm = ref(stockInput())
const templates: Record<StoreModel['StoreTemplate'], string> = { ITEM: '物品与材料', PROJECT: '服务项目', CUSTOMER: '会员', OPENING: '期初库存', HISTORY: '历史消费' }
const template = ref<StoreModel['StoreTemplate']>('ITEM')
const file = ref<File>()
const batches = ref<StoreModel['StoreImport'][]>([])
const preview = ref<StoreModel['StoreImport']>()
const day = ref(localDateTime().slice(0, 10))
const report = ref<StoreModel['StoreDailyReport']>()
const page = ref(1)
const movementPage = ref(1)

function stockInput() { return { itemId: 0, action: 'RECEIPT', quantity: 0, reason: '', requestId: crypto.randomUUID() } }
function itemName(id: number) { return items.value.find((item) => item.id === id)?.name || `物料 #${id}` }
function url(path: string) { return storePath(props.storeId, path) }

async function loadMovements() {
  movements.value = await storeRequest(storePath(props.storeId, 'inventory/movements', { ...movementFilter.value, page: movementPage.value }))
}

async function load() {
  if (props.section === 'staff') staff.value = await storeRequest(url('staff'))
  if (props.section === 'inventory') {
    stock.value = await storeRequest(storePath(props.storeId, 'inventory', { page: page.value }))
    items.value = (await storeRequest<Page<StoreItem>>(storePath(props.storeId, 'items', { size: 100 }))).items
    if (props.owner) await loadMovements()
  }
  if (props.section === 'imports') batches.value = await storeRequest(url('imports'))
  if (props.section === 'report') report.value = await storeRequest(storePath(props.storeId, 'reports/daily', { day: day.value }))
  if (props.section === 'audit') audit.value = await storeRequest(storePath(props.storeId, 'audit', { page: page.value }))
}

function createStaff() {
  return run(async () => {
    await storeRequest(url('staff'), 'POST', staffForm.value)
    staffForm.value = { username: '', displayName: '', password: '' }
    await load()
  }, '员工账号已开通')
}

function setStaff(row: StoreModel['StoreStaff']) {
  return run(async () => {
    await storeRequest(url(`staff/${row.id}`), 'PUT', { enabled: !row.enabled })
    await load()
  }, '门店成员状态已更新')
}

function adjustStock() {
  return run(async () => {
    await storeRequest(url('inventory/movements'), 'POST', stockForm.value)
    stockForm.value = stockInput()
    await load()
  }, '库存变动已登记')
}

function upload() {
  return run(async () => {
    if (!file.value) return
    const body = new FormData()
    body.append('template', template.value)
    body.append('file', file.value)
    preview.value = await storeRequest(url('imports'), 'POST', body)
    await load()
  })
}

function viewBatch(id: number) { return run(async () => { preview.value = await storeRequest(url(`imports/${id}`)) }) }
function confirmImport() {
  return run(async () => {
    if (!preview.value) return
    preview.value = await storeRequest(url(`imports/${preview.value.id}/confirm`), 'POST')
    await load()
  })
}

function fileSelected(event: Event) {
  file.value = (event.currentTarget as HTMLInputElement).files?.[0]
  preview.value = undefined
}

onMounted(() => void run(load))
</script>

<template>
  <div class="store-area">
    <p v-if="error" class="notice error" role="alert">{{ error }}</p>
    <p v-if="feedback" class="notice" role="status">{{ feedback }}</p>
    <section v-if="section === 'inventory'" class="store-panel">
      <h2>库存余额</h2>
      <div class="store-scroll"><table><thead><tr><th>物料 ID</th><th>物料</th><th>库存数量</th></tr></thead>
        <tbody><tr v-for="row in stock?.items || []" :key="row.id"><td>{{ row.itemId }}</td><td>{{ itemName(row.itemId) }}</td><td>{{ row.quantity }}</td></tr></tbody></table></div>
      <div class="store-actions"><button :disabled="busy || page <= 1" @click="page--; run(load)">上一页</button><span>第 {{ page }} 页</span>
        <button :disabled="busy || !stock || stock.total <= page * stock.size" @click="page++; run(load)">下一页</button></div>
      <form v-if="owner" class="store-form" @submit.prevent="adjustStock">
        <h3>录入库存变动</h3>
        <label>物料 ID<input v-model.number="stockForm.itemId" type="number" min="1" required></label>
        <label>类型<select v-model="stockForm.action"><option value="OPENING">期初</option><option value="RECEIPT">入库</option><option value="ADJUSTMENT">盘点调整</option></select></label>
        <label>{{ stockForm.action === 'ADJUSTMENT' ? '盘点后实际数量' : '数量' }}<input v-model.number="stockForm.quantity" type="number" min="0" step="0.001" required></label>
        <label>原因<input v-model.trim="stockForm.reason" maxlength="250" required></label>
        <button :disabled="busy">登记库存变动</button>
      </form>
    </section>
    <section v-if="section === 'inventory' && owner" class="store-panel">
      <h2>库存流水</h2>
      <form class="store-form" @submit.prevent="movementPage = 1; run(loadMovements)">
        <label>物料 ID<input v-model="movementFilter.itemId" type="number" min="1"></label>
        <label>类型<select v-model="movementFilter.action"><option value="">全部</option><option v-for="(label, key) in stockActions" :key="key" :value="key">{{ label }}</option></select></label>
        <label>开始日期<input v-model="movementFilter.from" type="date"></label><label>结束日期<input v-model="movementFilter.until" type="date"></label>
        <button :disabled="busy">筛选</button>
      </form>
      <div class="store-scroll"><table><thead><tr><th>物料</th><th>动作</th><th>前</th><th>变动</th><th>后</th><th>来源</th><th>原因</th></tr></thead>
        <tbody><tr v-for="row in movements?.items || []" :key="row.id"><td>{{ itemName(row.itemId) }}</td><td>{{ stockActions[row.action] }}</td><td>{{ row.priorQuantity }}</td>
          <td>{{ row.delta }}</td><td>{{ row.afterQuantity }}</td><td>{{ row.source }} {{ row.sourceRef }}</td><td>{{ row.reason }}</td></tr></tbody></table></div>
      <div class="store-actions"><button :disabled="busy || movementPage <= 1" @click="movementPage--; run(loadMovements)">上一页</button><span>第 {{ movementPage }} 页</span>
        <button :disabled="busy || !movements || movements.total <= movementPage * movements.size" @click="movementPage++; run(loadMovements)">下一页</button></div>
    </section>
    <section v-if="section === 'staff'" class="store-panel">
      <h2>本店员工</h2>
      <form class="store-form" @submit.prevent="createStaff">
        <label>账号<input v-model.trim="staffForm.username" autocomplete="off" pattern="[a-z0-9][a-z0-9._\-]{2,31}" required></label>
        <label>显示名称<input v-model.trim="staffForm.displayName" maxlength="80" required></label>
        <label>初始密码<input v-model="staffForm.password" type="password" autocomplete="new-password" minlength="12" maxlength="72" required></label>
        <button :disabled="busy">开通员工</button>
      </form>
      <div class="store-scroll"><table><thead><tr><th>账号</th><th>名称</th><th>门店角色</th><th>状态</th><th>操作</th></tr></thead>
        <tbody><tr v-for="row in staff" :key="row.id"><td>{{ row.username }}</td><td>{{ row.displayName }}</td><td>{{ row.role === 'OWNER' ? '老板' : '员工' }}</td>
          <td>{{ row.enabled ? '启用' : '停用' }}</td><td><button v-if="row.role === 'STAFF'" :disabled="busy" @click="setStaff(row)">{{ row.enabled ? '停用' : '启用' }}</button></td></tr></tbody></table></div>
    </section>
    <section v-if="section === 'imports'" class="store-panel">
      <h2>Excel 导入</h2>
      <p>先下载模板。历史消费只补记录，不修改当前库存或会员权益。</p>
      <form class="store-form" @submit.prevent="upload">
        <label>模板类型<select v-model="template" @change="preview = undefined"><option v-for="(label, key) in templates" :key="key" :value="key">{{ label }}</option></select></label>
        <a :href="url(`imports/templates/${template}`)" download>下载模板</a>
        <label>选择 .xlsx<input type="file" accept=".xlsx" required @change="fileSelected"></label>
        <button :disabled="busy || !file">上传并校验</button>
      </form>
      <section v-if="preview" class="store-panel">
        <h3>批次 #{{ preview.id }}：{{ templates[preview.template] }}</h3>
        <p>{{ preview.state === 'CONFIRMED' ? '已确认入库' : `有效 ${preview.validRows} / ${preview.rows} 行` }}</p>
        <ul v-if="preview.errors.length"><li v-for="(failure, index) in preview.errors" :key="index">第 {{ failure.row }} 行 · {{ failure.field }}：{{ failure.detail }}</li></ul>
        <button v-if="preview.state === 'PREVIEW'" :disabled="busy || !!preview.errors.length" @click="confirmImport">确认导入</button>
      </section>
      <h3>最近批次</h3>
      <div class="store-scroll"><table><thead><tr><th>编号</th><th>类型</th><th>行数</th><th>状态</th><th>操作</th></tr></thead>
        <tbody><tr v-for="row in batches" :key="row.id"><td>{{ row.id }}</td><td>{{ templates[row.template] }}</td><td>{{ row.rows }}</td>
          <td>{{ row.state === 'CONFIRMED' ? '已确认' : '待确认' }}</td><td><button :disabled="busy" @click="viewBatch(row.id)">查看</button></td></tr></tbody></table></div>
    </section>
    <section v-if="section === 'report'" class="store-panel">
      <h2>营业日报与员工提成</h2>
      <form class="store-form" @submit.prevent="run(load)"><label>营业日期<input v-model="day" type="date" required></label><button :disabled="busy">查询</button></form>
      <p v-if="report">单数 {{ report.summary.orders }} · 消费 {{ currency(report.summary.revenueCents) }} · 冲销 {{ currency(report.summary.reversedCents) }} · 净额 {{ currency(report.summary.revenueCents - report.summary.reversedCents) }}</p>
      <div v-if="report" class="store-scroll"><table><thead><tr><th>经办人</th><th>提成净额</th></tr></thead>
        <tbody><tr v-for="row in report.commissions" :key="row.userId"><td>{{ row.name }}</td><td>{{ currency(row.commissionCents) }}</td></tr></tbody></table></div>
    </section>
    <section v-if="section === 'audit'" class="store-panel">
      <h2>门店审计</h2>
      <div class="store-scroll"><table><thead><tr><th>时间</th><th>经办人 ID</th><th>动作</th><th>目标</th><th>原因</th></tr></thead>
        <tbody><tr v-for="row in audit?.items || []" :key="row.id"><td>{{ row.recordedAt }}</td><td>{{ row.actorId }}</td><td>{{ row.action }}</td><td>{{ row.target }}</td><td>{{ row.reason }}</td></tr></tbody></table></div>
      <div class="store-actions"><button :disabled="busy || page <= 1" @click="page--; run(load)">上一页</button><span>第 {{ page }} 页</span>
        <button :disabled="busy || !audit || audit.total <= page * audit.size" @click="page++; run(load)">下一页</button></div>
    </section>
  </div>
</template>
