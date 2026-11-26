#!/usr/bin/env python3
"""Isolated REQ-01/05 before/after browser checks; all API requests are mocked."""
import argparse
import hashlib
import http.server
import json
import threading
import os
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import traceback
from pathlib import Path
from urllib.parse import urlparse
from playwright.sync_api import sync_playwright, expect

ROOT = Path(__file__).resolve().parents[4]
NEW = ROOT / 'my-ai-erp/frontend'
OLD = ROOT / 'frontend'
SCREENS = ROOT / 'my-ai-erp/docs/delivery/frontend-config/screens'
HISTORICAL_ASSISTANT_SCREENS = ROOT / 'my-ai-erp/docs/delivery/frontend-architecture/screens'
EXPECTED_ASSISTANT_PNG = 'fdfa4a292c9f1aaa267119f78a08130862ac2fc3c42215ae1d717f19469df65f'
HISTORICAL_SCREENS = ROOT / 'my-ai-erp/docs/delivery/frontend-first/screens'
EXPECTED_DASHBOARD_PNG = '72bcf09a33c4d2a8fd49afdfac92f92c96de5999464010bcbb30cb7201b51355'
TOKEN = 'qa-local-only-token'
USER = {'id': 'qa-user', 'username': 'qa', 'displayName': '验收用户', 'tenantId': 'qa-tenant'}
DATA = {
    'sales': {'totalAmount': 125678.5, 'totalOrders': 47, 'totalCustomers': 13, 'growthRate': -12.5},
    'inventory': {'lowStockProducts': 3, 'totalProducts': 120, 'totalValue': 501234.6, 'turnoverRate': 8.5},
    'production': {'totalProductionOrders': 20, 'completionRate': 92.4, 'qualityRate': 98.2},
    'finance': {'netProfit': 35001.23, 'totalRevenue': 200000, 'profitMargin': 17.5, 'cashFlow': 80000, 'totalReceivable': 12345, 'totalPayable': 6789},
    'date': '2026-01-15',
}
METRICS = [('本月销售额','125,678.50','元'),('订单数量','47','单'),('库存预警','3','项'),('活跃客户','13','个'),('生产订单','20','单'),('净利润','35,001.23','元'),('库存总价值','501,234.60','元'),('完工率','92.4','%')]
MENU = ['仪表盘','销售管理','库存管理','采购管理','生产管理','人力资源','财务管理','AI助手']
ENTRY = [('今日关注','今日关注'),('销售趋势','销售趋势分析'),('库存预警','库存预警分析'),('全面分析','全面业务分析')]
REQUEST_BODY = {'salesAmount': 125678.5, 'orderCount': 47, 'inventoryAlerts': 3, 'customerCount': 13, 'recentOrders': '本月订单47单，销售额¥125,678.5，客户13个', 'tenantId': 'qa-tenant'}
RESULTS = []
SERVERS = []


def test(name, fn):
    try:
        value = fn()
        RESULTS.append((name, 'PASS', value or ''))
        print('PASS', name, value or '', flush=True)
    except Exception as exc:
        RESULTS.append((name, 'FAIL', str(exc)))
        print('FAIL', name, str(exc), flush=True)
        traceback.print_exc(limit=2)


def port_free():
    with socket.socket() as sock:
        sock.bind(('127.0.0.1', 0))
        return sock.getsockname()[1]


def copy_tracked(dst):
    raw = subprocess.check_output(['git','-C',str(ROOT),'ls-files','-z','frontend'])
    files = [x.decode('utf-8') for x in raw.split(b'\0') if x]
    assert len(files) == 45, f'expected 45 files: {len(files)}'
    for name in files:
        source = ROOT / name
        target = dst / Path(name).relative_to('frontend')
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, target)
    return files


