/**
 * Browser checks against the isolated same-origin gateway.
 * Records real /api traffic. Does not mock responses.
 */
const fs = require("fs");
const path = require("path");

const base = process.env.P2_WEB || "http://p2-web:8080";
const scenario = process.env.P2_SCENARIO || "populated";
const outPath = process.env.P2_OUT || "/work/browser.json";
const shotDir = process.env.P2_SHOT_DIR || "/work/shots";
const tokenFile = process.env.P2_TOKEN_FILE || "/work/tokens.json";

function loadPlaywright() {
  try {
    return require("playwright").chromium;
  } catch (first) {
    try {
      return require("playwright-core").chromium;
    } catch (second) {
      const error = new Error("playwright module missing: " + first.message);
      error.cause = second;
      throw error;
    }
  }
}

function readTokens() {
  const parsed = JSON.parse(fs.readFileSync(tokenFile, "utf8"));
  if (!parsed.approved || !parsed.stranger) throw new Error("token file incomplete");
  return parsed;
}

function track(page) {
  const rows = [];
  page.on("response", (response) => {
    let url;
    try {
      url = new URL(response.url());
    } catch (error) {
      return;
    }
    if (!url.pathname.startsWith("/api")) return;
    const row = {
      method: response.request().method(),
      path: url.pathname,
      query: url.search ? url.search.slice(1) : "",
      status: response.status(),
      upstream: response.headers()["x-erp-upstream"] || "",
    };
    const capture =
      response.request().method() === "GET" &&
      response.status() === 200 &&
      (url.pathname === "/api/SalesDashboard/latest" || url.pathname === "/api/SalesOrder");
    if (capture) row.bodyPending = true;
    rows.push(row);
    if (capture) {
      response.text().then((raw) => {
        row.body = raw.length > 12000 ? raw.slice(0, 12000) : raw;
        row.bodyBytes = raw.length;
        row.money = inspectMoney(raw);
        delete row.bodyPending;
      }).catch((error) => {
        row.bodyError = String(error && error.message ? error.message : error);
        delete row.bodyPending;
      });
    }
  });
  page.on("requestfailed", (request) => {
    let url;
    try {
      url = new URL(request.url());
    } catch (error) {
      return;
    }
    if (!url.pathname.startsWith("/api")) return;
    rows.push({
      method: request.method(),
      path: url.pathname,
      query: url.search ? url.search.slice(1) : "",
      status: 0,
      upstream: "",
      error: (request.failure() && request.failure().errorText) || "failed",
    });
  });
  return rows;
}

async function setMode(mode) {
  const response = await fetch(base + "/__p2/mode", { method: "POST", body: mode });
  if (!response.ok) throw new Error("mode switch failed " + response.status);
}

async function openContext(browser, token, pilot) {
  const context = await browser.newContext({
    viewport: { width: 1440, height: 900 },
    ignoreHTTPSErrors: true,
    extraHTTPHeaders: { "Cache-Control": "no-cache", Pragma: "no-cache" },
  });
  await context.addInitScript(
    ({ bearer, user, enabled }) => {
      try {
        localStorage.setItem("token", bearer);
        localStorage.setItem("user", JSON.stringify(user));
        if (enabled) localStorage.setItem("erp.javaPilot", "on");
        else localStorage.removeItem("erp.javaPilot");
      } catch (error) {
        /* about:blank has no storage */
      }
    },
    {
      bearer: token,
      user: {
        username: pilot ? "pilot.reader" : "pilot.reader",
        tenantId: "11111111-1111-4111-8111-111111111111",
      },
      enabled: pilot,
    },
  );
  const page = await context.newPage();
  page.setDefaultTimeout(30000);
  page.on("dialog", (dialog) => dialog.dismiss().catch(() => {}));
  return { context, page, rows: track(page) };
}

async function bodyText(page) {
  return page.locator("body").innerText().catch(() => "");
}

async function waitText(page, pattern, timeout) {
  const limit = timeout || 30000;
  const started = Date.now();
  let last = "";
  while (Date.now() - started < limit) {
    last = await bodyText(page);
    if (pattern.test(last)) return last;
    await page.waitForTimeout(200);
  }
  return last;
}

