#!/usr/bin/env python3
"""Old/new assistant and approval browser checks; all network APIs are intercepted."""
import importlib.util,json,os,subprocess,sys,tempfile,traceback
from pathlib import Path
from urllib.parse import urlparse
from playwright.sync_api import sync_playwright,expect
ROOT=Path(__file__).resolve().parents[5];OUT=ROOT/'my-ai-erp/docs/delivery/frontend-modules/assistant'
spec=importlib.util.spec_from_file_location('qa',ROOT/'my-ai-erp/docs/delivery/frontend-first/dashboard_parity.py');qa=importlib.util.module_from_spec(spec);sys.dont_write_bytecode=True;spec.loader.exec_module(qa)
RESULT=[]
class Harness(qa.BrowserHarness):
 def __init__(self,browser,base,mode='ok'):
  self.mode=mode;self.sessions=[{'conversationId':'hist-1','title':'历史会话','updatedAt':'2026-01-01T00:00:00Z'}];self.approvals=[{'id':'a1','toolName':'模拟工具','status':0,'createdAt':'2026-01-01T00:00:00Z','requestedBy':'测试用户','parameters':{'order':'QA'}}]
  super().__init__(browser,base)
 def route(self,route):
  req=route.request;u=urlparse(req.url)
  if u.scheme=='http' and u.netloc==urlparse(self.base).netloc and u.path.lower().startswith('/api/'):
   e={'method':req.method,'path':u.path,'query':u.query,'authorization':req.headers.get('authorization'),'body':req.post_data};self.events.append(e);p=u.path.lower()
   if p=='/api/chat/stream' and req.method=='POST':
    if self.mode=='hold':self.pending_route=route;self.hold_seen=True;return
    if self.mode=='stream-error':body='data: {"type":"error","message":"模拟流错误"}\n\n'
    else:body='data: {"type":"meta","conversationId":"stream-1"}\n\ndata: {"type":"content","content":"模拟"}\n\ndata: {"type":"content","content":"回复"}\n\ndata: {"type":"done"}\n\n'
    return route.fulfill(status=200,content_type='text/event-stream',body=body)
   if p=='/api/chat/conversations' and req.method=='GET':payload={'sessions':self.sessions}
   elif p=='/api/chat/conversations' and req.method=='POST':self.sessions.append({'conversationId':'new-1','title':'新对话'});payload={'session':{'conversationId':'new-1'}}
   elif p=='/api/chat/conversations/hist-1' and req.method=='PUT':self.sessions[0]['title']=json.loads(req.post_data)['title'];payload={'success':True}
   elif p=='/api/chat/conversations/hist-1' and req.method=='DELETE':self.sessions=[x for x in self.sessions if x['conversationId']!='hist-1'];payload={'success':True}
   elif p.startswith('/api/chat/history/'):payload={'messages':[{'role':'assistant','content':'模拟历史消息'}] if p.endswith('/hist-1') else []}
   elif p=='/api/approval/pending':payload={'items':self.approvals,'count':len(self.approvals)}
   elif p in ('/api/approval/a1/approve','/api/approval/a1/reject') and req.method=='POST':
    if self.mode=='approval-fail':return route.fulfill(status=503,content_type='application/json',body=json.dumps({'message':'模拟审批失败'},ensure_ascii=False))
    self.approvals=[];payload={'success':True}
   elif p=='/api/dashboard/overview':payload=qa.DATA
   elif req.method=='GET':payload={'items':[]}
   else:self.blocked_writes.append(e);return route.abort()
   return route.fulfill(status=200,content_type='application/json',body=json.dumps(payload,ensure_ascii=False))
  return super().route(route)
def test(n,fn):
 try:v=fn();RESULT.append((n,True));print('PASS',n,v or '',flush=True)
 except Exception as e:RESULT.append((n,False));print('FAIL',n,str(e),flush=True);traceback.print_exc(limit=8)