def compare_files(files):
    changed, missing = [], []
    old_layout = 'frontend/src/components/ErpLayout.jsx'
    moved_layout = NEW / 'src/layouts/ErpLayout.jsx'
    old_nginx = 'frontend/nginx.conf'
    moved_nginx = NEW / 'config/proxy/nginx.conf'
    assert not (NEW / 'nginx.conf').exists(), 'old nginx path still exists'
    assert not (NEW / 'src/components/ErpLayout.jsx').exists(), 'old layout path still exists'
    for name in files:
        old = ROOT / name
        new = moved_layout if name == old_layout else moved_nginx if name == old_nginx else ROOT / 'my-ai-erp' / name
        if not new.is_file():
            missing.append(name)
        elif hashlib.sha256(old.read_bytes()).digest() != hashlib.sha256(new.read_bytes()).digest():
            changed.append(name)
    assert not missing, missing
    assert set(changed) == {
        'frontend/package-lock.json',
        'frontend/Dockerfile',
        'frontend/src/App.jsx',
        'frontend/src/main.jsx',
        'frontend/vite.config.js',
        'frontend/src/pages/DashboardPage.jsx',
        'frontend/src/pages/SalesPage.jsx',
        'frontend/src/pages/PurchasePage.jsx',
        'frontend/src/pages/InventoryPage.jsx',
        'frontend/src/pages/ProductionPage.jsx',
        'frontend/src/pages/HRPage.jsx',
        'frontend/src/pages/FinancePage.jsx',
        'frontend/src/pages/LoginPage.jsx',
        'frontend/src/pages/HomePage.jsx',
        'frontend/src/pages/AIAssistantPage.jsx',
        'frontend/src/components/AISidebar.jsx',
        'frontend/src/components/ApprovalPanel.jsx',
        'frontend/src/components/__tests__/AISidebar.test.jsx',
        'frontend/src/pages/__tests__/InventoryPage.test.jsx',
        'frontend/src/pages/__tests__/PurchasePage.test.jsx',
        'frontend/src/pages/__tests__/SalesPage.test.jsx',
    }, changed
    old_docker = (OLD / 'Dockerfile').read_bytes()
    new_docker = (NEW / 'Dockerfile').read_bytes()
    assert old_docker.count(b'COPY nginx.conf /etc/nginx/conf.d/default.conf') == 1
    assert old_docker.replace(b'COPY nginx.conf /etc/nginx/conf.d/default.conf', b'COPY config/proxy/nginx.conf /etc/nginx/conf.d/default.conf') == new_docker
    old_ai = (OLD / 'src/pages/AIAssistantPage.jsx').read_bytes()
    new_ai = (NEW / 'src/pages/AIAssistantPage.jsx').read_bytes()
    assert old_ai.count(b'../components/ErpLayout') == 1
    assert b"from '../layouts/ErpLayout'" in new_ai
    stale = [str(path.relative_to(NEW)) for path in (NEW / 'src').rglob('*')
             if path.is_file() and path.suffix in {'.jsx', '.js', '.ts', '.tsx'}
             and b'components/ErpLayout' in path.read_bytes()]
    assert not stale, stale
    for page in ('Sales', 'Purchase', 'Inventory'):
        rel = Path('src/pages/__tests__') / (page + 'Page.test.jsx')
        old_lines = (OLD / rel).read_text(encoding='utf-8').splitlines()
        new_text = (NEW / rel).read_text(encoding='utf-8')
        lost = [line.strip() for line in old_lines if 'expect(' in line and line.strip() not in new_text]
        assert not lost, (page, lost)
    return f'{len(files)} files; 24 identical including moved layout and nginx, 21 authorized differences; Docker and AI path changes only; original assertions retained'


def build(tmp, root, index):
    port = port_free()
    out = tmp / f'build-{index}'
    cache = tmp / f'vite-cache-{index}'
    react = (NEW / 'node_modules/@vitejs/plugin-react/dist/index.js').as_uri()
    config = tmp / f'vite-{index}.mjs'
    # No proxy, no app-local cache, normal node_modules/package exports resolution.
    config.write_text(f"import react from {json.dumps(react)};\nexport default {{plugins:[react()],cacheDir:{json.dumps(cache.as_posix())}}};\n",encoding='utf-8')
    vite = NEW / 'node_modules/vite/bin/vite.js'
    cmd=['node',str(vite),'build',str(root),'--config',str(config),'--outDir',out.as_posix(),'--emptyOutDir']
    result=subprocess.run(cmd,cwd=str(ROOT),text=True,encoding='utf-8',errors='replace',capture_output=True,timeout=120)
    if result.returncode:
        raise RuntimeError(f'{index} build failed: {result.stdout[-2000:]} {result.stderr[-4000:]}')
    print('BUILD',index,'exit',result.returncode,'output',out,flush=True)
    return out


