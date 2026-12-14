import type { Models } from './api/client'

export type PageKey = NonNullable<Models['PageKey']>

export const pages = {
  dashboard: { to: '/dashboard', label: '工作台', icon: '◈' },
  account: { to: '/account', label: '我的账号', icon: '◎' },
  users: { to: '/admin/users', label: '用户管理', icon: '♙' },
  roles: { to: '/admin/roles', label: '角色管理', icon: '◇' },
  menus: { to: '/admin/menus', label: '页面与菜单', icon: '▤' },
} satisfies Record<PageKey, { to: string; label: string; icon: string }>

const labels: Record<string, string> = {
  Dashboard: '工作台',
  'My account': '我的账号',
  Administration: '系统管理',
  Users: '用户管理',
  Roles: '角色管理',
  Menus: '页面与菜单',
  Administrator: '管理员',
  'Standard user': '普通用户',
}

export function displayLabel(label: string): string {
  return Object.hasOwn(labels, label) ? labels[label] : label
}

export function sections(menus: Models['Menu'][]) {
  return menus.filter((entry) => entry.parentId === null).map((entry) => ({
    ...entry,
    children: menus.filter((child) => child.parentId === entry.id),
  }))
}
