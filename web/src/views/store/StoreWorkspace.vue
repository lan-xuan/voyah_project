<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { api, unwrap, type Models } from '../../api/client'
import { useSession } from '../../session'
import { useStoreTask } from '../../store/task'
import StoreCatalog from './StoreCatalog.vue'
import StoreOperations from './StoreOperations.vue'
import StoreSales from './StoreSales.vue'
import './store.css'

const session = useSession()
const route = useRoute()
const { busy, error, feedback, run } = useStoreTask()
const stores = ref<Models['StoreMembership'][]>([])
const form = ref({ name: '', ownerUserId: 0 })
const opened = ref<Models['StoreMembership']>()
const platformAdmin = computed(() => session.account?.administrator === true)
const active = computed(() => stores.value.find((store) => store.id === Number(route.params.storeId)))
const section = computed(() => String(route.params.section || 'sales'))
const owner = computed(() => active.value?.role === 'OWNER')
const sections = computed(() => [
  ['sales', '消费与开单'], ['items', '物品与材料'], ['projects', '服务项目'], ['customers', '会员'], ['inventory', '库存'],
  ...(owner.value ? [['imports', 'Excel 导入'], ['staff', '员工'], ['report', '日报与提成'], ['audit', '审计']] : []),
])

async function load() {
  stores.value = unwrap(await api.GET('/api/stores'))
}

function openStore() {
  return run(async () => {
    opened.value = unwrap(await api.POST('/api/admin/stores', { body: form.value }))
    form.value = { name: '', ownerUserId: 0 }
    await load()
  }, '已开通门店并绑定老板')
}

onMounted(() => void run(load))
</script>

<template>
  <section class="store-area">
    <h1>{{ active?.name || '门店工作台' }}</h1>
    <p v-if="error" class="notice error" role="alert">{{ error }}</p>
    <p v-if="feedback" class="notice" role="status">{{ feedback }} · {{ opened?.name }}（#{{ opened?.id }}）</p>
    <div v-if="stores.length" class="store-tabs" aria-label="我的门店">
      <RouterLink v-for="store in stores" :key="store.id" :to="{ name: 'store', params: { storeId: store.id, section: 'sales' } }">
        {{ store.name }} · {{ store.role === 'OWNER' ? '老板' : '员工' }}
      </RouterLink>
    </div>
    <p v-else-if="!busy">当前账号没有门店业务权限。如需使用，请联系平台运维或门店老板。</p>
    <form v-if="platformAdmin && !active" class="store-panel store-form" @submit.prevent="openStore">
      <h2>开通门店</h2>
      <p>先在「用户管理」为老板创建普通账号，再填写其账号 ID。平台管理员默认不能查看门店业务。</p>
      <label>门店名称<input v-model.trim="form.name" maxlength="100" required></label>
      <label>老板账号 ID<input v-model.number="form.ownerUserId" type="number" min="1" required></label>
      <button :disabled="busy">开通并绑定</button>
    </form>
    <template v-if="active">
      <nav class="store-tabs" aria-label="门店功能">
        <RouterLink v-for="[key, label] in sections" :key="key" :to="{ name: 'store', params: { storeId: active.id, section: key } }">{{ label }}</RouterLink>
      </nav>
      <template v-if="sections.some(([key]) => key === section)">
        <StoreSales v-if="section === 'sales'" :key="active.id" :store-id="active.id" :owner="owner" />
        <StoreCatalog v-else-if="section === 'items' || section === 'projects' || section === 'customers'"
          :key="`${active.id}-${section}`" :store-id="active.id" :owner="owner" :section="section" />
        <StoreOperations v-else :key="`${active.id}-${section}`" :store-id="active.id" :owner="owner" :section="section" />
      </template>
      <p v-else class="notice error">当前账号没有此功能权限。</p>
    </template>
  </section>
</template>