def server(root):
    class SPA(http.server.SimpleHTTPRequestHandler):
        def __init__(self,*args,**kwargs):
            super().__init__(*args,directory=str(root),**kwargs)
        def do_GET(self):
            parsed=urlparse(self.path)
            if parsed.path.lower().startswith('/api/'):
                self.send_error(403,'API is never proxied')
                return
            if not (root / parsed.path.lstrip('/')).is_file():
                self.path='/index.html'
            super().do_GET()
        def do_POST(self):
            self.send_error(403,'writes are forbidden')
        def log_message(self,*args):
            pass
    httpd=http.server.ThreadingHTTPServer(('127.0.0.1',0),SPA)
    thread=threading.Thread(target=httpd.serve_forever,daemon=True)
    thread.start()
    SERVERS.append((httpd,thread))
    return f'http://127.0.0.1:{httpd.server_port}'


class BrowserHarness:
    def __init__(self, browser, base, authenticated=True, fallback=False):
        self.base, self.events, self.fallback = base, [], fallback
        self.overview_count = 0
        self.external = []
        self.hold = None
        self.hold_seen = False
        self.aborted_network = []
        self.blocked_writes = []
        self.context = browser.new_context(viewport={'width':1440,'height':1000},color_scheme='light',locale='zh-CN',service_workers='block')
        self.context.route('**/*', self.route)
        if authenticated:
            self.context.add_init_script("localStorage.setItem('token'," + json.dumps(TOKEN) + ");localStorage.setItem('user'," + json.dumps(json.dumps(USER, ensure_ascii=False)) + ");")
        self.page = self.context.new_page()
        self.page.on('requestfailed', lambda req: self.aborted_network.append((req.method, urlparse(req.url).path, req.failure)))
        self.page.set_default_timeout(7000)

    def route(self, route):
        req = route.request
        u = urlparse(req.url)
        same = u.scheme == 'http' and u.netloc == urlparse(self.base).netloc
        if not same:
            self.external.append(req.url)
            return route.abort()
        if u.path.lower().startswith('/api/'):
            event = {'method':req.method,'path':u.path,'authorization':req.headers.get('authorization'),'body':req.post_data}
            self.events.append(event)
            if self.hold and u.path.lower() == self.hold.lower():
                self.hold_seen = True
                # A pending route is fulfilled only by Playwright; nothing is sent onward.
                self.pending_route = route
                return
            if req.method != 'GET' and (req.method,u.path.lower()) not in {('POST','/api/dashboard/refresh-all'),('POST','/api/chat/analyze-dashboard')}:
                self.blocked_writes.append(event)
                return route.abort()
            status, body = 200, {}
            path = u.path.lower()
            if path == '/api/dashboard/overview':
                self.overview_count += 1
                if self.fallback and self.overview_count == 1:
                    status, body = 503, {'error':'synthetic read failure'}
                else:
                    body = DATA
            elif path == '/api/chat/analyze-dashboard':
                body = {'success':True,'analysis':'模拟洞察结果'}
            elif path == '/api/approval/pending':
                body = {'success':True,'data':{'count':0,'items':[]}}
            elif path.startswith('/api/chat/history/'):
                body = {'messages':[]}
            elif path == '/api/chat/conversations':
                body = {'conversations':[]}
            elif path == '/api/dashboard/refresh-all':
                body = {'success':True}
            else:
                body = {'items':[]}
            return route.fulfill(status=status,content_type='application/json',body=json.dumps(body,ensure_ascii=False))
        if req.method not in ('GET','HEAD'):
            self.blocked_writes.append({'method':req.method,'path':u.path})
            return route.abort()
        return route.continue_()

    def open(self, path='/dashboard'):
        self.page.goto(self.base+path, wait_until='networkidle', timeout=45000)

    def close(self):
        if hasattr(self,'pending_route'):
            try:
                self.pending_route.abort()
            except Exception:
                pass
        self.context.close()

    def dashboard_events(self):
        return [(x['method'], x['path']) for x in self.events if x['path'].lower().startswith('/api/dashboard/')]

    def analysis_events(self):
        return [x for x in self.events if x['path'].lower() == '/api/chat/analyze-dashboard']


def screenshot(h, name):
    image = h.page.screenshot(full_page=True,animations='disabled')
    if name.startswith('dashboard-'):
        current = hashlib.sha256(image).hexdigest()
        prior = hashlib.sha256((HISTORICAL_SCREENS / name).read_bytes()).hexdigest()
        assert current == prior == EXPECTED_DASHBOARD_PNG, (name, current, prior)
        print('SCREEN',name,'current == historical',current,flush=True)
    elif name.startswith('assistant-'):
        current = hashlib.sha256(image).hexdigest()
        prior = hashlib.sha256((HISTORICAL_ASSISTANT_SCREENS / name).read_bytes()).hexdigest()
        assert current == prior == EXPECTED_ASSISTANT_PNG, (name, current, prior)
        print('SCREEN',name,'current == historical',current,flush=True)
    elif '--keep-screens' in sys.argv:
        SCREENS.mkdir(parents=True, exist_ok=True)
        (SCREENS / name).write_bytes(image)


