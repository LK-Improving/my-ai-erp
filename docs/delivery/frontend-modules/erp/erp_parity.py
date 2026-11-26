#!/usr/bin/env python3
"""Isolated ERP before/after browser checks; no real API requests."""
import importlib.util,json,os,subprocess,sys,tempfile,traceback
from pathlib import Path
from urllib.parse import urlparse
from playwright.sync_api import sync_playwright,expect
ROOT=Path(__file__).resolve().parents[5]
spec=importlib.util.spec_from_file_location('parity',ROOT/'my-ai-erp/docs/delivery/frontend-first/dashboard_parity.py')
qa=importlib.util.module_from_spec(spec);sys.dont_write_bytecode=True;spec.loader.exec_module(qa)
OUT=ROOT/'my-ai-erp/docs/delivery/frontend-modules/erp'
PRODUCTS=[{'id':'p1','productName':'验收产品','productCode':'P1','costPrice':5,'standardPrice':10}]
SUPPLIERS=[{'id':'s1','supplierName':'验收供应商','supplierCode':'S1','level':1}]
DATA={
 '/api/purchaseorder':[{'id':'po1','orderNo':'PO-QA-001','supplier':{'supplierName':'验收供应商'},'totalAmount':30,'status':0}],
 '/api/supplier':SUPPLIERS,
 '/api/inventorytransaction':[{'id':'t1','productId':'p1','quantity':12.3,'type':0,'product':{'productName':'验收产品'},'warehouse':{'warehouseName':'测试仓'}},{'id':'t2','productId':'p1','quantity':-2.8,'type':1,'product':{'productName':'验收产品'},'warehouse':{'warehouseName':'测试仓'}}],
 '/api/productionorder':[{'id':'pr1','orderNo':'PROD-QA','product':{'productName':'验收产品'},'plannedQuantity':9,'status':0}],
 '/api/bom':[{'id':'b1','bomCode':'BOM-QA','bomName':'验收BOM','version':'v1','isActive':True}],
 '/api/employee':[{'id':'e1','employeeCode':'EMP-QA','name':'验收员工','departmentId':'d1','department':{'departmentName':'验收部门'},'status':0}],
 '/api/department':[{'id':'d1','departmentName':'验收部门','departmentCode':'DEP-QA','manager':'测试主管'}],
 '/api/attendance':[{'id':'a1','employee':{'name':'验收员工'},'attendanceDate':'2026-01-01','checkInTime':'09:00','status':0}],
 '/api/invoice':[{'id':'i1','invoiceNo':'INV-QA','totalAmount':20,'status':0}],
 '/api/expense':[{'id':'x1','expenseNo':'EXP-QA','description':'测试费用','amount':10,'status':1}],
 '/api/payment':[{'id':'y1','paymentNo':'PAY-QA','referenceNo':'REF-QA','amount':5}],
}
RESULT=[]
class Harness(qa.BrowserHarness):
 def __init__(self,browser,base,auth=True,mode='ok',threshold=False):
  self.mode=mode;self.threshold=threshold
  super().__init__(browser,base,authenticated=False)
  if auth:self.context.add_init_script("if(!sessionStorage.getItem('qa-init')){localStorage.setItem('token',"+json.dumps(qa.TOKEN)+");localStorage.setItem('user',"+json.dumps(json.dumps(qa.USER,ensure_ascii=False))+");sessionStorage.setItem('qa-init','1')}")
 def route(self,route):
  req=route.request;u=urlparse(req.url)
  if u.scheme=='http' and u.netloc==urlparse(self.base).netloc and u.path.lower().startswith('/api/'):
   e={'method':req.method,'path':u.path,'query':u.query,'authorization':req.headers.get('authorization'),'body':req.post_data};self.events.append(e);p=u.path.lower()
   if p=='/api/auth/login' and req.method=='POST':
    if self.mode=='login-fail':return route.fulfill(status=401,content_type='application/json',body=json.dumps({'success':False,'message':'模拟登录失败'},ensure_ascii=False))
    payload={'success':True,'data':{'token':qa.TOKEN,'user':qa.USER}}
   elif p=='/api/purchaseorder' and req.method=='POST':payload={'success':True,'data':{} if self.mode=='missing-id' else {'id':'created-1'}}
   elif p=='/api/purchaseorder/created-1/submit' and req.method=='POST':
    if self.mode=='submit-fail':return route.fulfill(status=503,content_type='application/json',body=json.dumps({'message':'模拟提交失败'},ensure_ascii=False))
    payload={'success':True}
   elif p=='/api/product' and req.method=='GET':payload=[{**x,**({'safetyStockLevel':20} if self.threshold else {})} for x in PRODUCTS]
   elif p in DATA and req.method=='GET':payload=DATA[p]
   elif p=='/api/dashboard/overview' and req.method=='GET':payload=qa.DATA
   elif p=='/api/chat/history/' and req.method=='GET':payload={'messages':[]}
   elif req.method=='GET':payload={'items':[]}
   else:self.blocked_writes.append(e);return route.abort()
   return route.fulfill(status=200,content_type='application/json',body=json.dumps(payload,ensure_ascii=False))
  return super().route(route)