async function shot(page, name) {
  fs.mkdirSync(shotDir, { recursive: true });
  const file = path.join(shotDir, name + ".png");
  await page.screenshot({ path: file, fullPage: false }).catch(() => {});
  return file;
}

function since(rows, start) {
  return rows.slice(start);
}

function isRefresh(row) {
  return (
    row.method !== "GET" &&
    (row.path === "/api/Dashboard/refresh-all" || row.path === "/api/SalesDashboard/refresh" || /refresh/i.test(row.path))
  );
}

const MONEY_FIELDS = [
  "totalOrderAmount", "growthRate", "totalAmount", "discountAmount", "taxAmount",
  "netAmount", "grossMargin", "unitPrice", "discount", "lineTotal",
];

function inspectMoney(raw) {
  const values = {};
  const unquoted = [];
  for (const field of MONEY_FIELDS) {
    const quoted = new RegExp('"' + field + '"\\s*:\\s*"(-?\\d+\\.\\d{2})"', "g");
    const found = [];
    let match;
    while ((match = quoted.exec(raw))) found.push(match[1]);
    if (found.length) values[field] = found;
    if (new RegExp('"' + field + '"\\s*:\\s*-?\\d').test(raw)) unquoted.push(field);
  }
  return {
    values,
    unquoted,
    scientific: /(?<![\w.])-?\d+(?:\.\d+)?[eE][+-]?\d+/.test(raw),
  };
}

async function settleBodies(rows) {
  const started = Date.now();
  while (Date.now() - started < 5000) {
    if (!rows.some((row) => row.bodyPending)) return;
    await new Promise((resolve) => setTimeout(resolve, 50));
  }
}

function findApi(rows, method, path) {
  return rows.filter((row) => row.method === method && row.path === path);
}

function check(checks, id, ok, detail) {
  checks.push({ id, pass: Boolean(ok), detail });
}

async function waitDashboardSettled(page, timeout) {
  const limit = timeout || 30000;
  const started = Date.now();
  let last = "";
  while (Date.now() - started < limit) {
    last = await bodyText(page);
    const loading = /正在读取经营指标|正在读取其他经营指标/.test(last);
    const settled = /本月销售额|无权访问仪表盘数据|暂无销售看板数据|仪表盘数据暂时无法加载/.test(last);
    if (!loading && settled) return last;
    await page.waitForTimeout(200);
  }
  return last;
}

async function expandPartial(page) {
  await page.getByRole("tab", { name: "销售订单" }).click().catch(() => {});
  const search = page.getByPlaceholder("搜索订单号/客户");
  await search.waitFor({ state: "visible", timeout: 15000 });
  await search.fill("P2-SO-PARTIAL");
  const row = page.locator("tr", { hasText: "P2-SO-PARTIAL" }).first();
  await row.waitFor({ state: "visible", timeout: 15000 });
  const icon = row.locator(".ant-table-row-expand-icon");
  if (await icon.count()) {
    await icon.click();
    return;
  }
  const button = row.getByRole("button", { name: /expand|展开/i });
  if (await button.count()) {
    await button.first().click();
    return;
  }
  throw new Error("expand control missing");
}

async function phaseDashboard(browser, token, pilot, label) {
  const opened = await openContext(browser, token, pilot);
  const start = 0;
  await opened.page.goto(base + "/dashboard", { waitUntil: "domcontentloaded" });
  await waitDashboardSettled(opened.page, 30000);
  await settleBodies(opened.rows);
  const text = await bodyText(opened.page);
  const requests = since(opened.rows, start);
  const file = await shot(opened.page, label + "-dashboard");
  const url = opened.page.url();
  await opened.context.close();
  return { label, pilot, page: "dashboard", url, text: text.slice(0, 2500), requests, shot: file };
}

async function waitOrdersPainted(page) {
  const started = Date.now();
  let last = "";
  while (Date.now() - started < 30000) {
    last = await bodyText(page);
    const rows = await page.locator(".ant-table-row").count().catch(() => 0);
    const failed = /无权限|加载销售数据失败/.test(last);
    const empty = /No data|暂无数据|无数据/.test(last);
    if (rows > 0 || failed || (empty && Date.now() - started > 1200)) return last;
    await page.waitForTimeout(200);
  }
  return last;
}