def loaded(h):
    h.open()
    expect(h.page.locator('.ant-statistic').first).to_be_visible(timeout=15000)
    expect(h.page.locator('.ant-statistic-content-value').first).to_have_text('125,678.50',timeout=15000)


def values(h):
    stats = h.page.locator('.ant-statistic')
    got = []
    for i in range(stats.count()):
        item = stats.nth(i)
        got.append((item.locator('.ant-statistic-title').inner_text(),item.locator('.ant-statistic-content-value').inner_text(),item.locator('.ant-statistic-content-suffix').inner_text()))
    return got


def parity_visual(browser, old, new):
    a,b = BrowserHarness(browser,old),BrowserHarness(browser,new)
    try:
        loaded(a); loaded(b)
        screenshot(a,'dashboard-before.png'); screenshot(b,'dashboard-after.png')
        va,vb = values(a),values(b)
        assert va == METRICS, f'old metrics {va}'
        assert vb == METRICS, f'new metrics {vb}'
        ma = a.page.locator('.ant-menu .ant-menu-title-content').all_inner_texts()
        mb = b.page.locator('.ant-menu .ant-menu-title-content').all_inner_texts()
        assert ma == mb == MENU, (ma,mb)
        for h in (a,b):
            for s in ['库存概览','生产概览','财务概览','12.5%','产品总数: 120','库存周转率: 8.5%','良品率: 98.2%','利润率: 17.5%']:
                assert h.page.get_by_text(s,exact=False).count() > 0, s
            assert h.dashboard_events() == [('GET','/api/Dashboard/overview')], h.dashboard_events()
            assert not h.external and not h.blocked_writes, (h.external,h.blocked_writes)
        # Full dashboard body text matches even though interaction accessibility has improved.
        assert a.page.locator('body').inner_text() == b.page.locator('body').inner_text()
        return '8 metrics + growth + 3 summaries + 8 menu entries + whole body text; PNG 1440x1000 light, same data'
    finally:
        a.close(); b.close()


def assistant_visual(browser, old, new):
    a,b = BrowserHarness(browser,old),BrowserHarness(browser,new)
    try:
        for h in (a,b):
            h.open('/ai-assistant')
            expect(h.page.get_by_text('AI智能助手',exact=True).first).to_be_visible()
            expect(h.page.get_by_text('您好！我是AI智能助手',exact=False)).to_be_visible()
            assert h.page.locator('.ant-menu .ant-menu-title-content').all_inner_texts() == MENU
            assert not h.external and not h.blocked_writes, (h.external,h.blocked_writes)
        screenshot(a,'assistant-before.png'); screenshot(b,'assistant-after.png')
        assert a.page.locator('body').inner_text() == b.page.locator('body').inner_text()
        return 'same AI assistant body, menu, 1440x1000 light; all APIs mocked'
    finally:
        a.close(); b.close()


def refresh(browser, base):
    h=BrowserHarness(browser,base)
    try:
        loaded(h)
        h.page.get_by_role('button',name='刷新数据').click()
        h.page.wait_for_function("() => !document.querySelector('button.ant-btn-loading')",timeout=10000)
        expected=[('GET','/api/Dashboard/overview'),('POST','/api/Dashboard/refresh-all'),('GET','/api/Dashboard/overview')]
        assert h.dashboard_events()==expected, h.dashboard_events()
        for ev in [x for x in h.events if x['path'].lower().startswith('/api/dashboard/')]:
            assert ev['authorization']=='Bearer '+TOKEN, ev
        return str(h.dashboard_events())
    finally: h.close()


def fallback_case(browser, base):
    h=BrowserHarness(browser,base,fallback=True)
    try:
        loaded(h)
        expected=[('GET','/api/Dashboard/overview'),('POST','/api/Dashboard/refresh-all'),('GET','/api/Dashboard/overview')]
        assert h.dashboard_events()==expected,h.dashboard_events()
        assert h.overview_count==2
        return str(h.dashboard_events())
    finally: h.close()


