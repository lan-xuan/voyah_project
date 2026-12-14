import { createPinia } from 'pinia'
import { createApp } from 'vue'
import { createRouter, createWebHistory } from 'vue-router'
import App from './App.vue'
import { pages, type PageKey } from './pages'
import { useSession } from './session'
import './style.css'

const pinia = createPinia()
const session = useSession(pinia)

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'login', component: () => import('./views/LoginView.vue'), meta: { title: '登录' } },
    {
      path: '/', component: () => import('./views/AdminLayout.vue'), children: [
        { path: '', name: 'home', component: () => import('./views/OverviewView.vue'), meta: { title: '首页' } },
        { path: pages.dashboard.to, component: () => import('./views/OverviewView.vue'), meta: { page: 'dashboard' } },
        { path: pages.account.to, component: () => import('./views/AccountView.vue'), meta: { page: 'account' } },
        { path: pages.users.to, component: () => import('./views/UsersView.vue'), meta: { page: 'users' } },
        { path: pages.roles.to, component: () => import('./views/RolesView.vue'), meta: { page: 'roles' } },
        { path: pages.menus.to, component: () => import('./views/MenusView.vue'), meta: { page: 'menus' } },
        { path: 'store/:storeId?/:section?', name: 'store', component: () => import('./views/store/StoreWorkspace.vue'), meta: { title: '门店工作台' } },
        { path: ':pathMatch(.*)*', redirect: { name: 'home' } },
      ],
    },
  ],
})

router.beforeEach(async (to) => {
  await session.refresh()
  if (to.name === 'login') return session.account ? { name: 'home' } : true
  if (!session.account) return { name: 'login', query: { next: to.fullPath } }
  const page = to.meta.page as PageKey | undefined
  if (page && !session.account.menus.some((entry) => entry.pageKey === page)) {
    return { name: 'home', query: { denied: '1' } }
  }
})

router.afterEach((to) => {
  const page = to.meta.page as PageKey | undefined
  document.title = `${page ? pages[page].label : to.meta.title || '首页'} · LAN 管理后台`
})

window.addEventListener('lan-session-expired', () => {
  session.account = null
  void router.replace({ name: 'login', query: { next: router.currentRoute.value.fullPath } })
})

createApp(App).use(pinia).use(router).mount('#app')
