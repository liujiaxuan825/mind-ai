<template>
  <div class="shell">
    <!-- 背景氛围：柔和极光，避免后台系统的纯灰底 -->
    <div class="ambient" aria-hidden="true">
      <span class="orb orb-a"></span>
      <span class="orb orb-b"></span>
      <span class="orb orb-c"></span>
      <span class="grain"></span>
    </div>

    <!-- 左侧悬浮导航（不是传统后台侧边栏） -->
    <aside class="rail" :class="{ 'rail-open': mobileNavOpen }">
      <button class="brand" @click="goHome">
        <span class="brand-mark">
          <el-icon><Cpu /></el-icon>
        </span>
        <span class="brand-copy">
          <strong>Mind <em>AI</em></strong>
          <small>knowledge studio</small>
        </span>
        <span class="brand-beta">beta</span>
      </button>

      <div class="rail-scroll">
        <section v-if="workspaceMenus.length" class="rail-section">
          <p class="rail-label">Workspace</p>
          <button
            v-for="menu in workspaceMenus"
            :key="menu.id"
            class="rail-item"
            :class="{ active: activeMenu === menu.path }"
            @click="goMenu(menu)"
          >
            <span class="rail-icon">
              <el-icon v-if="iconFor(menu)"><component :is="iconFor(menu)" /></el-icon>
              <span v-else class="rail-dot"></span>
            </span>
            <span class="rail-name">{{ menu.name }}</span>
            <span class="rail-glow"></span>
          </button>
        </section>

        <section v-if="adminMenus.length" class="rail-section">
          <p class="rail-label">Manage</p>
          <button
            v-for="menu in adminMenus"
            :key="menu.id"
            class="rail-item"
            :class="{ active: activeMenu === menu.path }"
            @click="goMenu(menu)"
          >
            <span class="rail-icon">
              <el-icon v-if="iconFor(menu)"><component :is="iconFor(menu)" /></el-icon>
              <span v-else class="rail-dot"></span>
            </span>
            <span class="rail-name">{{ menu.name }}</span>
            <span class="rail-glow"></span>
          </button>
        </section>

        <div class="rail-quick">
          <p class="quick-title">Quick find</p>
          <button class="quick-cmd" @click="openPalette">
            <span>跳转到任意页面</span>
            <kbd>⌘ K</kbd>
          </button>
        </div>
      </div>

      <div class="rail-user">
        <el-dropdown trigger="click" placement="top-start" @command="handleCommand">
          <button class="user-chip">
            <el-avatar :size="34" :src="userStore.userInfo?.avatar" fit="cover" class="user-avatar">
              <el-icon v-if="!userStore.userInfo?.avatar"><User /></el-icon>
            </el-avatar>
            <span class="user-copy">
              <strong>{{ userStore.userInfo?.nickname || 'Mind User' }}</strong>
              <small>online now</small>
            </span>
            <el-icon class="user-more"><MoreFilled /></el-icon>
          </button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="profile">
                <el-icon><User /></el-icon>
                个人中心
              </el-dropdown-item>
              <el-dropdown-item divided command="logout">
                <el-icon><SwitchButton /></el-icon>
                退出登录
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
    </aside>

    <div v-if="mobileNavOpen" class="rail-backdrop" @click="mobileNavOpen = false"></div>

    <!-- 主画布 -->
    <div class="canvas">
      <header class="topbar">
        <button class="mobile-menu" @click="mobileNavOpen = !mobileNavOpen">
          <el-icon><Menu /></el-icon>
        </button>

        <div class="context">
          <span class="context-root">Mind AI</span>
          <span class="context-sep">/</span>
          <span class="context-current">{{ pageTitle }}</span>
        </div>

        <div class="top-actions">
          <button class="command-trigger" @click="openPalette">
            <el-icon><Search /></el-icon>
            <span>搜索工作区</span>
            <kbd>⌘K</kbd>
          </button>

          <span class="ai-pill">
            <i class="pulse"></i>
            AI Ready
          </span>

          <button class="icon-ghost" title="通知">
            <el-icon><Bell /></el-icon>
            <span class="notice-dot"></span>
          </button>
        </div>
      </header>

      <el-main class="main-canvas">
        <router-view v-slot="{ Component }">
          <transition name="page-shift" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </el-main>
    </div>

    <!-- 命令面板：⌘K 快速跳转，替代后台式面包屑 -->
    <teleport to="body">
      <div v-if="paletteOpen" class="palette-overlay" @click.self="closePalette">
        <div class="palette">
          <div class="palette-input">
            <el-icon><Search /></el-icon>
            <input
              ref="paletteInput"
              v-model="paletteQuery"
              placeholder="输入页面名称，回车打开…"
              @keydown.down.prevent="movePalette(1)"
              @keydown.up.prevent="movePalette(-1)"
              @keydown.enter.prevent="choosePalette"
              @keydown.esc.prevent="closePalette"
            />
            <kbd>esc</kbd>
          </div>

          <div class="palette-results">
            <button
              v-for="(menu, index) in paletteResults"
              :key="menu.id"
              class="palette-item"
              :class="{ selected: index === paletteIndex }"
              @click="goMenu(menu)"
              @mouseenter="paletteIndex = index"
            >
              <span class="palette-icon">
                <el-icon v-if="iconFor(menu)"><component :is="iconFor(menu)" /></el-icon>
                <span v-else class="rail-dot"></span>
              </span>
              <span class="palette-copy">
                <strong>{{ menu.name }}</strong>
                <small>{{ menu.parentName || 'Workspace' }} · {{ menu.path }}</small>
              </span>
              <span class="palette-enter">↵</span>
            </button>
            <div v-if="paletteResults.length === 0" class="palette-empty">
              没有匹配的页面，换个关键词试试
            </div>
          </div>

          <div class="palette-foot">
            <span><kbd>↑</kbd><kbd>↓</kbd> 选择</span>
            <span><kbd>↵</kbd> 打开</span>
            <span><kbd>esc</kbd> 关闭</span>
          </div>
        </div>
      </div>
    </teleport>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { ElMessageBox, ElMessage } from 'element-plus'