def analyses(browser, base):
    h=BrowserHarness(browser,base)
    try:
        loaded(h)
        for label,prefix in ENTRY:
            h.page.locator('.ant-card-extra .ant-tag').get_by_text(label,exact=True).click()
            expect(h.page.get_by_text('模拟洞察结果',exact=False)).to_be_visible()
            assert h.page.get_by_text(prefix,exact=False).count() > 0, prefix
        h.page.get_by_role('button',name='AI 智能分析').click()
        expect(h.page.get_by_text('模拟洞察结果',exact=False)).to_be_visible()
        events=h.analysis_events()
        assert len(events)==5, len(events)
        for event in events:
            assert event['method']=='POST' and event['authorization']=='Bearer '+TOKEN, event
            assert json.loads(event['body'])==REQUEST_BODY, event['body']
        return '4 tags + main button; 5 identical intercepted POST payloads and Bearer header'
    finally: h.close()


def keyboard_and_dedupe(browser, base):
    h=BrowserHarness(browser,base)
    try:
        loaded(h)
        for label,key in [('今日关注','Enter'),('销售趋势','Space')]:
            tag=h.page.get_by_role('button',name=label,exact=True)
            tag.focus(); h.page.keyboard.press(key)
            expect(h.page.get_by_text('模拟洞察结果',exact=False)).to_be_visible()
        assert len(h.analysis_events())==2
        h.hold='/api/chat/analyze-dashboard'
        h.page.get_by_role('button',name='库存预警',exact=True).click()
        h.page.wait_for_function("() => document.querySelector('[role=button][aria-disabled=true]') !== null")
        h.page.get_by_role('button',name='全面分析',exact=True).dispatch_event('click')
        h.page.get_by_role('button',name='今日关注',exact=True).dispatch_event('keydown',{'key':'Enter'})
        assert len(h.analysis_events())==3, h.analysis_events()
        assert h.hold_seen
        h.page.get_by_role('menuitem',name='销售管理').click()
        expect(h.page).to_have_url(base+'/sales')
        h.page.wait_for_timeout(100)
        assert len(h.analysis_events())==3
        assert any(path=='/api/chat/analyze-dashboard' for _,path,_ in h.aborted_network), h.aborted_network
        return 'Enter + Space fire; in-flight rapid click/Enter single POST; request aborted on navigation without retry'
    finally: h.close()


def unmount_read(browser, base):
    h=BrowserHarness(browser,base)
    try:
        h.hold='/api/Dashboard/overview'
        h.page.goto(base+'/dashboard',wait_until='domcontentloaded',timeout=45000)
        h.page.wait_for_function("() => document.querySelectorAll('.ant-menu-item').length >= 8",timeout=15000)
        h.page.wait_for_timeout(200)
        assert h.hold_seen
        h.page.get_by_role('menuitem',name='销售管理').click()
        expect(h.page).to_have_url(base+'/sales')
        # The old page must not start fallback refresh on an abandoned read.
        h.page.wait_for_timeout(300)
        assert h.dashboard_events()==[('GET','/api/Dashboard/overview')],h.dashboard_events()
        assert any(path=='/api/Dashboard/overview' for _,path,_ in h.aborted_network), h.aborted_network
        return 'pending overview aborted on navigation; no refresh POST or reread'
    finally: h.close()


def protected_and_navigation(browser, base):
    anon=BrowserHarness(browser,base,False)
    auth=BrowserHarness(browser,base)
    try:
        anon.open('/dashboard'); expect(anon.page).to_have_url(base+'/login')
        assert not anon.dashboard_events(),anon.dashboard_events()
        for route,title in [('sales','销售管理'),('inventory','库存管理'),('purchase','采购管理'),('production','生产管理'),('hr','人力资源'),('finance','财务管理'),('ai-assistant','AI智能助手')]:
            loaded(auth)
            menu={'hr':'人力资源','ai-assistant':'AI助手'}.get(route,title)
            auth.page.get_by_role('menuitem',name=menu).click()
            expect(auth.page).to_have_url(base+'/'+route)
            expect(auth.page.get_by_text(title,exact=True).first).to_be_visible()
        return 'anonymous /dashboard → /login; 7 business/assistant routes reached through menu (mock)'
    finally: anon.close(); auth.close()


def router_boundaries(browser, base):
    anon=BrowserHarness(browser,base,False)
    auth=BrowserHarness(browser,base)
    paths=['/dashboard','/sales','/inventory','/purchase','/production','/hr','/finance','/ai-assistant']
    try:
        for h in (anon,auth):
            h.open('/nonexistent-qa-route')
            expect(h.page).to_have_url(base+'/')
        for path in paths:
            anon.open(path)
            expect(anon.page).to_have_url(base+'/login')
        assert not anon.events, anon.events
        assert not anon.external and not auth.external
        assert not anon.blocked_writes and not auth.blocked_writes
        return 'unknown route → / for anonymous/authenticated; 8 protected routes → /login without token, no API'
    finally:
        anon.close(); auth.close()


