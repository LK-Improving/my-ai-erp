import routes from './routes';

const JAVA_READ_EXACT = new Set([
  '/api/SalesDashboard/latest',
  '/api/Dashboard/overview',
  '/api/SalesOrder',
  '/api/Customer',
  '/api/Product',
  '/api/InventoryTransaction',
  '/api/Employee',
  '/api/Attendance',
  '/api/PurchaseOrder',
  '/api/ProductionOrder',
  '/api/Bom',
  '/api/Invoice',
  '/api/Expense',
  '/api/Payment',
]);

const JAVA_READ_PREFIXES = ['/api/Supplier', '/api/Warehouse', '/api/Department'];

/** 只把 Java 已实现的列表 GET 转到 PostgreSQL 试点。财务写入另见 isJavaFinance。 */
function isJavaRead(method: string | undefined, rawUrl: string | undefined): boolean {
  if ((method || 'GET').toUpperCase() !== 'GET') return false;
  const path = (rawUrl || '').split('?')[0];
  if (JAVA_READ_EXACT.has(path)) return true;
  if (/^\/api\/SalesOrder\/[^/]+\/fulfillment$/.test(path)) return true;
  return JAVA_READ_PREFIXES.some((prefix) => path === prefix || path.startsWith(`${prefix}/`));
}

/** 登录和当前用户改读 Java。其它 auth 路径仍走 .NET。 */
function isJavaAuth(method: string | undefined, rawUrl: string | undefined): boolean {
  const path = (rawUrl || '').split('?')[0];
  const verb = (method || 'GET').toUpperCase();
  return (verb === 'POST' && path === '/api/auth/login') || (verb === 'GET' && path === '/api/auth/me');
}

const UUID = '[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}';

/**
 * 财务里 Java 已实现的详情和写入。发票、付款、费用的列表 GET 仍由 isJavaRead 承接。
 * 人力写入见 isJavaHr，生产见 isJavaProduction，采购见 isJavaPurchase，库存见 isJavaInventory。
 */
function isJavaFinance(method: string | undefined, rawUrl: string | undefined): boolean {
  const path = (rawUrl || '').split('?')[0];
  const verb = (method || 'GET').toUpperCase();
  if (verb === 'POST' && (path === '/api/Invoice' || path === '/api/Payment' || path === '/api/Expense')) {
    return true;
  }
  if (verb === 'GET' && new RegExp(`^/api/(Invoice|Payment|Expense)/${UUID}$`).test(path)) return true;
  if (verb === 'POST' && new RegExp(`^/api/Invoice/${UUID}/(issue|cancel)$`).test(path)) return true;
  if (verb === 'POST' && new RegExp(`^/api/Expense/${UUID}/(submit|approve|reject|mark-paid)$`).test(path)) {
    return true;
  }
  return (
    (verb === 'GET' || verb === 'POST') &&
    new RegExp(`^/api/Account(Receivable|Payable)(?:/${UUID}(?:/payment)?)?$`).test(path)
  );
}

/** 人力里 Java 已实现的详情和写入。部门、员工、考勤的列表 GET 仍由 isJavaRead 承接。 */
function isJavaHr(method: string | undefined, rawUrl: string | undefined): boolean {
  const path = (rawUrl || '').split('?')[0];
  const verb = (method || 'GET').toUpperCase();
  if (verb === 'POST' && path === '/api/Department') return true;
  if (verb === 'PUT' && new RegExp(`^/api/Department/${UUID}$`).test(path)) return true;
  if (verb === 'POST' && path === '/api/Employee') return true;
  if ((verb === 'GET' || verb === 'PUT') && new RegExp(`^/api/Employee/${UUID}$`).test(path)) return true;
  if (verb === 'POST' && new RegExp(`^/api/Employee/${UUID}/terminate$`).test(path)) return true;
  if (verb === 'POST' && path === '/api/Attendance/checkin') return true;
  if (verb === 'GET' && new RegExp(`^/api/Attendance/${UUID}$`).test(path)) return true;
  if (verb === 'POST' && new RegExp(`^/api/Attendance/${UUID}/checkout$`).test(path)) return true;
  if ((verb === 'GET' || verb === 'POST') &&
      new RegExp(`^/api/Leave(?:/${UUID}(?:/(submit|approve|reject|cancel))?)?$`).test(path)) {
    return true;
  }
  return (
    (verb === 'GET' || verb === 'POST') &&
    new RegExp(`^/api/Salary(?:/${UUID}(?:/(confirm|pay|cancel))?)?$`).test(path)
  );
}