import {
  ArrowDown,
  Bell,
  ChatDotRound,
  Collection,
  Cpu,
  Document,
  Folder,
  Grid,
  MagicStick,
  Menu,
  MoreFilled,
  Search,
  Setting,
  SwitchButton,
  User
} from '@element-plus/icons-vue'
import type { Component as VueComponent } from 'vue'
import type { MenuVO } from '@/types'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const ICON_MAP: Record<string, VueComponent> = {
  ArrowDown,
  Bell,
  ChatDotRound,
  Collection,
  Cpu,
  Document,
  Folder,
  Grid,
  MagicStick,
  Search,
  Setting,
  SwitchButton,
  User
}

const PATH_ICON: Array<{ test: string; icon: VueComponent }> = [
  { test: '/chat', icon: ChatDotRound },
  { test: '/knowledge', icon: Folder },
  { test: '/search', icon: Search },
  { test: '/admin/rbac', icon: Grid },
  { test: '/admin/role', icon: User },
  { test: '/admin/permission', icon: Setting },
  { test: '/profile', icon: User }
]

const mobileNavOpen = ref(false)
const paletteOpen = ref(false)
const paletteQuery = ref('')
const paletteIndex = ref(0)
const paletteInput = ref<HTMLInputElement>()

const toAbsolutePath = (path?: string): string => {
  const p = (path || '').trim()
  if (!p) return ''
  return p.startsWith('/') ? p : `/${p}`
}

const flattenMenus = computed(() => {
  const out: Array<{ id: number; name: string; path: string; parentName?: string; icon?: string }> = []
  const walk = (list: MenuVO[], parentName?: string) => {
    for (const m of list) {
      const p = toAbsolutePath(m.path)
      if (!m.children || m.children.length === 0) {
        if (p) out.push({ id: m.id, name: m.menuName, path: p, parentName, icon: m.icon })
      } else {
        walk(m.children, m.menuName)
      }
    }
  }
  walk(userStore.menus)
  return out
})