async function phaseSales(browser, token, pilot, label, expand) {
  const opened = await openContext(browser, token, pilot);
  await opened.page.goto(base + "/sales", { waitUntil: "domcontentloaded" });
  await opened.page.waitForResponse(
    (response) => {
      const url = response.url();
      return url.includes("/api/SalesOrder") && !url.includes("/fulfillment") && response.request().method() === "GET";
    },
    { timeout: 30000 },
  ).catch(() => {});
  let text = await waitOrdersPainted(opened.page);
  await settleBodies(opened.rows);
  const totalNode = opened.page.locator("[data-sales-total]");
  let salesTotal = null;
  if (await totalNode.count()) {
    salesTotal = {
      attr: await totalNode.getAttribute("data-sales-total"),
      text: (await totalNode.innerText()).replace(/\s+/g, " ").trim(),
    };
  }
  let fulfillmentText = "";
  let amount = null;
  if (expand) {
    try {
      await expandPartial(opened.page);
      const panel = opened.page.getByTestId("sales-fulfillment");
      await panel.getByText("履约进度").waitFor({ timeout: 20000 });
      fulfillmentText = await panel.innerText();
      text = (await bodyText(opened.page)) + "\n--fulfillment--\n" + fulfillmentText;
    } catch (error) {
      text += "\nexpand-error=" + (error && error.message ? error.message : "failed");
    }
  }
  const money = opened.page.getByRole("region", { name: "销售摘要" }).locator(".ant-statistic-content").first();
  if (await money.count()) {
    amount = await money.evaluate((el) => ({
      text: el.innerText,
      height: Math.round(el.getBoundingClientRect().height),
      wraps: el.scrollHeight > el.clientHeight + 2 || el.innerText.includes("\n"),
    })).catch(() => null);
  }
  const file = await shot(opened.page, label + "-sales");
  const customerText = await (async () => {
    await pageTab(opened.page, "客户管理");
    await opened.page.waitForTimeout(300);
    return bodyText(opened.page);
  })();
  await opened.page.getByRole("tab", { name: "产品目录" }).click().catch(() => {});
  await opened.page.waitForTimeout(300);
  const productText = await bodyText(opened.page);
  const requests = opened.rows.slice();
  const url = opened.page.url();
  await opened.context.close();
  return {
    label,
    pilot,
    page: "sales",
    url,
    text: (text + "\n--customers--\n" + customerText + "\n--products--\n" + productText).slice(0, 5000),
    requests,
    shot: file,
    amount,
    salesTotal,
  };
}

function pageTab(page, name) {
  return page.getByRole("tab", { name }).click().catch(() => {});
}