def test(name,fn):
 try:v=fn();RESULT.append((name,True));print('PASS',name,v or '',flush=True)
 except Exception as e:RESULT.append((name,False));print('FAIL',name,str(e),flush=True);traceback.print_exc(limit=3)
def shot(h,name):
 h.page.screenshot(path=str(OUT/name),full_page=True,animations='disabled')
 if name in ('purchase-before.png','purchase-after.png'):h.page.screenshot(path=str(OUT/name.replace('purchase-','missing-id-')),full_page=True,animations='disabled')
def visual(browser,old,new):
 for route in ['purchase','inventory','production','hr','finance','login','home']:
  a,b=Harness(browser,old,auth=route not in ('login','home')),Harness(browser,new,auth=route not in ('login','home'))
  try:
   path='/' if route=='home' else '/'+route
   for h in (a,b):
    h.open(path)
    if route=='purchase':expect(h.page.get_by_text('PO-QA-001',exact=True)).to_be_visible()
    if route=='inventory':expect(h.page.get_by_text('验收产品',exact=True)).to_be_visible()
    if route=='production':expect(h.page.get_by_text('PROD-QA',exact=True)).to_be_visible()
    if route=='hr':expect(h.page.get_by_text('EMP-QA',exact=True)).to_be_visible()
    if route=='finance':expect(h.page.get_by_text('INV-QA',exact=True)).to_be_visible()
    if route=='login':expect(h.page.get_by_placeholder('用户名')).to_be_visible()
    if route=='home':expect(h.page.get_by_text('下一代智能ERP系统')).to_be_visible()
   shot(a,route+'-before.png');shot(b,route+'-after.png')
   assert a.page.locator('body').inner_text()==b.page.locator('body').inner_text(),route
  finally:a.close();b.close()
 return '7 pages same fixtures, viewport and theme; 14 PNGs'
def purchase(browser,base,mode,new):
 h=Harness(browser,base,mode=mode)
 try:
  h.open('/purchase');expect(h.page.get_by_text('PO-QA-001',exact=True)).to_be_visible()
  h.page.get_by_role('button',name='新建采购订单').click();d=h.page.get_by_role('dialog');expect(d).to_be_visible()
  d.get_by_label('供应商').click();h.page.get_by_title('验收供应商',exact=True).click()
  d.get_by_role('combobox').nth(1).click();h.page.get_by_title('验收产品',exact=True).click()
  d.get_by_placeholder('数量').fill('3');d.get_by_title('仅保存草稿',exact=True).click();h.page.get_by_title('创建并提交审批',exact=True).click()
  d.get_by_role('button',name='确 定').click()
  if mode=='missing-id':
   expect(h.page.get_by_text('订单已创建，但未提交审批' if new else '采购订单已创建并提交审批',exact=True)).to_be_visible()
   h.page.screenshot(path=str(OUT/('missing-id-after.png' if new else 'missing-id-before.png')),full_page=True,animations='disabled')
  elif mode=='submit-fail':expect(h.page.get_by_text('创建失败: 模拟提交失败',exact=True)).to_be_visible()
  else:expect(h.page.get_by_text('采购订单已创建并提交审批',exact=True)).to_be_visible()
  writes=[e for e in h.events if e['method']=='POST']
  expected=['/api/PurchaseOrder']+([] if mode=='missing-id' else ['/api/PurchaseOrder/created-1/submit'])
  assert [e['path'] for e in writes]==expected,writes
  assert all(e['authorization']=='Bearer '+qa.TOKEN for e in writes)
  assert json.loads(writes[0]['body'])=={'supplierId':'s1','items':[{'productId':'p1','quantity':3,'unitPrice':5,'taxRate':0}]},writes[0]
  return mode+' intercepted '+str(expected)
 finally:h.close()
def inventory(browser,base,threshold):
 h=Harness(browser,base,threshold=threshold)
 try:
  h.open('/inventory');row=h.page.get_by_role('row').filter(has_text='验收产品');expect(row).to_be_visible()
  assert '10' in row.inner_text() and '50' in row.inner_text(),row.inner_text()
  expect(row.get_by_text('低库存' if threshold else '正常',exact=True)).to_be_visible()
  h.page.get_by_role('tab',name='库存预警').click()
  if threshold:expect(h.page.get_by_role('tabpanel',name='库存预警').get_by_text('验收产品')).to_be_visible()
  else:expect(h.page.get_by_role('tabpanel',name='库存预警').get_by_text('验收产品')).to_have_count(0)
  h.page.get_by_role('tab',name='出入库记录').click();expect(h.page.get_by_text('2.8',exact=True)).to_be_visible()
  return '12.3 + (-2.8) rounded 10, value 50; '+('synthetic threshold 20' if threshold else 'no threshold')
 finally:h.close()
