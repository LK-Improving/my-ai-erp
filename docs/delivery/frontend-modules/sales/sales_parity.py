#!/usr/bin/env python3
"""Isolated old/new sales parity checks. Every API is intercepted before navigation."""
import importlib.util
import json
import os
import subprocess
import sys
import tempfile
import traceback
from pathlib import Path
from urllib.parse import urlparse
from playwright.sync_api import sync_playwright, expect

ROOT=Path(__file__).resolve().parents[5]
BASE=ROOT/'my-ai-erp/docs/delivery/frontend-first/dashboard_parity.py'
spec=importlib.util.spec_from_file_location('dashboard_parity',BASE)
qa=importlib.util.module_from_spec(spec)
sys.dont_write_bytecode=True
spec.loader.exec_module(qa)
OUT=ROOT/'my-ai-erp/docs/delivery/frontend-modules/sales'
ORDERS=[
 {'id':'order-a','orderNumber':'SO-TEST-001','customerId':'customer-a','customerName':'甲客户','netAmount':600,'grossMargin':75,'status':'Approved','orderDate':'2026-01-10','items':[{'productId':'product-a','productName':'测试产品','quantity':3,'unitPrice':25,'lineTotal':75}]},
 {'id':'order-b','orderNumber':'SO-TEST-002','customerId':'customer-b','customerName':'乙客户','netAmount':400,'grossMargin':30,'status':'Draft','orderDate':'2026-01-11','items':[]}
]
CUSTOMERS=[{'id':'customer-a','customerCode':'C-A','customerName':'甲客户','contactPerson':'测试甲','contactPhone':'123456','level':'A','status':'Active'}, {'id':'customer-b','customerCode':'C-B','customerName':'乙客户','level':'B','status':'Active'}]
PRODUCTS=[{'id':'product-a','productCode':'P-A','productName':'测试产品','category':'样品','unit':'件','standardPrice':25}]
RESULTS=[]

class SalesHarness(qa.BrowserHarness):
    def __init__(self,browser,base,mode='ok'):
        self.mode=mode
        super().__init__(browser,base,authenticated=False)
        self.context.add_init_script("if (!sessionStorage.getItem('qa-init')) {localStorage.setItem('token'," + json.dumps(qa.TOKEN) + ");localStorage.setItem('user'," + json.dumps(json.dumps(qa.USER,ensure_ascii=False)) + ");sessionStorage.setItem('qa-init','1')}")

    def route(self,route):
        req=route.request
        u=urlparse(req.url)
        if u.scheme=='http' and u.netloc==urlparse(self.base).netloc and u.path.lower().startswith('/api/'):
            ev={'method':req.method,'path':u.path,'query':u.query,'authorization':req.headers.get('authorization'),'content-type':req.headers.get('content-type'),'body':req.post_data}
            self.events.append(ev)
            p=u.path.lower()
            if p=='/api/salesorder' and req.method=='GET':
                if self.mode=='401': return route.fulfill(status=401,content_type='application/json',body='{}')
                if self.mode=='503': return route.fulfill(status=503,content_type='application/json',body=json.dumps({'message':'模拟读取失败'},ensure_ascii=False))
                payload=ORDERS
            elif p=='/api/customer' and req.method=='GET': payload={'items':CUSTOMERS}
            elif p=='/api/product' and req.method=='GET': payload=PRODUCTS
            elif p=='/api/salesorder' and req.method=='POST':
                if self.mode=='write-fail': return route.fulfill(status=400,content_type='application/json',body=json.dumps({'message':'模拟订单拒绝'},ensure_ascii=False))
                payload={'success':True,'id':'simulated-only'}
            elif p.startswith('/api/salesorder/') and req.method=='POST': payload={'success':True}
            elif p=='/api/chat/analyze-dashboard' and req.method=='POST': payload={'analysis':'模拟销售分析'}
            elif p=='/api/approval/pending': payload={'success':True,'data':{'count':0,'items':[]}}
            elif p.startswith('/api/chat/history/'): payload={'messages':[]}
            else:
                if req.method!='GET':
                    self.blocked_writes.append(ev)
                    return route.abort()
                payload={'items':[]}
            return route.fulfill(status=200,content_type='application/json',body=json.dumps(payload,ensure_ascii=False))
        return super().route(route)