/**
 * 生产里 Java 已实现的详情和写入。BOM 和生产订单的列表 GET 仍由 isJavaRead 承接。
 */
function isJavaProduction(method: string | undefined, rawUrl: string | undefined): boolean {
  const path = (rawUrl || '').split('?')[0];
  const verb = (method || 'GET').toUpperCase();
  if (verb === 'POST' && path === '/api/Bom') return true;
  if ((verb === 'GET' || verb === 'PUT') && new RegExp(`^/api/Bom/${UUID}$`).test(path)) return true;
  if (verb === 'POST' && path === '/api/ProductionOrder') return true;
  if (verb === 'GET' && new RegExp(`^/api/ProductionOrder/${UUID}$`).test(path)) return true;
  if (verb === 'POST' && new RegExp(`^/api/ProductionOrder/${UUID}/(release|complete|cancel)$`).test(path)) {
    return true;
  }
  if (verb === 'POST' && new RegExp(`^/api/WorkOrder(?:/${UUID}(?:/(start|report|complete|cancel))?)?$`).test(path)) {
    return true;
  }
  if (verb === 'GET' && (path === '/api/WorkOrder' || new RegExp(`^/api/WorkOrder/${UUID}$`).test(path))) {
    return true;
  }
  if (verb === 'POST' && new RegExp(`^/api/MaterialIssue(?:/${UUID}(?:/(complete|cancel))?)?$`).test(path)) {
    return true;
  }
  return verb === 'GET' && (path === '/api/MaterialIssue' || new RegExp(`^/api/MaterialIssue/${UUID}$`).test(path));
}

/**
 * 采购里 Java 已实现的详情和写入，以及客户、产品新增。供应商 GET、采购订单列表 GET 仍由 isJavaRead 承接。
 */
function isJavaPurchase(method: string | undefined, rawUrl: string | undefined): boolean {
  const path = (rawUrl || '').split('?')[0];
  const verb = (method || 'GET').toUpperCase();
  if (verb === 'POST' && (path === '/api/Supplier' || path === '/api/Customer' || path === '/api/Product')) {
    return true;
  }
  if ((verb === 'PUT' || verb === 'DELETE') && new RegExp(`^/api/Supplier/${UUID}$`).test(path)) return true;
  if (verb === 'POST' && path === '/api/PurchaseOrder') return true;
  if ((verb === 'GET' || verb === 'PUT') && new RegExp(`^/api/PurchaseOrder/${UUID}$`).test(path)) return true;
  if (verb === 'POST' && new RegExp(`^/api/PurchaseOrder/${UUID}/(submit|approve|cancel)$`).test(path)) return true;
  if (verb === 'GET' && /^\/api\/PurchaseOrder\/orderno\/[^/]+$/.test(path)) return true;
  if (verb === 'POST' && path === '/api/PurchaseReceipt') return true;
  if (verb === 'GET' && (path === '/api/PurchaseReceipt' || new RegExp(`^/api/PurchaseReceipt/${UUID}$`).test(path))) {
    return true;
  }
  return verb === 'POST' && new RegExp(`^/api/PurchaseReceipt/${UUID}/complete$`).test(path);
}

/**
 * 库存里 Java 已实现的详情和写入。仓库 GET、库存流水列表 GET 仍由 isJavaRead 承接。
 */
function isJavaInventory(method: string | undefined, rawUrl: string | undefined): boolean {
  const path = (rawUrl || '').split('?')[0];
  const verb = (method || 'GET').toUpperCase();
  if (verb === 'POST' && path === '/api/Warehouse') return true;
  if ((verb === 'PUT' || verb === 'DELETE') && new RegExp(`^/api/Warehouse/${UUID}$`).test(path)) return true;
  if (verb === 'POST' && path === '/api/InventoryTransaction') return true;
  if (verb === 'GET' && new RegExp(`^/api/InventoryTransaction/${UUID}$`).test(path)) return true;
  if (verb === 'POST' && new RegExp(`^/api/InventoryMovement(?:/${UUID}(?:/(ship|complete|cancel))?)?$`).test(path)) {
    return true;
  }
  if (verb === 'GET' && (path === '/api/InventoryMovement' || new RegExp(`^/api/InventoryMovement/${UUID}$`).test(path))) {
    return true;
  }
  if (verb === 'POST' && new RegExp(`^/api/InventoryCount(?:/${UUID}(?:/(start|complete|approve))?)?$`).test(path)) {
    return true;
  }
  return verb === 'GET' && (path === '/api/InventoryCount' || new RegExp(`^/api/InventoryCount/${UUID}$`).test(path));
}