def side(h):
 h.open('/dashboard');h.page.locator('button').filter(has=h.page.locator('.anticon-robot')).last.click();expect(h.page.get_by_text('AI 助手',exact=True)).to_be_visible()
def full_stream(browser,base,mode):
 h=Harness(browser,base,mode)
 try:
  h.open('/ai-assistant');expect(h.page.get_by_text('历史会话',exact=True)).to_be_visible();expect(h.page.get_by_text('您好！我是AI智能助手',exact=False)).to_be_visible();h.page.get_by_placeholder('输入您的问题... (Enter 发送, Shift+Enter 换行)').fill('测试问题');h.page.get_by_placeholder('输入您的问题... (Enter 发送, Shift+Enter 换行)').press('Enter')
  expect(h.page.get_by_text('模拟流错误' if mode=='stream-error' else '模拟回复',exact=False)).to_be_visible()
  e=[e for e in h.events if e['path']=='/api/chat/stream'];assert len(e)==1 and e[0]['authorization']=='Bearer '+qa.TOKEN and json.loads(e[0]['body'])['message']=='测试问题'
  return mode+' stream intercepted'
 finally:h.close()
def sidebar_stream(browser,base,mode):
 h=Harness(browser,base,mode)
 try:
  side(h);h.page.get_by_placeholder('输入问题... (Enter 发送)').fill('侧栏问题');h.page.get_by_placeholder('输入问题... (Enter 发送)').press('Enter')
  if mode=='hold':
   h.page.locator('button').filter(has=h.page.locator('.anticon-clear')).click()
   expect(h.page.get_by_text('新对话已开始',exact=False)).to_be_visible()
   h.page.wait_for_timeout(200);assert h.hold_seen and any(p=='/api/chat/stream' for _,p,_ in h.aborted_network),h.aborted_network
  else:expect(h.page.get_by_text('模拟流错误' if mode=='stream-error' else '模拟回复',exact=False)).to_be_visible()
  assert len([e for e in h.events if e['path']=='/api/chat/stream'])==1
  return mode+' stream intercepted'
 finally:h.close()
def sessions(browser,base):
 h=Harness(browser,base)
 try:
  h.open('/ai-assistant');h.page.get_by_text('历史会话',exact=True).click();expect(h.page.get_by_text('模拟历史消息')).to_be_visible()
  row=h.page.locator('.ant-list-item').filter(has_text='历史会话');row.locator('button').filter(has=h.page.locator('.anticon-edit')).click();h.page.locator('.ant-list-item input').fill('更名会话');h.page.locator('.ant-list-item input').press('Enter');expect(h.page.get_by_text('更名会话',exact=True)).to_be_visible()
  row=h.page.locator('.ant-list-item').filter(has_text='更名会话');row.locator('button').filter(has=h.page.locator('.anticon-delete')).click();expect(h.page.get_by_text('确定删除此会话？')).to_be_visible();h.page.locator('.ant-popconfirm-buttons button').first.click();assert not any(e['method']=='DELETE' for e in h.events)
  row.locator('button').filter(has=h.page.locator('.anticon-delete')).click();h.page.locator('.ant-popconfirm-buttons button').last.click();expect(h.page.get_by_text('更名会话',exact=True)).to_have_count(0)
  h.page.get_by_role('button',name='新对话').click();expect(h.page.get_by_text('新对话已开始',exact=False)).to_be_visible()
  for method,path in [('GET','/api/chat/history/hist-1'),('PUT','/api/chat/conversations/hist-1'),('DELETE','/api/chat/conversations/hist-1'),('POST','/api/chat/conversations')]:assert any(e['method']==method and e['path']==path for e in h.events),(method,path,h.events)
  return 'history, rename, deletion confirmation cancel/confirm, create'
 finally:h.close()
