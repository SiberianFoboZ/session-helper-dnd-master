import {test,expect,type APIRequestContext} from '@playwright/test'
import {randomUUID} from 'node:crypto'
import {readCode,signIn} from './mail'

test.use({storageState:{cookies:[],origins:[]}})
const base='/api/v1/'
const headers=(version?:number,key=randomUUID())=>({'Idempotency-Key':key,...(version?{'If-Match':'"'+version+'"'}:{})})
async function save(api:APIRequestContext,path:string,data:object,version?:number,key=randomUUID()){
  const response=await api.post(base+path,{data,headers:headers(version,key)})
  expect(response.ok(),await response.text()).toBeTruthy()
  return response.json()
}

test('Подтверждение почты, повтор кода и выход',async({page})=>{
  const api=page.request
  for(const path of ['campaigns','sessions','history','cards','rules','auth/scope'])
    expect((await api.get(base+path)).status()).toBe(401)
  await page.goto('/')
  const email=randomUUID()+'@example.test'
  await page.getByLabel('Электронная почта').fill(email)
  await page.getByLabel('Логин').fill('Мастер')
  await page.getByRole('button',{name:'Получить код'}).click()
  const field=page.getByLabel('Код из письма')
  await expect(field).toBeVisible()
  const code=await readCode(email)
  const submit=page.getByRole('button',{name:'Войти'})
  await field.fill(code==='000000'?'111111':'000000')
  await submit.click()
  await expect(page.getByRole('alert')).toContainText('Код неверен')
  await field.fill(code)
  await submit.click()
  await expect(page.getByRole('button',{name:'Новая кампания'})).toBeVisible()
  expect((await api.post(base+'auth/verify',{data:{code}})).status()).toBe(401)
  expect((await api.post(base+'auth/code',{data:{email,login:'Мастер'}})).status()).toBe(429)
  await page.reload()
  await page.getByRole('button',{name:/Выйти/}).click()
  await expect(page.getByLabel('Электронная почта')).toBeVisible()
  expect((await api.get(base+'campaigns')).status()).toBe(401)
})

test('Код привязан к браузеру и блокируется после пяти ошибок',async({request,page})=>{
  const email=randomUUID()+'@example.test'
  const res=await request.post(base+'auth/code',{data:{email,login:'Мастер'}})
  expect(res.status()).toBe(200)
  const code=await readCode(email)
  const verify=(api:APIRequestContext,value:string)=>api.post(base+'auth/verify',{data:{code:value}})
  expect((await verify(page.request,code)).status()).toBe(401)
  for(let i=0;i<5;i++)
    expect((await verify(request,code==='000000'?'111111':'000000')).status()).toBe(401)
  expect((await verify(request,code)).status()).toBe(401)
  expect((await request.get(base+'sessions')).status()).toBe(401)
})

test('Кампании, история, поиск и активные игры изолированы по владельцу',async({request:a,page})=>{
  const b=page.request
  await signIn(a)
  await signIn(b)
  const key=randomUUID()
  const name='Тайник '+randomUUID()
  const first=await save(a,'campaigns',{name},undefined,key)
  const second=await save(b,'campaigns',{name},undefined,key)
  expect(first.id).not.toBe(second.id)
  const own=async(api:APIRequestContext,campaignId:string)=>save(api,'sessions',{title:'Секретный дозор',campaignId})
  const x=await own(a,first.id)
  const y=await own(b,second.id)
  expect((await b.post(base+'sessions',{headers:headers(),data:{campaignId:first.id,title:'Чужая'}})).status()).toBe(422)
  for(const path of ['export','party','events','objects','templates','quests','images/'+randomUUID()])
    expect((await b.get(base+'campaigns/'+first.id+'/'+path)).status()).toBe(404)
  for(const suffix of ['','/plan','/journal','/recap'])
    expect((await b.get(base+'sessions/'+x.id+suffix)).status()).toBe(404)
  expect((await b.post(base+'sessions/'+x.id+'/commands',{headers:headers(1),data:{type:'START'}})).status()).toBe(404)
  const list=async(api:APIRequestContext,path:string)=>(await (await api.get(base+path)).json()).items
  expect(await list(b,'campaigns')).toEqual([{id:second.id,name}])
  expect((await list(b,'sessions')).map((s:any)=>s.id)).toEqual([y.id])
  expect((await list(b,'campaigns/search?q='+encodeURIComponent('дозор'))).map((s:any)=>s.id)).toEqual([y.id])
  for(const [api,id] of [[a,x.id],[b,y.id]] as const)await save(api,'sessions/'+id+'/commands',{type:'START'},1)
  for(const [api,id] of [[a,x.id],[b,y.id]] as const)await save(api,'sessions/'+id+'/commands',{type:'FINISH',confirmed:true},2)
  await expect.poll(async()=> (await a.get(base+'history/'+x.id)).status(),{timeout:18000}).toBe(200)
  expect((await b.get(base+'history/'+x.id)).status()).toBe(404)
  expect(await list(b,'history?campaignId='+first.id)).toEqual([])
  expect((await list(b,'history')).every((r:any)=>r.campaignId===second.id)).toBe(true)
})
