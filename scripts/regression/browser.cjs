// Run with playwright-core on NODE_PATH and a local Chrome, against stack.py only.
const {chromium} = require('playwright-core')
const assert = require('node:assert/strict')
const browsers = [
  [15173,'dashboard jobs job-publish resume-screen talents pipeline interviews messages jobfairs copilot analytics company'],
  [15174,'home jobs companies campus jobfairs ai-assistant messages profile job/101'],
  [15175,'dashboard-overview dashboard-todos business-companies business-jobs business-jobfairs ai-dict ai-monitor ai-degradation system-users system-logs system-settings']
]
const errors = []
const widths = [375,768,1440]
let checked = 0
const byName = (p,name)=>p.getByRole('button',{name,exact:true}).first()
const route = async(p,url)=>{await p.goto(url);await p.waitForLoadState('domcontentloaded');await p.locator('main').first().waitFor()}
const check = async(p,path)=>{
  for (const width of widths) {
    await p.setViewportSize({width,height:900})
    await p.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))))
    const {size,off,content}=await p.evaluate(()=>({
      size:document.documentElement.scrollWidth,
      content:document.querySelector('main')?.innerText.trim().length,
      off:[...document.querySelectorAll('main *')].filter(el=>el.getBoundingClientRect().right>innerWidth+3)
        .filter(el=>{for(let parent=el.parentElement;parent;parent=parent.parentElement)if(['hidden','auto','scroll'].includes(getComputedStyle(parent).overflowX))return false;return true})
        .slice(0,4).map(el=>el.className?.baseVal||el.className||el.tagName)
    }))
    checked++
    if(size>width+2 || !content) errors.push({path,width,size,off,content})
  }
}
async function open(b,port){
  const p=await b.newPage({viewport:{width:1440,height:900},locale:'zh-CN',reducedMotion:'reduce'})
  p.setDefaultTimeout(8000)
  p.on('pageerror',e=>errors.push([port,e.message.slice(0,160)]))
  p.on('console',m=>{if(m.type()==='error'||m.text().includes('[Vue warn]'))errors.push([port,m.text().split('\n')[0].slice(0,150)])})
  p.on('response',r=>{if(r.status()>=400)errors.push([port,r.status(),new URL(r.url()).pathname])})
  await p.goto('http://127.0.0.1:'+port,{waitUntil:'networkidle'})
  if(port===15174){
    await byName(p,'登录').click()
    await p.locator('.auth-submit').click()
    await p.locator('.avatar-trigger').waitFor()
  }else{
    await p.locator('.login-form [type=submit]').click()
    await p.locator('.login-form').waitFor({state:'hidden'})
  }
  await p.waitForLoadState('networkidle')
  return p
}
async function verify(b,port,pages){
  const p=await open(b,port)
  for(const name of pages.split(' ')){
    await route(p,'http://127.0.0.1:'+port+'/#/'+name)
    await p.waitForTimeout(220)
    await check(p,port+'/'+name)
    if(name==='profile'){
      for (const text of ['我的在线简历与诊断','面试日程与 AI 面试室','收藏职位']){
        await byName(p,text).click();await check(p,text)
      }
    }
  }
  console.log('浏览器路由',port,pages.split(' ').length)
  return p
}
async function capture(p,suffix,fn){
  const [r] = await Promise.all([p.waitForResponse(r=>new URL(r.url()).pathname.endsWith(suffix) && r.request().method()!=='GET'),fn()])
  assert.equal(r.status(),200,suffix)
  const b=await r.json()
  return b.code===200 ? b.data:b
}
async function reload(p,routeName){
  await p.goto(new URL('/#/'+routeName,p.url()).toString())
  await p.reload({waitUntil:'networkidle'})
}
async function workflows(hr,cand,admin){
  const title='QA-Job-'+Date.now()
  const fair='QA-Fair-'+Date.now()
  await reload(cand,'ai-assistant')
  const question=cand.locator('.chat-composer textarea')
  await question.fill('帝都 12000元以内')
  await byName(cand,'发送').click()
  await cand.locator('.m-bubble.assistant .m-text').filter({hasText:'薪资 ≤ 12K'}).waitFor()
  await cand.locator('.embed-job-card').first().waitFor()
  await question.fill('我怎么接受 Offer？')
  await byName(cand,'发送').click()
  await cand.getByText('参考来源：Offer 与入职闭环',{exact:true}).waitFor()
  await byName(cand,'查看投递进度').click()
  await cand.locator('.subnav-bar .status-tab.active').filter({hasText:'投递记录与 Offer'}).waitFor()
  await cand.locator('.offer-item').first().waitFor()
  await reload(cand,'ai-assistant')
  await question.fill('如何参加面试？')
  await byName(cand,'发送').click()
  await byName(cand,'查看我的面试邀约').click()
  await cand.locator('.subnav-bar .status-tab.active').filter({hasText:'面试日程与 AI 面试室'}).waitFor()
  await cand.locator('.session-item').first().waitFor()
  console.log('城市别名、月薪上限、求职助手引用和快捷跳转通过')
  await reload(hr,'job-publish')
  await byName(hr,'填入示例').click()
  await hr.getByPlaceholder('例如：Java 后端开发工程师').fill(title)
  const jd=await capture(hr,'/jobs/ai-generate',()=>byName(hr,'AI 生成 JD').click())
  assert.equal(jd.engine,'fallback')
  await byName(hr,'合规与矛盾检查').click()
  const job=await capture(hr,'/jobs',()=>byName(hr,'确认发布职位').click())
  assert.equal(job.title,title)
  console.log('HR generated JD and published')
  await reload(cand,'job/'+job.id)
  await byName(cand,'收藏职位').click()
  const app=await capture(cand,'/applications',()=>byName(cand,'立即投递简历').click())
  assert.equal(app.status,'SCREENED')
  await byName(cand,'查看投递进度').waitFor()
  console.log('candidate applied')
  await reload(hr,'pipeline')
  const applicant=hr.locator('article.cand-card').filter({hasText:title})
  await byName(applicant,'邀面试').click()
  await capture(hr,'/transition',()=>byName(hr,'发送面试邀约').click())
  await reload(cand,'profile')
  await byName(cand,'面试日程与 AI 面试室').click()
  await cand.locator('.session-item').filter({hasText:title}).click()
  const initial=await capture(cand,'/turn',()=>byName(cand,'开始 AI 面试').click())
  assert.ok(initial.turn.question)
  for(let i=1;i<=initial.session.maxRounds;i++){
    await cand.locator('.composer textarea').fill(i===1?'做过项目':'演示回答。用 Python 处理队列，Redis 缓存，重放去重，模拟吞吐提升百分之二十。')
    const r=await capture(cand,'/turn',()=>byName(cand,'提交回答').click())
    if(i===1) await cand.getByText('触发深度追问',{exact:true}).waitFor()
    if(i===initial.session.maxRounds) assert.ok(r.turn.isCompleted && r.session.callbackEventId)
  }
  await cand.waitForLoadState('networkidle')
  await reload(hr,'pipeline')
  await byName(applicant,'发 Offer').click()
  await capture(hr,'/transition',()=>byName(hr,'确认发放 Offer').click())
  await reload(cand,'profile')
  const offer=cand.locator('.offer-item').filter({hasText:title})
  const accepted=await capture(cand,'/transition',()=>byName(offer,'接受 Offer 并入职').click())
  assert.equal(accepted.status,'HIRED')
  await reload(cand,'profile')
  assert.equal(await byName(offer,'接受 Offer 并入职').count(),0)
  console.log('formal interview, follow-up, scoring callback and offer accepted')
  await reload(admin,'business-jobfairs')
  await byName(admin,'新建招聘会').click()
  await admin.getByPlaceholder('例如：2027 春季 Agent 工程人才专场').fill(fair)
  await admin.locator('#fair-addr').fill('QA-Test-Hall')
  await admin.locator('#fair-cand-limit').fill('1')
  await admin.locator('#fair-co-limit').fill('1')
  const activity=await capture(admin,'/jobfairs',()=>byName(admin,'确认发布').click())
  assert.equal(activity.companyLimit,1)
  assert.equal(activity.needAudit,true)
  await reload(cand,'jobfairs')
  const card=cand.locator('article').filter({hasText:fair})
  await card.getByText('QA-Test-Hall').waitFor()
  await capture(cand,'/register',()=>byName(card,'一键报名参加').click())
  await card.getByText('已报名参加').waitFor()
  await reload(hr,'jobfairs')
  const booth=hr.locator('article').filter({hasText:fair})
  await capture(hr,'/register',()=>byName(booth,'申请企业参展').click())
  await booth.getByText('待审核').waitFor()
  await reload(admin,'business-jobfairs')
  const row=admin.locator('tr').filter({hasText:fair})
  await byName(row,'更多').click()
  await byName(admin,'查看报名名单').click()
  await capture(admin,'/review',()=>byName(admin,'通过').click())
  await admin.getByText('B-1',{exact:true}).first().waitFor()
  const [download]=await Promise.all([admin.waitForEvent('download'),byName(admin,'导出报名名单').click()])
  const file=await download.path()
  const contents = require('node:fs').readFileSync(file,'utf8')
  assert.ok(contents.includes('B-1') && contents.includes('已通过') && contents.includes('报名人才'))
  await reload(hr,'jobfairs')
  await booth.getByText(/已参展.*B-1/).waitFor()
  console.log('job fair creation, both registrations, review, booth, CSV and refreshed UI passed')
}

async function run(){
  const b=await chromium.launch({channel:'chrome',headless:true})
  try{
    const context=await b.newContext()
    const h=await context.request.get('http://127.0.0.1:18080/api/ai/health')
    assert.equal((await h.json()).mode,'deterministic-fallback')
    const results=await Promise.allSettled(browsers.map(([port,pages])=>verify(b,port,pages)))
    for (const r of results) if(r.status==='rejected') errors.push(String(r.reason).slice(0,280))
    if(results.every(r=>r.status==='fulfilled')){
      try{await workflows(...results.map(r=>r.value))}
      catch(e){errors.push(e.stack.slice(0,700))}
    }
    console.log('检查页面和宽度组合',checked,'异常',errors.length)
    for(const entry of errors)console.log(JSON.stringify(entry))
    assert.equal(errors.length,0)
  }finally{await b.close()}
}
run().catch(e=>{console.error(e.message);process.exitCode=1})
