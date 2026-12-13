<template>
  <el-container class="layout">
    <el-aside :width="asideWidth" class="aside">
      <div class="brand" :class="{ 'brand-collapsed': collapsed }">
        <div class="brand-logo">
          <el-icon><Connection /></el-icon>
        </div>
        <div v-if="!collapsed" class="brand-text">
          <div class="brand-title">商品一致性中心</div>
          <div class="brand-sub">Dedupe Console</div>
        </div>
      </div>

      <el-menu
        :default-active="activeMenu"
        :collapse="collapsed"
        :collapse-transition="false"
        router
        class="menu"
      >
        <el-menu-item index="/">
          <el-icon><HomeFilled /></el-icon>
          <template #title>管理首页</template>
        </el-menu-item>
        <el-menu-item index="/products">
          <el-icon><Goods /></el-icon>
          <template #title>商品管理</template>
        </el-menu-item>
        <el-menu-item index="/review">
          <el-icon><Aim /></el-icon>
          <template #title>比对审核</template>
        </el-menu-item>
        <el-menu-item index="/merge-records">
          <el-icon><Tickets /></el-icon>
          <template #title>合并记录</template>
        </el-menu-item>
      </el-menu>

      <div v-if="!collapsed" class="aside-footer">
        <span class="footer-dot" />
        开发环境 · mock 识别
      </div>
    </el-aside>

    <el-container class="layout-body">
      <el-header height="60px" class="header">
        <div class="header-left">
          <span class="header-title">{{ pageTitle }}</span>
        </div>
        <div class="header-right">
          <el-tag size="small" effect="plain" class="role-tag">
            {{ auth.user?.roleLabel ?? '未登录' }}
          </el-tag>
          <el-dropdown trigger="click" @command="handleCommand">
            <span class="user-trigger">
              <el-avatar :size="28" class="user-avatar">{{ avatarText }}</el-avatar>
              <span class="user-name">{{ auth.user?.displayName ?? '未知用户' }}</span>
              <el-icon class="user-caret"><CaretBottom /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>{{ auth.user?.username ?? '-' }}</el-dropdown-item>
                <el-dropdown-item command="logout" divided>
                  <el-icon><SwitchButton /></el-icon>
                  退出登录
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <el-main class="main">
        <div class="main-inner">
          <router-view />
        </div>
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/store/auth'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const collapsed = ref(false)
let mediaQuery: MediaQueryList | undefined

const activeMenu = computed(() => (route.path === '/' ? '/' : route.path))
const pageTitle = computed(() => (route.meta.title as string | undefined) ?? '重复商品识别')
const asideWidth = computed(() => (collapsed.value ? '64px' : '232px'))
const avatarText = computed(() => (auth.user?.displayName ?? '用').slice(0, 1))

function syncCollapsed(event: MediaQueryListEvent | MediaQueryList) {
  collapsed.value = event.matches
}

function handleCommand(command: string) {
  if (command === 'logout') {
    logout()
  }
}

function logout() {
  auth.logout()
  router.push('/login')
}

onMounted(() => {
  mediaQuery = window.matchMedia('(max-width: 900px)')
  syncCollapsed(mediaQuery)
  mediaQuery.addEventListener('change', syncCollapsed)
})

onUnmounted(() => {
  mediaQuery?.removeEventListener('change', syncCollapsed)
})
</script>

<style scoped>
.layout {
  height: 100vh;
  background: var(--app-bg);
}

.aside {
  background: linear-gradient(180deg, #101828 0%, #1d2939 100%);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  transition: width 0.2s ease;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 18px 16px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
}

.brand-collapsed {
  justify-content: center;
  padding: 18px 0;
}

.brand-logo {
  width: 34px;
  height: 34px;
  flex: none;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-size: 18px;
  background: linear-gradient(135deg, #1f6feb 0%, #5a95f0 100%);
  box-shadow: 0 6px 16px -8px rgba(31, 111, 235, 0.9);
}

.brand-text {
  min-width: 0;
}

.brand-title {
  color: #fff;
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 0.2px;
  white-space: nowrap;
}

.brand-sub {
  margin-top: 2px;
  color: #8b97ab;
  font-size: 11px;
  letter-spacing: 0.6px;
  white-space: nowrap;
}

.menu {
  border-right: none;
  background: transparent;
  flex: 1;
  padding: 12px 8px;
  overflow-y: auto;
  overflow-x: hidden;
}

.menu :deep(.el-menu-item) {
  height: 42px;
  line-height: 42px;
  margin-bottom: 4px;
  border-radius: 8px;
  color: #a9b4c6;
  position: relative;
}

.menu :deep(.el-menu-item:hover) {
  background: rgba(255, 255, 255, 0.06);
  color: #fff;
}

.menu :deep(.el-menu-item.is-active) {
  color: #fff;
  background: rgba(31, 111, 235, 0.24);
}

.menu :deep(.el-menu-item.is-active::before) {
  content: '';
  position: absolute;
  left: 0;
  top: 10px;
  bottom: 10px;
  width: 3px;
  border-radius: 0 3px 3px 0;
  background: #5a95f0;
}

.aside-footer {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 14px 18px;
  color: #8b97ab;
  font-size: 12px;
  border-top: 1px solid rgba(255, 255, 255, 0.06);
  white-space: nowrap;
}

.footer-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #f79009;
  flex: none;
}

.layout-body {
  min-width: 0;
}

.header {
  background: #fff;
  border-bottom: 1px solid var(--app-border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 24px;
}

.header-left {
  min-width: 0;
}

.header-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--app-text);
}

.header-right {
  display: flex;
  align-items: center;
  gap: 14px;
}

.role-tag {
  border-radius: 999px;
  color: var(--app-text-secondary);
}

.user-trigger {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 4px 8px;
  border-radius: 999px;
  cursor: pointer;
  outline: none;
  transition: background 0.15s ease;
}

.user-trigger:hover {
  background: #f2f5fa;
}

.user-avatar {
  background: linear-gradient(135deg, #1f6feb, #5a95f0);
  color: #fff;
  font-size: 13px;
  flex: none;
}

.user-name {
  font-size: 13px;
  color: var(--app-text-secondary);
  max-width: 160px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.user-caret {
  color: var(--app-text-muted);
  font-size: 12px;
}

.main {
  padding: 24px;
  background: var(--app-bg);
  overflow-y: auto;
}

.main-inner {
  max-width: 1400px;
  margin: 0 auto;
}

@media (max-width: 900px) {
  .header {
    padding: 0 16px;
  }

  .main {
    padding: 16px;
  }

  .user-name {
    display: none;
  }
}
</style>
