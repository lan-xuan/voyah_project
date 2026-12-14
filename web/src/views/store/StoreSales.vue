<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { currency, localDateTime, storePath, storeRequest, type Page, type StoreCustomer, type StoreItem, type StoreModel, type StoreProject } from '../../store/api'
import { useStoreTask } from '../../store/task'

const props = defineProps<{ storeId: number; owner: boolean }>()
const { busy, error, feedback, run } = useStoreTask()
const data = ref<Page<StoreModel['StoreSaleSummary']>>()
const query = ref({ code: '', from: '', until: '', customerType: '', actorId: '', page: 1 })
const selected = ref<StoreModel['StoreSaleDetail']>()
const editing = ref(false)
const editId = ref<number>()
const items = ref<StoreItem[]>([])
const projects = ref<StoreProject[]>([])
const customers = ref<StoreCustomer[]>([])
const staff = ref<StoreModel['StoreStaff'][]>([])
const customerSearch = ref('')
const catalogSearch = ref('')
const reason = ref('')
const returnCounts = ref<Record<number, number | string>>({})
const statuses: Record<string, string> = { DRAFT: '草稿', CONFIRMED: '已确认', REVERSED: '已冲销', CANCELLED: '已作废' }
const payments: Record<string, string> = { CASH: '现金', WECHAT: '微信', ALIPAY: '支付宝', CARD: '银行卡', OTHER: '其他', WALLET: '储值' }
type Input = StoreModel['StoreSaleInput']
type Line = StoreModel['StoreLineInput']
const form = ref<Input>(newForm())
const returnable = computed(() => {
  const result = new Map<number, { name: string; quantity: number }>()
  for (const line of selected.value?.lines || []) {
    if (line.kind !== 'SERVICE') result.set(line.referenceId, { name: line.name, quantity: (result.get(line.referenceId)?.quantity || 0) + line.quantity })
  }
  return result
})

function emptyLine(): Line { return { kind: 'SERVICE', referenceId: 0, quantity: 1, packageId: null } }
function newForm(): Input { return { customerId: null, plate: '', occurredAt: localDateTime(), payment: 'CASH', note: '', discountCents: 0, lines: [emptyLine()] } }

async function load() {
  data.value = await storeRequest(storePath(props.storeId, 'sales', query.value))
}

async function loadCatalog() {
  const [goods, services] = await Promise.all([
    storeRequest<Page<StoreItem>>(storePath(props.storeId, 'items', { search: catalogSearch.value.trim(), size: 100 })),
    storeRequest<Page<StoreProject>>(storePath(props.storeId, 'projects', { search: catalogSearch.value.trim(), size: 100 })),
  ])
  items.value = goods.items.filter((item) => item.enabled)
  projects.value = services.items.filter((project) => project.enabled)
}

async function lookupCustomer() {
  customers.value = (await storeRequest<Page<StoreCustomer>>(storePath(props.storeId, 'customers', { search: customerSearch.value.trim(), size: 100 })))
    .items.filter((row) => row.enabled)
}

function options(line: Line) { return line.kind === 'SERVICE' ? projects.value : items.value.filter((item) => item.kind === line.kind) }

function start(detail?: StoreModel['StoreSaleDetail']) {
  void run(async () => {
    const row = detail?.sale
    form.value = row ? { customerId: row.customerId, plate: row.plate, occurredAt: row.occurredAt, payment: row.payment,
      note: row.note, discountCents: row.discountCents, lines: detail.lines.map(({ kind, referenceId, quantity, packageId }) => ({ kind, referenceId, quantity, packageId })) } : newForm()
    editId.value = row?.id
    catalogSearch.value = ''
    await loadCatalog()
    editing.value = true
  })
}

function show(id: number) {
  return run(async () => {
    selected.value = await storeRequest(storePath(props.storeId, `sales/${id}`))
    reason.value = ''
    returnCounts.value = {}
    editing.value = false
  })
}

