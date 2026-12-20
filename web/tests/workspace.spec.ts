import {test,expect,type APIRequestContext} from '@playwright/test'
import {randomUUID} from 'node:crypto'

const headers=(version?:number)=>({'Idempotency-Key':randomUUID(),...(version?{'If-Match':'"'+version+'"'}:{})})
const api='/api/v1/'
async function fixture(request:APIRequestContext) {
  const create=async(path:string,data:object)=>{
    const r=await request.post(api+path,{headers:headers(),data})
    expect(r.status(),await r.text()).toBe(201)
    return (await r.json()).id as string
  }
  const name='Оракул '+randomUUID().slice(0,8)
  const campaignId=await create('campaigns',{name})
  const id=await create('sessions',{campaignId,title:'Выбор пути'})
  const form={name,type:'ABILITY',description:'Первая версия',tags:[],customFields:[],details:{activation:'Действие'}}
  const cardId=await create('cards',form)
  const path=api+'sessions/'+id
  const read=async()=> (await (await request.get(path+'/plan')).json()).plan
  return {name,id,cardId,path,form,read}
}

test('Снимки, порядок, проверка переходов и журнал изменений',async({request})=>{
  const {path,cardId,form,read}=await fixture(request)
  const first=(await read()).pages[0]
  const second={...first,id:randomUUID(),links:[first.id]}
  const plan={pages:[{...first,links:[second.id]},second],globalPins:[]}
  const put=(data:object,v:number)=>request.put(path+'/plan',{data,headers:headers(v)})
  expect((await put({...plan,globalPins:[cardId]},1)).status()).toBe(422)
  expect((await put({...plan,cards:[form]},1)).status()).toBe(422)
  expect((await put(plan,1)).status()).toBe(200)
  expect((await put({pages:[first]},2)).status()).toBe(422)
  const pin={headers:headers(2),data:{cardId,revision:1,pageId:null}}
  const r=await request.post(path+'/pins',pin)
  expect(r.status(),await r.text()).toBe(200)
  const edit=await request.put(api+'cards/'+cardId,{headers:headers(1),data:{...form,description:'Вторая версия'}})
  expect(edit.status()).toBe(200)
  expect((await request.post(path+'/pins',pin)).status()).toBe(200)
  expect((await request.post(path+'/pins',{headers:headers(3),data:{cardId,revision:2,pageId:first.id}})).status()).toBe(200)
  let saved=await read()
  expect(saved.cards).toHaveLength(1)
  expect(saved.cards[0].description).toBe('Первая версия')
  expect(saved.pages[0].pins).toEqual([cardId])
  expect((await request.post(path+'/pins/'+cardId+'/refresh',{headers:headers(4),data:{revision:2}})).status()).toBe(200)
  saved=await read()
  expect(saved.cards[0].description).toBe('Вторая версия')
  expect((await put({pages:[first],confirmedPageRemovals:[second.id]},5)).status()).toBe(200)
  expect((await read()).cards).toEqual([])
  const cmd=(v:number,type:string,data:object={})=>request.post(path+'/commands',{headers:headers(v),data:{type,...data}})
  expect((await cmd(6,'START')).status()).toBe(200)
  try {
    const {noteId}=await (await cmd(7,'ADD_NOTE',{pageId:first.id,text:'Один'})).json()
    expect((await cmd(8,'EDIT_NOTE',{noteId:randomUUID(),text:'Ошибка'})).status()).toBe(422)
    expect((await cmd(8,'EDIT_NOTE',{noteId,pageId:second.id,text:'Два'})).status()).toBe(200)
    const events=await (await request.get(path+'/journal')).json()
    expect(events.items.map((e:{type:string})=>e.type)).toEqual(['STARTED','NOTE_ADDED','NOTE_EDITED'])
    expect(events.items[2].pageId).toBe(first.id)
    const compact=await (await request.get(path+'/journal?compact=true')).json()
    expect(compact.items).toHaveLength(2)
    expect(compact.items[1]).toMatchObject({seq:2,latestSeq:3,payload:{text:'Два'}})
    expect((await cmd(9,'FINISH',{confirmed:true})).status()).toBe(200)
    expect((await cmd(10,'EDIT_NOTE',{noteId,text:'Три'})).status()).toBe(409)
  } finally {
    const s=await (await request.get(path)).json()
    if(s.status==='ACTIVE') await cmd(s.version,'FINISH',{confirmed:true})
  }
})

test('Рабочий экран, быстрые ссылки, развилка и правка с сохранением истории',async({page,request},info)=>{
  const {id,name,path}=await fixture(request)
  const button=(name:string)=>page.getByRole('button',{name,exact:true})
  await page.goto('/#'+id)
  await button('Страница').click()
  await page.getByLabel('Название страницы').fill('Риф')
  await page.locator('.scene').first().click()
  await page.getByLabel('Добавить переход').selectOption({label:'Риф'})
  await expect(page.getByRole('status')).toHaveText('Сохранено')
  for(const scope of ['session','page']){
    await page.getByLabel('Где закрепить').selectOption(scope)
    await button('Закрепить карточку').click()
    await page.getByPlaceholder('Поиск карточек').fill(name)
    await page.locator('.entry-card').filter({hasText:name}).click()
    await button('Закрепить').click()
    await expect(page.locator('.open-pin')).toHaveCount(scope==='session'?1:2)
  }
  await page.reload()
  await button('Начать игру').click()
  try {
    await expect(page.locator('.open-pin')).toHaveCount(1)
    await page.route('**/api/v1/cards**',route=>route.abort())
    await page.reload()
    await page.locator('.open-pin').click()
    await expect(page.getByText('Первая версия')).toBeVisible()
    await button('Закрыть карточки').click()
    await page.getByPlaceholder('Новая заметка…').fill('Красный ключ')
    await button('Добавить').click()
    await button('Исправить').click()
    await page.getByLabel('Исправленный текст').fill('Синий ключ')
    await button('Сохранить правку').click()
    await expect(page.getByText('Синий ключ')).toBeVisible()
    await page.screenshot({path:info.outputPath('workspace.png'),fullPage:true})
    await page.locator('.branches button').click()
    await expect(page.getByRole('heading',{name:'Риф'})).toBeVisible()
    await page.getByLabel('Только эта сцена').check()
    await expect(page.getByText('Синий ключ')).toHaveCount(0)
    await button('Назад по пути').click()
    await expect(page.getByText('Синий ключ')).toBeVisible()
    await button('Завершить').click()
    await button('Сохранить в истории').click()
    await expect(button('Исправить')).toHaveCount(0)
    await button('Изменено · История правок').click()
    const dialog=page.getByRole('dialog',{name:'История правок'})
    await expect(dialog.getByText('Красный ключ')).toBeVisible()
    await expect(dialog.getByText('Синий ключ')).toBeVisible()
  } finally {
    const s=await (await request.get(path)).json()
    if(s.status==='ACTIVE') await request.post(path+'/commands',{headers:headers(s.version),data:{type:'FINISH',confirmed:true}})
  }
})