const workspaceMenus = computed(() =>
  flattenMenus.value.filter(m => !m.path.startsWith('/admin'))
)

const adminMenus = computed(() =>
  flattenMenus.value.filter(m => m.path.startsWith('/admin'))
)

const activeMenu = computed(() => {
  const current = route.path
  let best = ''
  for (const m of flattenMenus.value) {
    if (current === m.path || current.startsWith(m.path + '/')) {
      if (m.path.length > best.length) best = m.path
    }
  }
  return best || current
})

const pageTitle = computed(() => route.meta.title || 'Workspace')

const homePath = computed(() => flattenMenus.value[0]?.path || '/chat')

const iconFor = (menu: { path: string; icon?: string }): VueComponent | null => {
  if (menu.icon && ICON_MAP[menu.icon]) return ICON_MAP[menu.icon]
  const hit = PATH_ICON.find(item => menu.path.startsWith(item.test))
  return hit ? hit.icon : null
}

const paletteResults = computed(() => {
  const q = paletteQuery.value.trim().toLowerCase()
  if (!q) return flattenMenus.value
  return flattenMenus.value.filter(m =>
    m.name.toLowerCase().includes(q) ||
    m.path.toLowerCase().includes(q) ||
    (m.parentName || '').toLowerCase().includes(q)
  )
})

const openPalette = () => {
  paletteOpen.value = true
  paletteQuery.value = ''
  paletteIndex.value = 0
  nextTick(() => paletteInput.value?.focus())
}

const closePalette = () => {
  paletteOpen.value = false
  paletteQuery.value = ''
}

const movePalette = (delta: number) => {
  if (!paletteResults.value.length) return
  paletteIndex.value = (paletteIndex.value + delta + paletteResults.value.length) % paletteResults.value.length
}

const choosePalette = () => {
  const target = paletteResults.value[paletteIndex.value]
  if (target) goMenu(target)
}

const goMenu = (menu: { path: string }) => {
  closePalette()
  mobileNavOpen.value = false
  if (menu.path && menu.path !== route.path) {
    router.push(menu.path).catch(() => {
      console.warn('[layout] 菜单跳转失败:', menu.path)
    })
  }
}

const goHome = () => {
  router.push(homePath.value)
}

const handleCommand = async (command: string) => {
  if (command === 'profile') {
    router.push('/profile')
    return
  }
  if (command === 'logout') {
    try {
      await ElMessageBox.confirm('确定要退出登录吗？', '提示', {
        confirmButtonText: '退出',
        cancelButtonText: '再想想',
        type: 'warning'
      })
      await userStore.logout()
      ElMessage.success('已退出登录')
      router.push('/login')
    } catch {
      // 取消操作
    }
  }
}

watch(() => route.path, () => {
  mobileNavOpen.value = false
})

watch(paletteResults, () => {
  paletteIndex.value = 0
})

const onGlobalKeydown = (event: KeyboardEvent) => {
  if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault()
    paletteOpen.value ? closePalette() : openPalette()
  }
  if (event.key === 'Escape' && paletteOpen.value) {
    closePalette()
  }
}

onMounted(async () => {
  window.addEventListener('keydown', onGlobalKeydown)
  if (userStore.isLoggedIn) {
    if (!userStore.userInfo) {
      try {
        await userStore.fetchUserInfo()
      } catch (e) {
        console.warn('[layout] 用户信息兜底加载失败:', e)
      }
    }
    if (!userStore.menus || userStore.menus.length === 0) {
      try {
        await userStore.fetchMenus()
      } catch (e) {
        console.warn('[layout] 动态菜单兜底加载失败:', e)
      }
    }
  }
})

onUnmounted(() => {
  window.removeEventListener('keydown', onGlobalKeydown)
})
</script>