function save() {
  return run(async () => {
    const body = { ...form.value, customerId: form.value.customerId || null,
      lines: form.value.lines.map((row) => ({ ...row, packageId: row.packageId || null })) }
    selected.value = await storeRequest(storePath(props.storeId, editId.value ? `sales/${editId.value}` : 'sales'), editId.value ? 'PUT' : 'POST', body)
    editing.value = false
    await load()
  }, '草稿已保存，尚未扣库存')
}

function apply(action: 'confirm' | 'reverse' | 'cancel') {
  return run(async () => {
    const id = selected.value?.sale.id
    if (!id) return
    const body = action === 'reverse' ? { reason: reason.value, returns: [...returnable.value.keys()]
      .map((itemId) => ({ itemId, quantity: Number(returnCounts.value[itemId] || 0) }))
      .filter((row) => row.quantity > 0) } : undefined
    await storeRequest(storePath(props.storeId, `sales/${id}/${action}`), 'POST', body)
    selected.value = await storeRequest(storePath(props.storeId, `sales/${id}`))
    await load()
  }, { confirm: '已确认消费，库存和会员权益已更新', reverse: '已冲销，原单仍可查看', cancel: '已作废草稿' }[action])
}

onMounted(() => void run(async () => {
  await load()
  if (props.owner) staff.value = await storeRequest(storePath(props.storeId, 'staff'))
}))
</script>

