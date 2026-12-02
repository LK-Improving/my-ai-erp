/**
 * Opens the built pages through the isolated gateway.
 * Does not mock responses and does not submit a write.
 */
const crypto = require("crypto");
const fs = require("fs");
const path = require("path");

const base = process.env.MD_WEB || "http://md-gw:8088";
const expectUpstream = process.env.MD_EXPECT || "dotnet";
const scenario = process.env.MD_SCENARIO || "legacy";
const outPath = process.env.MD_OUT || "/work/browser.json";
const shotDir = process.env.MD_SHOT_DIR || "/work/shots";
const NAME = "http://schemas.xmlsoap.org/ws/2005/05/identity/claims/name";

function b64url(input) {
  return Buffer.from(input)
    .toString("base64")
    .replace(/=/g, "")
    .replace(/\+/g, "-")
    .replace(/\//g, "_");
}

function token() {
  const now = Math.floor(Date.now() / 1000);
  const header = b64url(JSON.stringify({ alg: "HS256", typ: "JWT" }));
  const payload = b64url(JSON.stringify({
    iss: process.env.MD_JWT_ISSUER,
    aud: process.env.MD_JWT_AUDIENCE,
    exp: now + 3600,
    [NAME]: "pilot.reader",
    TenantId: "demo-tenant",
    sub: "not-used",
  }));
  const data = header + "." + payload;
  const sig = crypto.createHmac("sha256", process.env.MD_JWT_SECRET).update(data).digest();
  return data + "." + b64url(sig);
}

function asciiJson(value) {
  return JSON.stringify(value).replace(/[^\u0000-~]/g, (ch) => {
    return "\\u" + ch.charCodeAt(0).toString(16).padStart(4, "0");
  });
}

function loadPlaywright() {
  try {
    return require("playwright").chromium;
  } catch (first) {
    return require("playwright-core").chromium;
  }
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
    rows.push({
      method: response.request().method(),
      path: url.pathname,
      status: response.status(),
      upstream: response.headers()["x-erp-upstream"] || "",
    });
  });
  return rows;
}

async function readVisible(page) {
  let text = "";
  for (let i = 0; i < 20; i += 1) {
    text += "\n" + (await page.locator("#erp-main").innerText().catch(() => ""));
    const next = page.locator("#erp-main .ant-pagination-next:visible");
    if ((await next.count()) === 0) break;
    const cls = (await next.first().getAttribute("class")) || "";
    if (cls.includes("ant-pagination-disabled")) break;
    await next.first().click();
    await page.waitForTimeout(200);
  }
  return text;
}

async function openTab(page, name) {
  await page.getByRole("tab", { name }).click();
  await page.waitForTimeout(300);
}

async function shot(page, name) {
  fs.mkdirSync(shotDir, { recursive: true });
  await page.screenshot({ path: path.join(shotDir, scenario + "-" + name + ".png") });
}

function routeProblem(rows, apiPath, upstream) {
  const hits = rows.filter((row) => row.method === "GET" && row.path === apiPath);
  if (!hits.length) return apiPath + ":missing";
  const bad = hits.filter((row) => row.upstream !== upstream || row.status !== 200);
  if (!bad.length) return "";
  return apiPath + ":" + hits.map((row) => row.status + "/" + row.upstream).join("|");
}