def check(name,fn):
    try:
        v=fn()
        RESULTS.append((name,'PASS'))
        print('PASS',name,v or '',flush=True)
    except Exception as e:
        RESULTS.append((name,'FAIL'))
        print('FAIL',name,str(e),flush=True)
        traceback.print_exc(limit=3)

def ready(h):
    h.open('/sales')
    expect(h.page.get_by_text('SO-TEST-001',exact=True)).to_be_visible()
    expect(h.page.get_by_text('SO-TEST-002',exact=True)).to_be_visible()
    reads={(e['method'],e['path'],e['query']) for e in h.events if e['path'] in ('/api/SalesOrder','/api/Customer','/api/Product')}
    assert reads=={('GET','/api/SalesOrder',''),('GET','/api/Customer','pageSize=200'),('GET','/api/Product','')},reads
    assert all(e['authorization']=='Bearer '+qa.TOKEN for e in h.events if e['path'] in ('/api/SalesOrder','/api/Customer','/api/Product'))

def parity(browser,old,new):
    a,b=SalesHarness(browser,old),SalesHarness(browser,new)
    try:
        for h in (a,b):
            ready(h)
            expect(h.page.get_by_text('销售额',exact=True)).to_be_visible()
            h.page.screenshot(path=str(OUT/('sales-before.png' if h is a else 'sales-after.png')),full_page=True,animations='disabled')
            h.page.get_by_placeholder('搜索订单号/客户').fill('乙客户')
            expect(h.page.get_by_text('SO-TEST-002',exact=True)).to_be_visible()
            expect(h.page.get_by_text('SO-TEST-001',exact=True)).to_have_count(0)
            h.page.get_by_placeholder('搜索订单号/客户').fill('')
            expect(h.page.get_by_text('SO-TEST-001',exact=True)).to_be_visible()
            row=h.page.get_by_role('row').filter(has_text='SO-TEST-001')
            row.locator('.ant-table-row-expand-icon').click()
            expect(h.page.get_by_text('测试产品',exact=True)).to_be_visible()
            detail=h.page.locator('.ant-table-expanded-row').filter(has_text='测试产品')
            expect(detail.get_by_text('¥75',exact=True)).to_be_visible()
            h.page.get_by_role('tab',name='客户管理').click()
            expect(h.page.get_by_text('C-A',exact=True)).to_be_visible()
            expect(h.page.get_by_text('测试甲',exact=True)).to_be_visible()
            assert not h.external and not h.blocked_writes
        assert a.page.locator('body').inner_text()==b.page.locator('body').inner_text()
        return 'same list/filter/detail/customer tab + URL/query/Bearer; real PNG before/after'
    finally: a.close();b.close()

def blank_form(h):
    h.page.get_by_role('button',name='新建订单').click()
    dialog=h.page.get_by_role('dialog')
    expect(dialog).to_be_visible()
    dialog.get_by_role('button',name='确 定').click()
    expect(dialog.get_by_text('请选择客户')).to_be_visible()
    expect(dialog.get_by_text('请选择产品')).to_be_visible()
    assert not [e for e in h.events if e['method']=='POST']
    return dialog

def fill_form(h,dialog):
    dialog.get_by_label('客户',exact=True).click()
    h.page.get_by_title('甲客户',exact=True).click()
    dialog.get_by_label('产品',exact=True).click()
    h.page.get_by_title('测试产品 (P-A)',exact=True).click()
    dialog.get_by_label('数量',exact=True).fill('3')
    expect(dialog.get_by_label('单价',exact=True)).to_have_value('25.00')