function judgePopulated(phases, checks) {
  const offDash = phases.find((item) => item.label === "off");
  const offSales = phases.find((item) => item.label === "off-sales");
  const onDash = phases.find((item) => item.label === "on");
  const onSales = phases.find((item) => item.label === "on-sales");
  const deniedDash = phases.find((item) => item.label === "denied");
  const deniedSales = phases.find((item) => item.label === "denied-sales");

  const offOverview = findApi(offDash.requests, "GET", "/api/Dashboard/overview");
  const offLatest = findApi(offDash.requests, "GET", "/api/SalesDashboard/latest");
  check(checks, "off-dashboard-overview", offOverview.some((row) => row.upstream === "dotnet"), JSON.stringify(offOverview));
  check(checks, "off-dashboard-no-latest", offLatest.length === 0, JSON.stringify(offLatest));

  const offOrder = findApi(offSales.requests, "GET", "/api/SalesOrder");
  const offCustomer = offSales.requests.filter((row) => row.path === "/api/Customer");
  const offProduct = findApi(offSales.requests, "GET", "/api/Product");
  const offFulfill = offSales.requests.filter((row) => /\/api\/SalesOrder\/[^/]+\/fulfillment$/.test(row.path));
  check(checks, "off-sales-order-dotnet", offOrder.some((row) => row.status === 200 && row.upstream === "dotnet"), JSON.stringify(offOrder));
  check(checks, "off-sales-customer-dotnet", offCustomer.some((row) => row.status === 200 && row.upstream === "dotnet"), JSON.stringify(offCustomer));
  check(checks, "off-sales-product-dotnet", offProduct.some((row) => row.status === 200 && row.upstream === "dotnet"), JSON.stringify(offProduct));
  check(checks, "off-fulfillment-dotnet", offFulfill.some((row) => row.status === 200 && row.upstream === "dotnet" && row.path.includes("66666666-6666-4666-8666-666666666661")), JSON.stringify(offFulfill));
  check(checks, "off-visible-partial", /P2-SO-PARTIAL/.test(offSales.text), "text");
  check(checks, "off-visible-fulfillment", /履约进度/.test(offSales.text) && /步骤/.test(offSales.text), offSales.text.slice(0, 800));
  check(checks, "off-hides-other-tenant", !/P2-SO-OTHER/.test(offSales.text) && !/P2-SO-DELETED/.test(offSales.text), "text");

  const onLatest = findApi(onDash.requests, "GET", "/api/SalesDashboard/latest");
  const onOverview = findApi(onDash.requests, "GET", "/api/Dashboard/overview");
  const onRefresh = onDash.requests.filter(isRefresh);
  check(checks, "on-dashboard-latest-200", onLatest.some((row) => row.status === 200 && row.upstream === "java"), JSON.stringify(onLatest));
  check(checks, "on-dashboard-no-overview", onOverview.length === 0, JSON.stringify(onOverview));
  check(checks, "on-dashboard-no-refresh", onRefresh.length === 0, JSON.stringify(onRefresh));
  check(checks, "on-dashboard-settled", !/正在读取经营指标/.test(onDash.text), onDash.text.slice(0, 300));
  const latestRaw = (onLatest.find((row) => row.status === 200 && row.upstream === "java") || {});
  const latestMoney = latestRaw.money || { values: {}, unquoted: [], scientific: true };
  check(checks, "java-latest-quoted-amount", (latestMoney.values.totalOrderAmount || []).includes("12500.25"), JSON.stringify(latestMoney));
  check(checks, "java-latest-no-bare-number", latestMoney.unquoted.length === 0, JSON.stringify(latestMoney.unquoted) + " " + String(latestRaw.body || "").slice(0, 400));
  check(checks, "java-latest-no-scientific", latestMoney.scientific === false, String(latestRaw.body || "").slice(0, 400));
  check(checks, "on-visible-amount", /12,500\.25元|12,500\.25 元/.test(onDash.text.replace(/\s+/g, "")) && /42\s*单/.test(onDash.text) && String(latestRaw.body || "").includes('"totalOrderAmount":"12500.25"'), onDash.text.slice(0, 500));
  check(checks, "on-visible-missing-other", /未获取到数据/.test(onDash.text), "text");

  const onOrder = findApi(onSales.requests, "GET", "/api/SalesOrder");
  const onCustomer = onSales.requests.filter((row) => row.path === "/api/Customer");
  const onProduct = findApi(onSales.requests, "GET", "/api/Product");
  const onFulfill = onSales.requests.filter((row) => /\/api\/SalesOrder\/[^/]+\/fulfillment$/.test(row.path));
  const onSalesRefresh = onSales.requests.filter(isRefresh);
  check(checks, "on-sales-order-java", onOrder.some((row) => row.status === 200 && row.upstream === "java"), JSON.stringify(onOrder));
  check(checks, "on-sales-customer-dotnet", onCustomer.some((row) => row.status === 200 && row.upstream === "dotnet"), JSON.stringify(onCustomer));
  check(checks, "on-sales-product-dotnet", onProduct.some((row) => row.status === 200 && row.upstream === "dotnet"), JSON.stringify(onProduct));
  check(checks, "on-fulfillment-java", onFulfill.some((row) => row.status === 200 && row.upstream === "java" && row.path.includes("66666666-6666-4666-8666-666666666661")), JSON.stringify(onFulfill));
  check(checks, "on-sales-no-refresh", onSalesRefresh.length === 0, JSON.stringify(onSalesRefresh));
  check(checks, "on-visible-partial", /P2-SO-PARTIAL/.test(onSales.text) && /履约进度/.test(onSales.text) && /步骤/.test(onSales.text), onSales.text.slice(0, 900));
  const orderRaw = (onOrder.find((row) => row.status === 200 && row.upstream === "java") || {});
  const orderMoney = orderRaw.money || { values: {}, unquoted: [], scientific: true };
  const net = orderMoney.values.netAmount || [];
  check(checks, "java-order-quoted-boundary", net.includes("9999999999999999.99") && net.includes("99.55"), JSON.stringify(orderMoney.values));
  check(checks, "java-order-no-bare-number", orderMoney.unquoted.length === 0, JSON.stringify(orderMoney.unquoted) + " " + String(orderRaw.body || "").slice(0, 500));
  check(checks, "java-order-no-scientific", orderMoney.scientific === false, String(orderRaw.body || "").slice(0, 300));
  const shown = (onSales.salesTotal && onSales.salesTotal.text) || "";
  const attr = (onSales.salesTotal && onSales.salesTotal.attr) || "";
  check(checks, "sales-total-attr", attr === "10000000000000099.54", JSON.stringify(onSales.salesTotal));
  check(checks, "sales-total-visible", shown.includes("10,000,000,000,000,099.54") && !shown.includes("10,000,000,000,000,100.00"), shown);
  const offOrderRaw = (offOrder.find((row) => row.status === 200 && row.upstream === "dotnet") || {});
  check(checks, "dotnet-order-number-json-recorded", Boolean(offOrderRaw.body), JSON.stringify((offOrderRaw.money && offOrderRaw.money.unquoted) || []) + " " + String(offOrderRaw.body || "").slice(0, 240));
  check(checks, "on-visible-customer-product", /P2 Customer A/.test(onSales.text) && /P2 Product A/.test(onSales.text), "text");
  check(checks, "on-hides-other-tenant", !/P2-SO-OTHER/.test(onSales.text) && !/P2-SO-DELETED/.test(onSales.text), "text");

  const deniedLatest = findApi(deniedDash.requests, "GET", "/api/SalesDashboard/latest");
  const deniedRefresh = deniedDash.requests.filter(isRefresh);
  const deniedOverview = findApi(deniedDash.requests, "GET", "/api/Dashboard/overview");
  check(checks, "denied-latest-403", deniedLatest.some((row) => row.status === 403 && row.upstream === "java"), JSON.stringify(deniedLatest));
  check(checks, "denied-no-refresh", deniedRefresh.length === 0, JSON.stringify(deniedRefresh));
  check(checks, "denied-no-overview", deniedOverview.length === 0, JSON.stringify(deniedOverview));
  check(checks, "denied-visible", /无权访问仪表盘数据/.test(deniedDash.text), deniedDash.text.slice(0, 400));

  const deniedOrder = findApi(deniedSales.requests, "GET", "/api/SalesOrder");
  const deniedSalesRefresh = deniedSales.requests.filter(isRefresh);
  check(checks, "denied-order-403", deniedOrder.some((row) => row.status === 403 && row.upstream === "java"), JSON.stringify(deniedOrder));
  check(checks, "denied-sales-no-refresh", deniedSalesRefresh.length === 0, JSON.stringify(deniedSalesRefresh));
  check(checks, "denied-sales-visible", /无权限|加载销售数据失败/.test(deniedSales.text), deniedSales.text.slice(0, 400));
}