def approval(browser,base,action,fail):
 h=Harness(browser,base,'approval-fail' if fail else 'ok')
 try:
  side(h);h.page.locator('button').filter(has=h.page.locator('.anticon-clock-circle')).click();expect(h.page.get_by_text('模拟工具',exact=True)).to_be_visible()
  h.page.get_by_placeholder('审批意见（可选）').fill('测试意见');h.page.get_by_role('button',name='批准并执行' if action=='approve' else '拒绝').click()
  expect(h.page.get_by_text('模拟审批失败' if fail else ('已批准' if action=='approve' else '已拒绝'),exact=True)).to_be_visible()
  writes=[e for e in h.events if e['path']=='/api/approval/a1/'+action];assert len(writes)==1 and writes[0]['authorization']=='Bearer '+qa.TOKEN and json.loads(writes[0]['body'])=={'approver':'qa','comment':'测试意见'},writes
  if fail:expect(h.page.get_by_text('模拟工具',exact=True)).to_be_visible()
  else:expect(h.page.get_by_text('暂无待审批项',exact=True)).to_be_visible()
  return action+(' failed' if fail else ' success')+' mocked POST'
 finally:h.close()
def visuals(browser,old,new):
 a,b=Harness(browser,old),Harness(browser,new)
 try:
  for h in (a,b):
   h.open('/ai-assistant');expect(h.page.get_by_text('历史会话',exact=True)).to_be_visible();h.page.screenshot(path=str(OUT/('full-before.png' if h is a else 'full-after.png')),full_page=True,animations='disabled')
   side(h);h.page.locator('button').filter(has=h.page.locator('.anticon-clock-circle')).click();expect(h.page.get_by_text('模拟工具')).to_be_visible();h.page.screenshot(path=str(OUT/('approval-before.png' if h is a else 'approval-after.png')),full_page=True,animations='disabled')
  return 'full assistant and sidebar approval same mock and 1440x1000 light'
 finally:a.close();b.close()
def main():
 if hasattr(sys.stdout,'reconfigure'):sys.stdout.reconfigure(encoding='utf8',errors='replace');sys.stderr.reconfigure(encoding='utf8',errors='replace')
 with tempfile.TemporaryDirectory(prefix='qa-assistant-') as td:
  tmp=Path(td);qa.copy_tracked(tmp/'old');j=tmp/'old'/'node_modules';r=subprocess.run(['cmd','/c','mklink','/J',str(j),str(qa.NEW/'node_modules')],capture_output=True,text=True,encoding='utf8',errors='replace');assert r.returncode==0,r.stderr
  try:
   old=qa.server(qa.build(tmp,tmp/'old','assistant-before'));new=qa.server(qa.build(tmp,qa.NEW,'assistant-after'))
   with sync_playwright() as p:
    browser=p.chromium.launch(headless=True,args=['--disable-background-networking','--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1'])
    try:
     print('ENV',browser.version,old,new,'1440x1000 light',flush=True);test('visual before/after',lambda:visuals(browser,old,new))
     for name,base in [('before',old),('after',new)]:
      for mode in ['ok','stream-error']:test(name+' full '+mode,lambda b=base,m=mode:full_stream(browser,b,m))
      for mode in ['ok','stream-error','hold']:test(name+' sidebar '+mode,lambda b=base,m=mode:sidebar_stream(browser,b,m))
      test(name+' conversations',lambda b=base:sessions(browser,b))
      for action in ['approve','reject']:
       for fail in [False,True]:test(name+' '+action+' fail='+str(fail),lambda b=base,a=action,f=fail:approval(browser,b,a,f))
    finally:browser.close()
  finally:
   for httpd,thread in qa.SERVERS:
    port=httpd.server_port;httpd.shutdown();httpd.server_close();thread.join(timeout=8);print('CLEANUP',port,'thread_alive',thread.is_alive(),flush=True)
   if j.exists():os.rmdir(j);print('CLEANUP junction removed',flush=True)
 passed=sum(v for _,v in RESULT);failed=len(RESULT)-passed;print('RESULT',passed,'passed,',failed,'failed; temporary builds removed',flush=True);return int(failed>0)
if __name__=='__main__':sys.exit(main())