/**
 * 审计日志的查询、详情和统计。不转发写入。
 */
function isJavaAudit(method: string | undefined, rawUrl: string | undefined): boolean {
  const path = (rawUrl || '').split('?')[0];
  const verb = (method || 'GET').toUpperCase();
  if (verb === 'POST' && path === '/api/AuditLog/query') return true;
  if (verb === 'GET' && path === '/api/AuditLog/statistics') return true;
  return verb === 'GET' && new RegExp(`^/api/AuditLog/${UUID}$`).test(path);
}

/**
 * 导入、导出和模板。导出是空表，导入不写库。
 */
function isJavaExchange(method: string | undefined, rawUrl: string | undefined): boolean {
  const path = (rawUrl || '').split('?')[0];
  const verb = (method || 'GET').toUpperCase();
  if (verb === 'POST' && (path === '/api/DataImportExport/export' || path === '/api/DataImportExport/import')) {
    return true;
  }
  return verb === 'GET' && /^\/api\/DataImportExport\/template\/[^/]+$/.test(path);
}

/**
 * 履约确认和 OrderFulfillment 状态。销售履约详情 GET 仍由 isJavaRead 承接。
 */
function isJavaFulfillment(method: string | undefined, rawUrl: string | undefined): boolean {
  const path = (rawUrl || '').split('?')[0];
  const verb = (method || 'GET').toUpperCase();
  if (verb === 'GET' && new RegExp(`^/api/OrderFulfillment/${UUID}/status$`).test(path)) return true;
  if (verb === 'POST' && new RegExp(`^/api/OrderFulfillment/${UUID}/confirm$`).test(path)) return true;
  return verb === 'POST' && new RegExp(`^/api/SalesOrder/${UUID}/confirm-fulfillment$`).test(path);
}

/**
 * 销售订单的创建、提交、审批和驳回。履约确认仍由 isJavaFulfillment 承接。
 */
function isJavaSalesCommand(method: string | undefined, rawUrl: string | undefined): boolean {
  const path = (rawUrl || '').split('?')[0];
  const verb = (method || 'GET').toUpperCase();
  if (verb !== 'POST') return false;
  if (path === '/api/SalesOrder') return true;
  return new RegExp(`^/api/SalesOrder/${UUID}/(submit|approve|reject)$`).test(path);
}

/**
 * 四块看板的按日读取和刷新，以及总览刷新。
 * GET /api/SalesDashboard/latest 和 GET /api/Dashboard/overview 仍由 isJavaRead 承接。
 */
function isJavaDashboard(method: string | undefined, rawUrl: string | undefined): boolean {
  const path = (rawUrl || '').split('?')[0];
  const verb = (method || 'GET').toUpperCase();
  if (verb === 'POST' && path === '/api/Dashboard/refresh-all') return true;
  if (verb === 'POST' && /^\/api\/(Sales|Inventory|Production|Finance)Dashboard\/refresh$/.test(path)) {
    return true;
  }
  if (verb === 'GET' && /^\/api\/(Inventory|Production|Finance)Dashboard\/latest$/.test(path)) return true;
  return verb === 'GET' && /^\/api\/(Sales|Inventory|Production|Finance)Dashboard\/\d{4}-\d{2}-\d{2}(?:T[^/]*)?$/.test(path);
}

/**
 * AI 预警的检查、列表、确认和解决。
 */
function isJavaAiAlert(method: string | undefined, rawUrl: string | undefined): boolean {
  const path = (rawUrl || '').split('?')[0].toLowerCase();
  if ((method || 'GET').toUpperCase() !== 'POST') return false;
  if (path === '/api/aialert/check' || path === '/api/aialert/list') return true;
  if (new RegExp(`^/api/aialert/check/${UUID}$`).test(path)) return true;
  return new RegExp(`^/api/aialert/${UUID}/(acknowledge|resolve)$`).test(path);
}

/** 聊天、工具网关和审批由 Java 裁决，未匹配的路径也不回退到权限不同的旧服务。 */
function isJavaAiNamespace(rawUrl: string | undefined): boolean {
  const path = (rawUrl || '').split('?')[0];
  return /^\/api\/(chat|tool-gateway|approval)(?:\/|$)/i.test(path);
}

/**
 * Agent 事件与追踪（内存版）转到 Java。路由按 .NET 习惯大小写不敏感匹配。
 */