def entities(browser,base,route,tabs,paths):
 h=Harness(browser,base)
 try:
  h.open('/'+route)
  for tab,text in tabs:
   h.page.get_by_role('tab',name=tab).click();expect(h.page.get_by_text(text,exact=True)).to_be_visible()
  req={(e['path'],e['query']) for e in h.events if e['method']=='GET'}
  assert all((p,'pageSize=200') in req for p in paths),req
  assert all(e['authorization']=='Bearer '+qa.TOKEN for e in h.events if e['path'] in paths)
  return str(paths)+' tabs '+str([x[0] for x in tabs])
 finally:h.close()
def auth(browser,base,fail):
 h=Harness(browser,base,auth=False,mode='login-fail' if fail else 'ok')
 try:
  h.open('/');h.page.get_by_role('button',name='登录',exact=True).click();expect(h.page).to_have_url(base+'/login')
  h.page.get_by_placeholder('用户名').fill('qa');h.page.get_by_placeholder('密码').fill('local-only');h.page.locator('form button[type=submit]').click()
  if fail:expect(h.page.get_by_text('模拟登录失败')).to_be_visible();expect(h.page).to_have_url(base+'/login')
  else:expect(h.page).to_have_url(base+'/dashboard',timeout=10000);assert h.page.evaluate("() => localStorage.getItem('token')")==qa.TOKEN
  writes=[e for e in h.events if e['path']=='/api/auth/login'];assert len(writes)==1 and json.loads(writes[0]['body'])=={'username':'qa','password':'local-only'}
  return 'home → login '+('failure' if fail else 'success → dashboard')
 finally:h.close()
def main():
 if hasattr(sys.stdout,'reconfigure'):sys.stdout.reconfigure(encoding='utf-8',errors='replace');sys.stderr.reconfigure(encoding='utf-8',errors='replace')
 with tempfile.TemporaryDirectory(prefix='qa-erp-') as td:
  tmp=Path(td);qa.copy_tracked(tmp/'old');junction=tmp/'old'/'node_modules';r=subprocess.run(['cmd','/c','mklink','/J',str(junction),str(qa.NEW/'node_modules')],capture_output=True,text=True,encoding='utf8',errors='replace');assert r.returncode==0,r.stderr
  try:
   old=qa.server(qa.build(tmp,tmp/'old','erp-before'));new=qa.server(qa.build(tmp,qa.NEW,'erp-after'))
   with sync_playwright() as p:
    browser=p.chromium.launch(headless=True,args=['--disable-background-networking','--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1'])
    try:
     print('ENV',browser.version,old,new,'1440x1000 light',flush=True)
     test('seven page before/after screenshots',lambda:visual(browser,old,new))
     for name,base,isnew in [('before',old,False),('after',new,True)]:
      for mode in ['ok','missing-id','submit-fail']:test(name+' purchase '+mode,lambda b=base,m=mode,n=isnew:purchase(browser,b,m,n))
      for threshold in [False,True]:test(name+' inventory threshold='+str(threshold),lambda b=base,t=threshold:inventory(browser,b,t))
      test(name+' production entities',lambda b=base:entities(browser,b,'production',[('生产订单','PROD-QA'),('BOM管理','BOM-QA')],['/api/ProductionOrder','/api/Bom']))
      test(name+' HR entities',lambda b=base:entities(browser,b,'hr',[('员工管理','EMP-QA'),('部门管理','DEP-QA'),('考勤记录','09:00')],['/api/Employee','/api/Department','/api/Attendance']))
      test(name+' finance entities',lambda b=base:entities(browser,b,'finance',[('发票管理','INV-QA'),('费用管理','EXP-QA'),('付款管理','PAY-QA')],['/api/Invoice','/api/Expense','/api/Payment']))
      for failure in [False,True]:test(name+' login failure='+str(failure),lambda b=base,f=failure:auth(browser,b,f))
    finally:browser.close()
  finally:
   for httpd,thread in qa.SERVERS:
    port=httpd.server_port;httpd.shutdown();httpd.server_close();thread.join(timeout=8);print('CLEANUP server',port,'thread_alive',thread.is_alive(),flush=True)
   if junction.exists():os.rmdir(junction);print('CLEANUP junction removed',flush=True)
 passed=sum(x[1] for x in RESULT);failed=len(RESULT)-passed;print('RESULT',passed,'passed,',failed,'failed; temporary builds/copy removed',flush=True);return int(failed>0)
if __name__=='__main__':sys.exit(main())