<style scoped lang="scss">
.shell {
  position: relative;
  width: 100%;
  height: 100vh;
  display: flex;
  overflow: hidden;
  background: #f5f2ec;
}

/* 背景光斑 */
.ambient {
  position: fixed;
  inset: 0;
  pointer-events: none;
  overflow: hidden;

  .orb {
    position: absolute;
    border-radius: 50%;
    filter: blur(80px);
    opacity: 0.55;
    animation: soft-float 18s ease-in-out infinite;
  }

  .orb-a {
    width: 42vw;
    height: 42vw;
    left: 12%;
    top: -18%;
    background: radial-gradient(circle, rgba(139, 92, 246, 0.5), transparent 68%);
  }

  .orb-b {
    width: 38vw;
    height: 38vw;
    right: -8%;
    bottom: -12%;
    background: radial-gradient(circle, rgba(91, 87, 255, 0.36), transparent 66%);
    animation-delay: -6s;
  }

  .orb-c {
    width: 26vw;
    height: 26vw;
    right: 34%;
    top: 24%;
    background: radial-gradient(circle, rgba(255, 122, 102, 0.18), transparent 70%);
    animation-delay: -11s;
  }

  .grain {
    position: absolute;
    inset: 0;
    opacity: 0.035;
    background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='160' height='160'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='0.9' numOctaves='3' stitchTiles='stitch'/%3E%3C/filter%3E%3Crect width='100%25' height='100%25' filter='url(%23n)'/%3E%3C/svg%3E");
  }
}