function judgeEmptySnapshot(phases, checks) {
  const dash = phases.find((item) => item.label === "empty-snapshot");
  const latest = findApi(dash.requests, "GET", "/api/SalesDashboard/latest");
  const overview = findApi(dash.requests, "GET", "/api/Dashboard/overview");
  const refresh = dash.requests.filter(isRefresh);
  check(checks, "empty-snapshot-404", latest.some((row) => row.status === 404 && row.upstream === "java"), JSON.stringify(latest));
  check(checks, "empty-snapshot-no-overview", overview.length === 0, JSON.stringify(overview));
  check(checks, "empty-snapshot-no-refresh", refresh.length === 0, JSON.stringify(refresh));
  check(checks, "empty-snapshot-no-fake-amount", !/12,500\.25|12500\.25/.test(dash.text), dash.text.slice(0, 500));
  const emptyUi = /暂无销售看板数据/.test(dash.text) && /无数据/.test(dash.text);
  check(checks, "empty-snapshot-empty-state", emptyUi, dash.text.slice(0, 700));
}

function judgeEmptyOrders(phases, checks) {
  const sales = phases.find((item) => item.label === "empty-orders");
  const order = findApi(sales.requests, "GET", "/api/SalesOrder");
  const customer = sales.requests.filter((row) => row.path === "/api/Customer");
  const product = findApi(sales.requests, "GET", "/api/Product");
  const refresh = sales.requests.filter(isRefresh);
  check(checks, "empty-orders-200", order.some((row) => row.status === 200 && row.upstream === "java"), JSON.stringify(order));
  check(checks, "empty-orders-customer-dotnet", customer.some((row) => row.status === 200 && row.upstream === "dotnet"), JSON.stringify(customer));
  check(checks, "empty-orders-product-dotnet", product.some((row) => row.status === 200 && row.upstream === "dotnet"), JSON.stringify(product));
  check(checks, "empty-orders-no-refresh", refresh.length === 0, JSON.stringify(refresh));
  check(checks, "empty-orders-no-partial", !/P2-SO-PARTIAL/.test(sales.text) && !/P2-SO-EMPTY/.test(sales.text), sales.text.slice(0, 500));
  check(
    checks,
    "empty-orders-empty-state",
    /暂无数据|No data|无数据/.test(sales.text) && /订单数[\s\S]{0,80}\b0\b/.test(sales.text),
    sales.text.slice(0, 500),
  );
}