def create(browser,base,fail):
    h=SalesHarness(browser,base,'write-fail' if fail else 'ok')
    try:
        ready(h)
        dialog=blank_form(h)
        fill_form(h,dialog)
        dialog.get_by_role('button',name='确 定').click()
        if fail:
            expect(h.page.get_by_text('创建失败: 模拟订单拒绝',exact=True)).to_be_visible()
            expect(dialog).to_be_visible()
        else:
            expect(h.page.get_by_text('销售订单已创建',exact=True)).to_be_visible()
            expect(dialog).to_be_hidden()
        writes=[e for e in h.events if e['path']=='/api/SalesOrder' and e['method']=='POST']
        assert len(writes)==1,writes
        e=writes[0]
        assert e['authorization']=='Bearer '+qa.TOKEN and e['content-type']=='application/json',e
        assert json.loads(e['body'])=={'customerId':'customer-a','salesPerson':'验收用户','submitForApproval':True,'items':[{'productId':'product-a','quantity':3,'unitPrice':25,'discount':0}]},e['body']
        gets=[e for e in h.events if e['path']=='/api/SalesOrder' and e['method']=='GET']
        assert len(gets)==(1 if fail else 2),gets
        assert not h.external and not h.blocked_writes
        return 'blank validation; intercepted single POST body/auth; '+('400 keeps form and no reload' if fail else 'success closes form and reloads once')
    finally:h.close()

def action(browser,base):
    h=SalesHarness(browser,base)
    try:
        ready(h)
        h.page.get_by_role('row').filter(has_text='SO-TEST-002').get_by_role('button',name='提交').click()
        expect(h.page.get_by_text('提交审批成功',exact=True)).to_be_visible()
        writes=[e for e in h.events if e['path']=='/api/SalesOrder/order-b/submit']
        assert len(writes)==1 and writes[0]['method']=='POST' and writes[0]['authorization']=='Bearer '+qa.TOKEN,writes
        return 'submit action mocked once with Bearer; success message'
    finally:h.close()

def failed_read(browser,base,mode):
    h=SalesHarness(browser,base,mode)
    try:
        h.open('/sales')
        if mode=='401':
            expect(h.page).to_have_url(base+'/login')
            assert h.page.evaluate("() => localStorage.getItem('token')") is None
            assert h.page.evaluate("() => localStorage.getItem('user')") is None
        else:
            expect(h.page.get_by_text('加载销售数据失败: 模拟读取失败',exact=True)).to_be_visible()
            expect(h.page.get_by_text('SO-TEST-001',exact=True)).to_have_count(0)
        return 'mock '+mode+'; no real API'
    finally:h.close()

def main():
    if hasattr(sys.stdout,'reconfigure'):
        sys.stdout.reconfigure(encoding='utf-8',errors='replace');sys.stderr.reconfigure(encoding='utf-8',errors='replace')
    with tempfile.TemporaryDirectory(prefix='qa-sales-') as td:
        tmp=Path(td)
        qa.copy_tracked(tmp/'old')
        junction=tmp/'old'/'node_modules'
        link=subprocess.run(['cmd','/c','mklink','/J',str(junction),str(qa.NEW/'node_modules')],capture_output=True,text=True,encoding='utf8',errors='replace')
        if link.returncode: raise RuntimeError(link.stderr)
        try:
            before=qa.server(qa.build(tmp,tmp/'old','sales-before'))
            after=qa.server(qa.build(tmp,qa.NEW,'sales-after'))
            with sync_playwright() as p:
                browser=p.chromium.launch(headless=True,args=['--disable-background-networking','--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1'])
                try:
                    print('ENV chromium',browser.version,'viewport 1440x1000 light; servers',before,after,flush=True)
                    check('before/after sales display and screenshots',lambda:parity(browser,before,after))
                    for name,base in [('before',before),('after',after)]:
                        check(name+' create success',lambda b=base:create(browser,b,False))
                        check(name+' create failure',lambda b=base:create(browser,b,True))
                        check(name+' order submit',lambda b=base:action(browser,b))
                        check(name+' read 503',lambda b=base:failed_read(browser,b,'503'))
                        check(name+' read 401',lambda b=base:failed_read(browser,b,'401'))
                finally:browser.close()
        finally:
            for httpd,thread in qa.SERVERS:
                port=httpd.server_port;httpd.shutdown();httpd.server_close();thread.join(timeout=8)
                print('CLEANUP static server',port,'thread_alive',thread.is_alive(),flush=True)
            if junction.exists():os.rmdir(junction);print('CLEANUP junction removed',flush=True)
    passed=sum(s=='PASS' for _,s in RESULTS);failed=len(RESULTS)-passed
    print('RESULT',passed,'passed,',failed,'failed; temporary build/copy removed',flush=True)
    return 1 if failed else 0
if __name__=='__main__':sys.exit(main())