/* 深色悬浮导航 */
.rail {
  position: relative;
  z-index: 20;
  width: 248px;
  flex: 0 0 248px;
  height: auto;
  max-height: calc(100vh - 32px);
  margin: 16px 0 16px 16px;
  align-self: flex-start;
  padding: 18px 14px 14px;
  display: flex;
  flex-direction: column;
  border-radius: 30px;
  color: #f4f2ff;
  background:
    radial-gradient(120% 60% at 12% 0%, rgba(139, 92, 246, 0.28), transparent 60%),
    linear-gradient(165deg, #191823 0%, #121118 60%, #17141f 100%);
  box-shadow: 0 24px 70px rgba(20, 18, 30, 0.34), inset 0 1px 0 rgba(255, 255, 255, 0.06);
  transition: transform 0.35s cubic-bezier(0.22, 1, 0.36, 1);

  .brand {
    display: flex;
    align-items: center;
    gap: 11px;
    width: 100%;
    padding: 6px 8px 22px;
    border: none;
    background: transparent;
    color: inherit;
    cursor: pointer;
    text-align: left;

    .brand-mark {
      width: 40px;
      height: 40px;
      border-radius: 14px;
      display: grid;
      place-items: center;
      background: linear-gradient(135deg, #6d5bff, #a970ff 60%, #ff8f7a);
      box-shadow: 0 10px 26px rgba(109, 91, 255, 0.45);
      font-size: 20px;

      .el-icon {
        color: #fff;
      }
    }

    .brand-copy {
      display: flex;
      flex-direction: column;
      line-height: 1.1;

      strong {
        font-size: 19px;
        letter-spacing: -0.03em;
        font-weight: 700;

        em {
          font-style: normal;
          background: linear-gradient(100deg, #c4b5fd, #ff9d8a);
          -webkit-background-clip: text;
          background-clip: text;
          color: transparent;
        }
      }

      small {
        margin-top: 4px;
        font-size: 9px;
        letter-spacing: 0.18em;
        color: rgba(244, 242, 255, 0.45);
        text-transform: uppercase;
      }
    }

    .brand-beta {
      margin-left: auto;
      padding: 3px 7px;
      border-radius: 999px;
      background: rgba(255, 255, 255, 0.08);
      color: rgba(244, 242, 255, 0.55);
      font-size: 9px;
      letter-spacing: 0.12em;
    }
  }

  .rail-scroll {
    flex: 0 1 auto;
    min-height: 0;
    display: flex;
    flex-direction: column;
    overflow-y: auto;
    padding: 0 2px;
  }

  .rail-section {
    margin-bottom: 22px;
  }

  .rail-label {
    padding: 0 12px;
    margin-bottom: 8px;
    color: rgba(244, 242, 255, 0.38);
    font-size: 10px;
    font-weight: 700;
    letter-spacing: 0.16em;
    text-transform: uppercase;
  }

  .rail-item {
    position: relative;
    width: 100%;
    display: flex;
    align-items: center;
    gap: 11px;
    padding: 10px 12px;
    margin-bottom: 4px;
    border: none;
    border-radius: 14px;
    background: transparent;
    color: rgba(244, 242, 255, 0.64);
    font-size: 13.5px;
    font-weight: 500;
    cursor: pointer;
    overflow: hidden;
    transition: color 0.2s ease, background 0.2s ease, transform 0.2s ease;

    &:hover {
      color: #fff;
      background: rgba(255, 255, 255, 0.06);
      transform: translateX(2px);
    }

    &.active {
      color: #fff;
      background: linear-gradient(100deg, rgba(124, 92, 255, 0.32), rgba(124, 92, 255, 0.08));
      box-shadow: inset 0 0 0 1px rgba(255, 255, 255, 0.08), 0 12px 28px rgba(40, 24, 90, 0.28);

      .rail-icon {
        background: rgba(255, 255, 255, 0.14);
        color: #fff;
      }

      .rail-glow {
        opacity: 1;
      }
    }

    .rail-icon {
      width: 30px;
      height: 30px;
      border-radius: 10px;
      display: grid;
      place-items: center;
      background: rgba(255, 255, 255, 0.05);
      font-size: 16px;
      color: rgba(244, 242, 255, 0.7);
      flex-shrink: 0;
      transition: all 0.2s ease;
    }

    .rail-dot {
      width: 5px;
      height: 5px;
      border-radius: 50%;
      background: rgba(255, 255, 255, 0.5);
    }

    .rail-name {
      flex: 1;
      text-align: left;
      white-space: nowrap;
    }

    .rail-glow {
      position: absolute;
      right: 14px;
      width: 7px;
      height: 7px;
      border-radius: 50%;
      background: #b9a7ff;
      box-shadow: 0 0 12px #8b5cf6;
      opacity: 0;
      transition: opacity 0.2s;
    }
  }

  .rail-quick {
    margin-top: 8px;
    padding: 14px;
    border-radius: 18px;
    background: rgba(255, 255, 255, 0.055);
    border: 1px solid rgba(255, 255, 255, 0.06);

    .quick-title {
      color: rgba(244, 242, 255, 0.4);
      font-size: 10px;
      letter-spacing: 0.14em;
      text-transform: uppercase;
      margin-bottom: 8px;
    }

    .quick-cmd {
      width: 100%;
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 8px;
      border: none;
      background: transparent;
      color: rgba(244, 242, 255, 0.7);
      font-size: 12px;
      cursor: pointer;

      kbd {
        padding: 3px 7px;
        border-radius: 7px;
        background: rgba(255, 255, 255, 0.08);
        font-family: inherit;
        font-size: 10px;
        color: rgba(255, 255, 255, 0.65);
      }
    }
  }

  .rail-user {
    margin-top: 12px;
    padding-top: 12px;
    border-top: 1px solid rgba(255, 255, 255, 0.07);

    .user-chip {
      width: 100%;
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 8px;
      border: none;
      border-radius: 16px;
      background: rgba(255, 255, 255, 0.045);
      color: inherit;
      cursor: pointer;
      text-align: left;
      transition: background 0.2s ease;

      &:hover {
        background: rgba(255, 255, 255, 0.09);
      }

      .user-avatar {
        background: linear-gradient(135deg, #5b57ff, #ff8f7a);
        color: #fff;
        font-weight: 700;
        flex-shrink: 0;
      }

      .user-copy {
        display: flex;
        flex-direction: column;
        flex: 1;
        min-width: 0;

        strong {
          font-size: 12.5px;
          font-weight: 600;
          white-space: nowrap;
          overflow: hidden;
          text-overflow: ellipsis;
        }

        small {
          margin-top: 3px;
          color: rgba(244, 242, 255, 0.42);
          font-size: 10px;

          &::before {
            content: "";
            display: inline-block;
            width: 5px;
            height: 5px;
            margin-right: 5px;
            border-radius: 50%;
            background: #3ddc97;
            box-shadow: 0 0 8px #3ddc97;
          }
        }
      }

      .user-more {
        color: rgba(244, 242, 255, 0.4);
      }
    }
  }
}

/* 主画布 */
.canvas {
  position: relative;
  z-index: 10;
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.topbar {
  height: 82px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 42px;
  background: linear-gradient(180deg, rgba(245, 242, 236, 0.92), rgba(245, 242, 236, 0));

  .mobile-menu {
    display: none;
    width: 38px;
    height: 38px;
    border: 1px solid var(--line);
    border-radius: 12px;
    background: rgba(255, 255, 255, 0.6);
    color: var(--ink-2);
    cursor: pointer;
  }

  .context {
    display: flex;
    align-items: center;
    gap: 9px;
    font-size: 12px;
    letter-spacing: 0.01em;

    .context-root {
      color: var(--ink-3);
    }

    .context-sep {
      color: rgba(27, 26, 32, 0.22);
    }

    .context-current {
      color: var(--ink);
      font-weight: 650;
    }
  }

  .top-actions {
    display: flex;
    align-items: center;
    gap: 12px;

    .command-trigger {
      display: flex;
      align-items: center;
      gap: 8px;
      height: 38px;
      padding: 0 10px 0 12px;
      border: 1px solid var(--line);
      border-radius: 12px;
      background: rgba(255, 255, 255, 0.55);
      color: var(--ink-3);
      font-size: 12px;
      cursor: pointer;
      transition: all 0.2s ease;

      &:hover {
        border-color: rgba(91, 87, 255, 0.35);
        background: rgba(255, 255, 255, 0.9);
        color: var(--ink);
      }

      kbd {
        padding: 2px 6px;
        border-radius: 6px;
        background: rgba(27, 26, 32, 0.06);
        color: var(--ink-3);
        font-family: inherit;
        font-size: 10px;
      }
    }

    .ai-pill {
      display: flex;
      align-items: center;
      gap: 7px;
      height: 38px;
      padding: 0 13px;
      border-radius: 12px;
      background: rgba(47, 191, 160, 0.1);
      color: #168f76;
      font-size: 11px;
      font-weight: 700;
      letter-spacing: 0.08em;

      .pulse {
        width: 6px;
        height: 6px;
        border-radius: 50%;
        background: #2fbfa0;
        box-shadow: 0 0 0 4px rgba(47, 191, 160, 0.14);
        animation: breathe 2.4s ease-in-out infinite;
      }
    }

    .icon-ghost {
      position: relative;
      width: 38px;
      height: 38px;
      display: grid;
      place-items: center;
      border: 1px solid var(--line);
      border-radius: 12px;
      background: rgba(255, 255, 255, 0.55);
      color: var(--ink-2);
      cursor: pointer;

      .notice-dot {
        position: absolute;
        top: 8px;
        right: 9px;
        width: 5px;
        height: 5px;
        border-radius: 50%;
        background: var(--coral);
      }
    }
  }
}

.main-canvas {
  flex: 1;
  overflow-y: auto;
  padding: 4px 42px 56px;
  scroll-behavior: smooth;

  :deep(> *) {
    max-width: 1380px;
    margin-left: auto;
    margin-right: auto;
  }
}

/* 移动端：导航变抽屉 */
.rail-backdrop {
  display: none;
}

@media (max-width: 1100px) {
  .topbar {
    padding: 0 20px;

    .mobile-menu {
      display: grid;
      place-items: center;
    }
  }

  .main-canvas {
    padding: 4px 20px 40px;
  }

  .rail {
    position: fixed;
    left: 0;
    top: 0;
    margin: 0;
    height: 100vh;
    border-radius: 0 30px 30px 0;
    transform: translateX(-105%);

    &.rail-open {
      transform: translateX(0);
    }
  }

  .rail-backdrop {
    display: block;
    position: fixed;
    inset: 0;
    z-index: 19;
    background: rgba(20, 18, 28, 0.42);
  }
}

/* 命令面板 */
.palette-overlay {
  position: fixed;
  inset: 0;
  z-index: 999;
  display: flex;
  align-items: flex-start;
  justify-content: center;
  padding-top: 12vh;
  background: rgba(20, 18, 28, 0.44);
}

.palette {
  width: min(560px, 92vw);
  border-radius: 22px;
  overflow: hidden;
  background: rgba(255, 253, 250, 0.96);
  border: 1px solid rgba(255, 255, 255, 0.7);
  box-shadow: 0 40px 120px rgba(20, 18, 28, 0.36);
  animation: rise-in 0.25s ease both;

  .palette-input {
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 16px 18px;
    border-bottom: 1px solid var(--line);

    .el-icon {
      color: var(--ink-3);
      font-size: 17px;
    }

    input {
      flex: 1;
      border: none;
      outline: none;
      background: transparent;
      color: var(--ink);
      font-family: inherit;
      font-size: 15px;

      &::placeholder {
        color: var(--ink-3);
      }
    }

    kbd {
      padding: 2px 7px;
      border-radius: 6px;
      background: rgba(27, 26, 32, 0.06);
      color: var(--ink-3);
      font-family: inherit;
      font-size: 10px;
    }
  }

  .palette-results {
    max-height: 44vh;
    overflow-y: auto;
    padding: 8px;
  }

  .palette-item {
    width: 100%;
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 10px 12px;
    border: none;
    border-radius: 13px;
    background: transparent;
    cursor: pointer;
    text-align: left;
    transition: background 0.15s ease;

    &.selected {
      background: rgba(91, 87, 255, 0.09);
    }

    .palette-icon {
      width: 34px;
      height: 34px;
      border-radius: 11px;
      display: grid;
      place-items: center;
      background: rgba(91, 87, 255, 0.08);
      color: var(--violet);
      flex-shrink: 0;
    }

    .palette-copy {
      display: flex;
      flex-direction: column;
      flex: 1;
      min-width: 0;

      strong {
        font-size: 13.5px;
        font-weight: 600;
        color: var(--ink);
      }

      small {
        margin-top: 2px;
        color: var(--ink-3);
        font-size: 10.5px;
      }
    }

    .palette-enter {
      color: var(--ink-3);
      font-size: 12px;
    }
  }

  .palette-empty {
    padding: 36px 16px;
    text-align: center;
    color: var(--ink-3);
    font-size: 13px;
  }

  .palette-foot {
    display: flex;
    gap: 18px;
    padding: 10px 16px;
    border-top: 1px solid var(--line);
    color: var(--ink-3);
    font-size: 10.5px;

    kbd {
      display: inline-block;
      margin-right: 3px;
      padding: 1px 5px;
      border-radius: 4px;
      background: rgba(27, 26, 32, 0.06);
      font-family: inherit;
    }
  }
}

/* 页面切换 */
.page-shift-enter-active,
.page-shift-leave-active {
  transition: opacity 0.28s ease, transform 0.28s cubic-bezier(0.22, 1, 0.36, 1), filter 0.28s ease;
}

.page-shift-enter-from {
  opacity: 0;
  transform: translateY(12px);
  filter: blur(6px);
}

.page-shift-leave-to {
  opacity: 0;
  transform: translateY(-6px);
  filter: blur(4px);
}
</style>