def approval(browser, base):
    h=BrowserHarness(browser,base)
    try:
        loaded(h)
        h.page.locator('button').filter(has=h.page.locator('.anticon-robot')).last.click()
        expect(h.page.get_by_text('AI 助手',exact=True)).to_be_visible()
        h.page.locator('button').filter(has=h.page.locator('.anticon-clock-circle')).click()
        expect(h.page.get_by_text('审批面板',exact=True)).to_be_visible()
        expect(h.page.get_by_text('暂无待审批项',exact=True)).to_be_visible()
        assert any(e['path']=='/api/approval/pending' and e['method']=='GET' for e in h.events)
        assert not h.blocked_writes
        return 'floating AI sidebar → approval panel → mocked empty pending list'
    finally: h.close()


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--keep-screens',action='store_true',help='reserve config screenshot output; dashboard and assistant captures are checked against historical PNGs without overwriting')
    parser.parse_args()
    if hasattr(sys.stdout, 'reconfigure'):
        sys.stdout.reconfigure(encoding='utf-8',errors='replace')
        sys.stderr.reconfigure(encoding='utf-8',errors='replace')
    with tempfile.TemporaryDirectory(prefix='qa-dashboard-') as td:
        tmp=Path(td)
        files=copy_tracked(tmp/'old')
        test('REQ-01 file parity: 45 tracked files',lambda:compare_files(files))
        # Windows junction is temporary and points only to the already-installed target dependencies.
        junction=tmp/'old'/'node_modules'
        link=subprocess.run(['cmd','/c','mklink','/J',str(junction),str(NEW/'node_modules')],capture_output=True,text=True,encoding='utf-8',errors='replace')
        if link.returncode: raise RuntimeError('Could not link existing target dependencies: '+link.stderr)
        try:
            old_build=build(tmp,tmp/'old','before')
            new_build=build(tmp,NEW,'after')
            before=server(old_build)
            after=server(new_build)
            print('ENV local mocked servers',before,after,'data_sha256',hashlib.sha256(json.dumps(DATA,ensure_ascii=False,sort_keys=True).encode()).hexdigest(),flush=True)
            with sync_playwright() as p:
                browser=p.chromium.launch(headless=True,args=['--disable-background-networking','--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1'])
                try:
                    print('ENV chromium',browser.version,'viewport 1440x1000 light locale zh-CN',flush=True)
                    test('REQ-05 before/after content and screenshots',lambda:parity_visual(browser,before,after))
                    test('REQ-01 AI assistant layout before/after',lambda:assistant_visual(browser,before,after))
                    test('REQ-01 old unknown and protected routes',lambda:router_boundaries(browser,before))
                    test('REQ-01 new unknown and protected routes',lambda:router_boundaries(browser,after))
                    for name,base in [('before',before),('after',after)]:
                        test('REQ-05 '+name+' manual refresh ordering',lambda b=base:refresh(browser,b))
                        test('REQ-05 '+name+' failed-read fallback',lambda b=base:fallback_case(browser,b))
                        test('REQ-05 '+name+' analysis entries and payload',lambda b=base:analyses(browser,b))
                    test('REQ-05 new keyboard and rapid interaction',lambda:keyboard_and_dedupe(browser,after))
                    test('REQ-05 new read cleanup on navigation',lambda:unmount_read(browser,after))
                    for name,base in [('before',before),('after',after)]:
                        test('REQ-01 '+name+' auth and navigation',lambda b=base:protected_and_navigation(browser,b))
                        test('REQ-01 '+name+' original approval entry',lambda b=base:approval(browser,b))
                finally: browser.close()
        finally:
            for httpd,thread in SERVERS:
                port=httpd.server_port
                httpd.shutdown()
                httpd.server_close()
                thread.join(timeout=8)
                print('CLEANUP static server',port,'thread_alive',thread.is_alive(),flush=True)
            if junction.exists():
                os.rmdir(junction)
                print('CLEANUP temporary dependency junction removed',flush=True)
    passed=sum(1 for _,s,_ in RESULTS if s=='PASS')
    failed=sum(1 for _,s,_ in RESULTS if s=='FAIL')
    print(f'RESULT {passed} passed, {failed} failed; temporary copy/cache removed',flush=True)
    return 1 if failed else 0

if __name__=='__main__':
    sys.exit(main())