<template>
  <div class="store-area">
    <section class="store-panel">
      <h2>消费记录</h2>
      <p v-if="error" class="notice error" role="alert">{{ error }}</p>
      <p v-if="feedback" class="notice" role="status">{{ feedback }}</p>
      <form class="store-form" @submit.prevent="query.page = 1; run(load)">
        <label>单号<input v-model.trim="query.code"></label>
        <label>起始日期<input v-model="query.from" type="date"></label>
        <label>结束日期<input v-model="query.until" type="date"></label>
        <label>客户类型<select v-model="query.customerType"><option value="">全部</option><option value="MEMBER">会员</option><option value="GUEST">散客</option></select></label>
        <label v-if="owner">经办人<select v-model="query.actorId"><option value="">全部</option><option v-for="row in staff" :key="row.id" :value="String(row.userId)">{{ row.displayName }}</option></select></label>
        <button :disabled="busy">查询</button><button type="button" :disabled="busy" @click="start()">录入消费</button>
      </form>
      <div class="store-scroll">
        <table><thead><tr><th>单号</th><th>消费时间</th><th>客户</th><th>经办人</th><th>实收</th><th>状态</th><th>操作</th></tr></thead>
          <tbody><tr v-for="row in data?.items || []" :key="row.id"><td>{{ row.code }}</td><td>{{ row.occurredAt.replace('T', ' ') }}</td>
            <td>{{ row.customerName || '散客' }}</td><td>{{ row.operatorName }}</td><td>{{ currency(row.totalCents) }}</td>
            <td>{{ statuses[row.status] }} · {{ row.source === 'EXCEL' ? '历史导入' : '手工' }}</td><td><button :disabled="busy" @click="show(row.id)">详情</button></td></tr></tbody>
        </table>
      </div>
      <p v-if="!busy && !data?.items.length">没有匹配的消费记录。</p>
      <div class="store-actions"><button :disabled="busy || query.page <= 1" @click="query.page--; run(load)">上一页</button><span>第 {{ query.page }} 页</span>
        <button :disabled="busy || !data || data.total <= query.page * data.size" @click="query.page++; run(load)">下一页</button></div>
    </section>
    <form v-if="editing" class="store-panel store-form" @submit.prevent="save">
      <h3>{{ editId ? '修改草稿' : '录入消费' }}</h3>
      <label>会员查询（编号或手机号）<input v-model.trim="customerSearch"></label>
      <button type="button" :disabled="busy" @click="run(lookupCustomer)">查会员</button>
      <label>客户<select v-model="form.customerId"><option :value="null">散客</option>
        <option v-if="form.customerId && !customers.some((row) => row.id === form.customerId)" :value="form.customerId">原会员 #{{ form.customerId }}</option>
        <option v-for="row in customers" :key="row.id" :value="row.id">{{ row.code }} · {{ row.name }}</option>
      </select></label>
      <label>车牌（可选）<input v-model.trim="form.plate" maxlength="20"></label>
      <label>消费时间<input v-model="form.occurredAt" type="datetime-local" required></label>
      <label>收款方式<select v-model="form.payment"><option v-for="(label, value) in payments" :key="value" :value="value">{{ label }}</option></select></label>
      <label v-if="owner">优惠（分）<input v-model.number="form.discountCents" type="number" min="0" max="100000000" required></label>
      <label>备注<input v-model.trim="form.note" maxlength="250"></label>
      <fieldset class="store-lines">
        <legend>消费明细</legend>
        <div><label>查项目或物料<input v-model.trim="catalogSearch"></label><button type="button" :disabled="busy" @click="run(loadCatalog)">筛选选项</button></div>
        <div v-for="(line, index) in form.lines" :key="index">
          <label>类型<select v-model="line.kind" @change="line.referenceId = 0; line.packageId = null"><option value="SERVICE">服务</option><option value="GOODS">商品</option><option value="MATERIAL">领用耗材</option></select></label>
          <label>项目或物料<select v-model.number="line.referenceId" required>
            <option :value="0" disabled>请选择</option>
            <option v-if="line.referenceId && !options(line).some((row) => row.id === line.referenceId)" :value="line.referenceId">已选 #{{ line.referenceId }}</option>
            <option v-for="row in options(line)" :key="row.id" :value="row.id">{{ row.name }} · {{ currency(row.priceCents) }}</option>
          </select></label>
          <label>数量<input v-model.number="line.quantity" type="number" min="0.001" step="0.001" required></label>
          <label v-if="line.kind === 'SERVICE' && form.customerId">套餐 ID（可选）<input v-model.number="line.packageId" type="number" min="1"></label>
          <button type="button" :disabled="form.lines.length <= 1 || busy" @click="form.lines.splice(index, 1)">删除明细</button>
        </div>
        <div><button type="button" :disabled="busy || form.lines.length >= 100" @click="form.lines.push(emptyLine())">加一行</button></div>
      </fieldset>
      <button :disabled="busy || form.lines.some((line) => !line.referenceId)">保存草稿</button>
      <button type="button" :disabled="busy" @click="editing = false">关闭表单</button>
    </form>
    <section v-if="selected && !editing" class="store-panel">
      <h3>{{ statuses[selected.sale.status] }}订单 · {{ selected.sale.code }}</h3>
      <p>应收 {{ currency(selected.sale.totalCents) }} · 优惠 {{ currency(selected.sale.discountCents) }} · {{ payments[selected.sale.payment] }}</p>
      <p v-if="selected.sale.reversalReason">冲销原因：{{ selected.sale.reversalReason }}</p>
      <div class="store-scroll"><table><thead><tr><th>名称</th><th>数量</th><th>单价</th><th>金额</th></tr></thead>
        <tbody><tr v-for="line in selected.lines" :key="line.id"><td>{{ line.name }}</td><td>{{ line.quantity }} {{ line.unit }}</td><td>{{ currency(line.priceCents) }}</td><td>{{ currency(line.amountCents) }}</td></tr></tbody></table></div>
      <div v-if="selected.sale.status === 'DRAFT'" class="store-actions"><button :disabled="busy" @click="start(selected)">编辑草稿</button>
        <button :disabled="busy" @click="apply('confirm')">确认消费并扣库存</button><button :disabled="busy" @click="apply('cancel')">作废草稿</button></div>
      <form v-else-if="selected.sale.status === 'CONFIRMED' && owner" class="store-form" @submit.prevent="apply('reverse')">
        <p>冲销不自动回库，只有实际退回的物料才填写退回量。</p>
        <label>冲销原因<input v-model.trim="reason" maxlength="250" required></label>
        <template v-if="selected.sale.source === 'MANUAL'">
          <label v-for="[itemId, item] in returnable" :key="itemId">退回 {{ item.name }}<input v-model.number="returnCounts[itemId]" type="number" min="0" :max="item.quantity" step="0.001"></label>
        </template>
        <button :disabled="busy">确认冲销</button>
      </form>
    </section>
  </div>
</template>
