import { test,expect,type APIRequestContext } from '@playwright/test'
import {randomUUID} from 'node:crypto'

const api='/api/v1/'
async function create(request:APIRequestContext,path:string,data:object){
  const r=await request.post(api+path,{headers:{'Idempotency-Key':randomUUID()},data})
  expect(r.status(),await r.text()).toBe(201)
  return (await r.json()).id as string
}

async function finish(request:APIRequestContext,campaignId:string,title:string,long=false){
  const id=await create(request,'sessions',{campaignId,title})
  let version=1
  async function command(type:string,details:object={}){
    const response=await request.post(api+'sessions/'+id+'/commands',{
      headers:{'Idempotency-Key':randomUUID(),'If-Match':'"'+version+'"'},data:{type,...details}})
    expect(response.status(),await response.text()).toBe(200)
    const result=await response.json()
    version=result.version
    return result
  }
  await command('START')
  try {
    if(long) {
      const note=await command('ADD_NOTE',{text:'Багряный флаг'})
      await command('EDIT_NOTE',{noteId:note.noteId,text:'Открыли янтарные ворота'})
      for(let i=0;i<101;i++) await command('ADD_NOTE',{text:'Свидетель '+i})
      await command('ADD_NOTE',{text:'Передали [Медный ключ](card:00000000-0000-4000-8000-000000000033/1)'})
    }
  } finally {await command('FINISH',{confirmed:true,summary:long?'Спасли старого капитана':'Тихое возвращение'})}
  await expect.poll(async()=> (await request.get(api+'history/'+id)).status(),{timeout:15000}).toBe(200)
  return id
}

test('История через Kafka, длинный журнал, интервал дат и курсор',async({request})=>{
  test.setTimeout(60000)
  const campaignId=await create(request,'campaigns',{name:'Кампания '+randomUUID().slice(0,8)})
  const first=await finish(request,campaignId,'Северная бухта',true)
  const second=await finish(request,campaignId,'Возвращение')
  async function list(params:Record<string,string>){
    const response=await request.get(api+'history',{params:{campaignId,...params}})
    expect(response.status(),await response.text()).toBe(200)
    return response.json()
  }
  const newest=await list({limit:'1'})
  expect(newest.items[0].sessionId).toBe(second)
  const older=await list({limit:'1',cursor:newest.nextCursor})
  expect(older.items).toHaveLength(1)
  expect(older.items[0]).toMatchObject({sessionId:first,noteCount:103,pageCount:1})
  expect(older.nextCursor).toBeNull()
  expect((await list({from:older.items[0].finishedAt,to:newest.items[0].finishedAt})).items).toHaveLength(1)
  expect((await list({q:'янтарный бухта капитан ключ'})).items[0].sessionId).toBe(first)
  expect((await list({q:'багряный'})).items).toHaveLength(0)
  expect((await list({q:'000000000033'})).items).toHaveLength(0)
  expect((await list({campaignId:randomUUID()})).items).toHaveLength(0)
  expect((await request.get(api+'history',{params:{q:'и в'}})).status()).toBe(422)
  expect((await request.get(api+'history?cursor=invalid')).status()).toBe(400)
  expect((await request.get(api+'history',{params:{from:newest.items[0].finishedAt,to:older.items[0].finishedAt}})).status()).toBe(400)
})

test('Фильтры хронологии, переход в журнал и запасной список',async({request,page},info)=>{
  const name='Прилив '+randomUUID().slice(0,8)
  const campaignId=await create(request,'campaigns',{name})
  const id=await finish(request,campaignId,'У старой пристани')
  await page.goto('/#history')
  const rows=page.locator('.history .session-card')
  await page.getByRole('combobox',{name:'Кампания'}).selectOption(campaignId)
  const search=page.getByPlaceholder('Название, итоги или текст заметки')
  await search.fill('тихий')
  await expect(rows).toHaveCount(1)
  await expect(rows.first()).toContainText(name)
  await expect(rows.first()).toContainText('Заметок 0')
  await page.screenshot({path:info.outputPath('timeline.png')})
  await page.getByLabel('По дату').fill('2001-01-01')
  await expect(page.getByText('Ничего не найдено')).toBeVisible()
  await page.getByLabel('По дату').fill('')
  await expect(rows).toHaveCount(1)
  await page.setViewportSize({width:390,height:844})
  await page.screenshot({path:info.outputPath('timeline-mobile.png'),fullPage:true})
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
  await rows.first().click()
  await expect(page).toHaveURL(new RegExp(id+'$'))
  await expect(page.getByText('Тихое возвращение')).toBeVisible()
  await page.route('**/api/v1/history*',route=>route.abort())
  await page.getByRole('link',{name:'История',exact:true}).first().click()
  await expect(page.getByText(/Поиск по заметкам временно/)).toBeVisible()
  await rows.filter({hasText:name}).click()
  await expect(page.getByRole('heading',{name:'Журнал сессии'})).toBeVisible()
})