async function run() {
  const chromium = loadPlaywright();
  const browser = await chromium.launch({ headless: true, args: ["--no-sandbox"] });
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
  const bearer = token();
  await context.addInitScript((value) => {
    localStorage.setItem("token", value);
    localStorage.setItem("user", JSON.stringify({ username: "pilot.reader", displayName: "pilot.reader" }));
    localStorage.removeItem("erp.javaPilot");
  }, bearer);
  const page = await context.newPage();
  page.setDefaultTimeout(25000);
  const rows = track(page);
  const failed = [];
  try {
    await Promise.all([
      page.waitForResponse((response) => response.url().includes("/api/Customer") && response.request().method() === "GET"),
      page.goto(base + "/sales", { waitUntil: "domcontentloaded" }),
    ]);
    await page.waitForTimeout(500);
    if (page.url().includes("/login")) failed.push("sales-login");
    await openTab(page, "客户管理");
    const customers = await readVisible(page);
    if (!customers.includes("MDPROBE Alpha")) failed.push("customer-missing");
    if (customers.includes("MDPROBE Deleted")) failed.push("customer-deleted-visible");
    await openTab(page, "产品目录");
    const products = await readVisible(page);
    const boltAt = products.indexOf("MDPROBE Bolt");
    if (boltAt < 0) failed.push("product-missing");
    else if (!products.slice(boltAt, boltAt + 160).includes("12.50")) failed.push("product-price-missing");
    if (products.includes("MDPROBE Hidden")) failed.push("product-deleted-visible");
    await shot(page, "sales");

    await Promise.all([
      page.waitForResponse((response) => response.url().includes("/api/Product") && response.request().method() === "GET"),
      page.goto(base + "/inventory", { waitUntil: "domcontentloaded" }),
    ]);
    await page.getByLabel("搜索产品/仓库").fill("MDPROBE Bolt");
    await page.waitForTimeout(400);
    const inventory = await page.locator("#erp-main").innerText();
    if (!inventory.includes("MDPROBE Bolt")) failed.push("inventory-missing");
    await shot(page, "inventory");

    await Promise.all([
      page.waitForResponse((response) => response.url().includes("/api/Supplier") && response.request().method() === "GET"),
      page.goto(base + "/purchase", { waitUntil: "domcontentloaded" }),
    ]);
    await openTab(page, "供应商管理");
    const suppliers = await readVisible(page);
    if (!suppliers.includes("MDPROBE Supply")) failed.push("supplier-missing");
    if (suppliers.includes("MDPROBE Old Supply")) failed.push("supplier-deleted-visible");
    await shot(page, "purchase");

    await Promise.all([
      page.waitForResponse((response) => response.url().includes("/api/Department") && response.request().method() === "GET"),
      page.goto(base + "/hr", { waitUntil: "domcontentloaded" }),
    ]);
    await openTab(page, "部门管理");
    const departments = await readVisible(page);
    if (!departments.includes("MDPROBE Assembly")) failed.push("department-missing");
    if (!departments.includes("MDPROBE Closed")) failed.push("department-deleted-hidden");
    await shot(page, "hr");
  } catch (error) {
    failed.push("browser:" + String(error && error.message ? error.message : error).slice(0, 180));
  }

  const writes = rows.filter((row) => row.method !== "GET").map((row) => row.method + " " + row.path);
  if (writes.length) failed.push("write:" + writes.join("|"));
  for (const apiPath of ["/api/Customer", "/api/Product", "/api/Supplier", "/api/Department"]) {
    const problem = routeProblem(rows, apiPath, expectUpstream);
    if (problem) failed.push("list-" + problem);
  }
  for (const apiPath of ["/api/SalesOrder", "/api/PurchaseOrder", "/api/InventoryTransaction", "/api/Employee", "/api/Attendance"]) {
    const problem = routeProblem(rows, apiPath, "dotnet");
    if (problem) failed.push("stay-" + problem);
  }
  const result = {
    ok: failed.length === 0,
    scenario,
    expect: expectUpstream,
    failed,
    calls: rows.length,
  };
  fs.mkdirSync(path.dirname(outPath), { recursive: true });
  fs.writeFileSync(outPath, asciiJson(result));
  process.stdout.write(asciiJson(result) + "\n");
  await browser.close();
  if (!result.ok) process.exit(1);
}

run().catch((error) => {
  process.stderr.write(String(error && error.stack ? error.stack : error) + "\n");
  process.exit(2);
});