async function run() {
  const tokens = readTokens();
  const chromium = loadPlaywright();
  const browser = await chromium.launch({
    headless: true,
    args: ["--no-sandbox", "--disable-dev-shm-usage"],
  });
  const phases = [];
  const checks = [];
  try {
    if (scenario === "populated") {
      await setMode("legacy");
      phases.push(await phaseDashboard(browser, tokens.approved, false, "off"));
      phases.push(await phaseSales(browser, tokens.approved, false, "off-sales", true));
      await setMode("pilot");
      phases.push(await phaseDashboard(browser, tokens.approved, true, "on"));
      phases.push(await phaseSales(browser, tokens.approved, true, "on-sales", true));
      phases.push(
        await phaseDashboard(browser, tokens.stranger, true, "denied"),
      );
      const denied = await openContext(browser, tokens.stranger, true);
      await denied.page.goto(base + "/sales", { waitUntil: "domcontentloaded" });
      const deniedText = await waitText(denied.page, /无权限|加载销售数据失败/, 30000);
      await denied.page.waitForTimeout(400);
      phases.push({
        label: "denied-sales",
        pilot: true,
        page: "sales",
        url: denied.page.url(),
        text: deniedText.slice(0, 2500),
        requests: denied.rows.slice(),
        shot: await shot(denied.page, "denied-sales"),
      });
      await denied.context.close();
      // stranger init script above hardcodes username pilot.reader. Re-open with the right display name is not required for auth.
      judgePopulated(phases, checks);
    } else if (scenario === "empty-snapshot") {
      await setMode("pilot");
      phases.push(await phaseDashboard(browser, tokens.approved, true, "empty-snapshot"));
      judgeEmptySnapshot(phases, checks);
    } else if (scenario === "empty-orders") {
      await setMode("pilot");
      phases.push(await phaseSales(browser, tokens.approved, true, "empty-orders", false));
      judgeEmptyOrders(phases, checks);
    } else {
      throw new Error("unknown scenario " + scenario);
    }
  } finally {
    await browser.close();
  }
  const failed = checks.filter((item) => !item.pass).map((item) => item.id);
  const payload = { scenario, failed, checks, phases };
  fs.mkdirSync(path.dirname(outPath), { recursive: true });
  fs.writeFileSync(outPath, JSON.stringify(payload, null, 2));
  process.stdout.write(JSON.stringify({ scenario, failed: failed.length, ids: failed }) + "\n");
  if (failed.length) process.exitCode = 1;
}

run().catch((error) => {
  process.stderr.write(String(error && error.stack ? error.stack : error) + "\n");
  process.exit(2);
});
