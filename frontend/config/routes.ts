/**
 * 路由与导航元数据的唯一来源：Umi 用它生成真实的声明路由，
 * 侧栏菜单、页面标题、快捷入口和访问要求全部从这份纯数据派生。
 *
 * 纯数据模块：不依赖 React、不引用运行时代码，Umi 配置加载与单元测试都能直接读它。
 * 新增页面只改这里，不要在别处再写 URL 或权限字面量。
 */

export type AppRoute = {
  path?: string;
  /** 侧栏菜单标题；缺省的纯容器路由不出现在菜单里。 */
  name?: string;
  /** @ant-design/icons 图标名，由侧栏按名字取用。 */
  icon?: string;
  /** 顶栏标题与浏览器标题使用同一文案。 */
  title?: string;
  /** 需要登录会话才可进入。前端只控制界面可达性，真实授权始终由后端判定。 */
  requiresAuth?: boolean;
  /** 过渡页说明：本轮未迁移的业务只展示明确的占位，不发业务请求。 */
  /** 不出现在侧栏与快捷入口，但仍占用 URL。 */
  hideInMenu?: boolean;
  component?: string;
  routes?: AppRoute[];
};

/** 八个受保护的业务 URL，顺序与旧版 App.jsx 一致。 */
export const erpRoutes: AppRoute[] = [
  {
    path: '/dashboard',
    component: '@/pages/Dashboard/index.tsx',
    name: '仪表盘',
    icon: 'DashboardOutlined',
    title: '仪表盘',
    requiresAuth: true,
  },
  {
    path: '/sales',
    component: '@/pages/Sales/index.tsx',
    name: '销售管理',
    icon: 'ShoppingOutlined',
    title: '销售管理',
    requiresAuth: true,
  },
  {
    path: '/inventory',
    component: '@/pages/Inventory/index.tsx',
    name: '库存管理',
    icon: 'DatabaseOutlined',
    title: '库存管理',
    requiresAuth: true,
  },
  {
    path: '/purchase',
    component: '@/pages/Purchase/index.tsx',
    name: '采购管理',
    icon: 'TeamOutlined',
    title: '采购管理',
    requiresAuth: true,
  },
  {
    path: '/production',
    component: '@/pages/Production/index.tsx',
    name: '生产管理',
    icon: 'ToolOutlined',
    title: '生产管理',
    requiresAuth: true,
  },
  {
    path: '/hr',
    component: '@/pages/HR/index.tsx',
    name: '人力资源',
    icon: 'UserOutlined',
    title: '人力资源',
    requiresAuth: true,
  },
  {
    path: '/finance',
    component: '@/pages/Finance/index.tsx',
    name: '财务管理',
    icon: 'AccountBookOutlined',
    title: '财务管理',
    requiresAuth: true,
  },
  {
    path: '/ai-assistant',
    component: '@/pages/AIAssistant/index.tsx',
    name: 'AI助手',
    icon: 'RobotOutlined',
    title: 'AI 助手',
    requiresAuth: true,
  },
];

/**
 * 完整路由表：
 * - `/` 和未匹配路径按会话状态跳转，`/login` 是唯一公开页面；
 * - 受保护的业务路由挂在共享布局下（layout/index.tsx 使用 Outlet）；
 */
const routes: AppRoute[] = [
  {
    path: '/',
    component: '@/pages/NotFound/index.tsx',
    hideInMenu: true,
  },
  {
    path: '/login',
    component: '@/pages/Login/index.tsx',
    title: '登录',
    hideInMenu: true,
  },
  {
    path: '/',
    component: '@/layout/index.tsx',
    routes: erpRoutes,
  },
  {
    path: '*',
    component: '@/pages/NotFound/index.tsx',
    hideInMenu: true,
  },
];

export default routes;