function isJavaAgent(method: string | undefined, rawUrl: string | undefined): boolean {
  const path = (rawUrl || '').split('?')[0].toLowerCase();
  const verb = (method || 'GET').toUpperCase();
  if (verb === 'GET' && (path === '/api/agent/agentevent' || path === '/api/agent/agentevent/subscriptions')) {
    return true;
  }
  if (verb === 'POST' && path === '/api/agent/agentevent/trigger') {
    return true;
  }
  return verb === 'GET' && (path === '/api/agent/agenttrace' || /^\/api\/agent\/agenttrace\/[^/]+$/.test(path));
}

/**
 * 知识库状态与导入（独立文档集合）转到 Java。
 */
function isJavaKnowledge(method: string | undefined, rawUrl: string | undefined): boolean {
  const rawPath = (rawUrl || '').split('?')[0];
  const path = rawPath.endsWith('/') && rawPath.length > 1 ? rawPath.slice(0, -1) : rawPath;
  const verb = (method || 'GET').toUpperCase();
  return (verb === 'GET' && path === '/api/knowledge/status') || (verb === 'POST' && path === '/api/knowledge/import');
}

/**
 * AiNativeERP 前端构建配置。
 * Umi 独占 dev / build / 路由，并使用 Umi 内置的 Vite 构建器：
 * 本文件不产生独立的 vite.config，也没有手写 HTML/JS 入口。
 */
export default {
  /** 包管理与锁文件统一走 pnpm。 */
  npmClient: 'pnpm',
  hash: true,
  /** History 路由（browser），不是哈希路由；静态托管侧只需把未知路径回退到 index.html。 */
  history: { type: 'browser' },
  /** 唯一的路由表：侧栏、导航元数据与访问要求都从同一份数据派生。 */
  routes,
  /** Umi 内置 Vite 构建器（dev 与 build 同一条链路）。 */
  vite: {},
  polyfill: { imports: [] },
  antd: {},
  model: {},
  initialState: {},
  access: {},
  locale: false,
  /**
   * 本地开发仍是一个同源 `/api`。
   * Java 已实现的只读 GET、登录、当前用户，以及财务、人力、生产、采购、库存、审计、导入导出、履约确认、看板刷新、客户新增、产品新增和供应商新增，以及工具审批、AI 预警、聊天（send/stream/health/history/conversations）和 Agent 事件/追踪，转到 Java
   * （默认 `http://127.0.0.1:8080`，可用 `JAVA_PROXY_TARGET` 改）。
   * 看板分析也走 Java；未匹配的兼容路径继续走 .NET（默认 `http://127.0.0.1:5000`，可用 `API_PROXY_TARGET` 改）。
   */
  proxy: {
    '/api': {
      target: process.env.API_PROXY_TARGET || 'http://127.0.0.1:5000',
      changeOrigin: true,
      router(request: { method?: string; url?: string }) {
        return isJavaRead(request.method, request.url) ||
          isJavaAuth(request.method, request.url) ||
          isJavaFinance(request.method, request.url) ||
          isJavaHr(request.method, request.url) ||
          isJavaProduction(request.method, request.url) ||
          isJavaPurchase(request.method, request.url) ||
          isJavaInventory(request.method, request.url) ||
          isJavaAudit(request.method, request.url) ||
          isJavaExchange(request.method, request.url) ||
          isJavaFulfillment(request.method, request.url) ||
          isJavaSalesCommand(request.method, request.url) ||
          isJavaDashboard(request.method, request.url) ||
          isJavaAiAlert(request.method, request.url) ||
          isJavaAiNamespace(request.url) ||
          isJavaAgent(request.method, request.url) ||
          isJavaKnowledge(request.method, request.url)
          ? process.env.JAVA_PROXY_TARGET || 'http://127.0.0.1:8080'
          : process.env.API_PROXY_TARGET || 'http://127.0.0.1:5000';
      },
      configure(proxy: { on: (event: string, handler: (...args: unknown[]) => void) => void }) {
        proxy.on('proxyRes', (proxyRes: unknown, req: unknown) => {
          const request = req as { url?: string };
          const path = (request.url || '').split('?')[0];
          if (path !== '/api/chat/stream') return;
          const upstream = proxyRes as { headers: Record<string, string | string[] | undefined> };
          upstream.headers['cache-control'] = 'no-cache, no-transform';
          upstream.headers['x-accel-buffering'] = 'no';
          delete upstream.headers['content-length'];
        });
      },
    },
  },
};
