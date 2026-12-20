import {test,expect,type APIRequestContext} from '@playwright/test'
import {randomUUID} from 'node:crypto'

const base='/api/v1/'
const headers=(version?:number)=>({'Idempotency-Key':randomUUID(),...(version?{'If-Match':'"'+version+'"'}:{})})
function api(request:APIRequestContext){
  const read=async(path:string)=>{
    const r=await request.get(base+path)
    expect(r.status(),await r.text()).toBe(200)
    return r.json()
  }
  const send=async(path:string,data:object,version?:number,method='POST',status=201)=>{
    const r=await request.fetch(base+path,{method,data,headers:headers(version)})
    expect(r.status(),await r.text()).toBe(status)
    return r.json()
  }
  return {send,read}
}

test('Кампания ограничивает цели связей, редакции, шаблоны и клонирование',async({request})=>{
  const {send,read}=api(request)
  const campaignId=(await send('campaigns',{name:'Запад'})).id
  const path='campaigns/'+campaignId
  const other='campaigns/'+(await send('campaigns',{name:'Восток'})).id
  const location={kind:'PLACE',name:'Утёс',description:'Высокий',links:[]}
  const place=await send(path+'/objects',location)
  const hero={kind:'PC',name:'Ловец',links:[{target:place.id,label:'Охраняет'}]}
  await send(other+'/objects',hero,undefined,'POST',422)
  await send(path+'/objects',hero)
  const url=path+'/objects/'+place.id
  await send(url,{...location,name:'Мыс'},1,'PUT',200)
  await send(url,location,1,'PUT',412)
  expect((await read(url+'/revisions/1')).name).toBe('Утёс')
  expect((await read(path+'/objects')).items.map((o:any)=>o.name)).toContain('Мыс')
  const sessionId=(await send('sessions',{campaignId,title:'Начало'})).id
  const s='sessions/'+sessionId
  const first=(await read(s+'/plan')).plan.pages[0]
  const next={...first,id:randomUUID(),title:'Башня'}
  first.text='[Свет](srd:srd51.spell.light/ru/1)'
  first.links=[next.id]
  first.items=[{id:randomUUID(),text:'Найти ключ'}]
  await send(s+'/plan',{pages:[first,next]},1,'PUT',200)
  const cardId=(await send('cards',{name:'Прыжок',type:'ABILITY',description:'Высоко',tags:[],customFields:[],details:{activation:'Действие'}})).id
  await send(s+'/pins',{cardId,revision:1,pageId:first.id},2,'POST',200)
  const ref='/references?target=srd:srd51.spell.light/ru/1'
  await expect.poll(async()=>(await request.get(base+s+ref)).status()).toBe(200)
  const scene=await send(s+'/templates',{name:'Одна',pageId:first.id},3)
  const plan=await send(s+'/templates',{name:'Развилка'},3)
  await send(other+'/drafts',{title:'Чужой',templateId:plan.id},undefined,'POST',422)
  await send(other+'/drafts',{title:'Чужой',sessionId},undefined,'POST',422)
  await send(s+'/scenes',{templateId:plan.id},3,'POST',422)
  await send(s+'/scenes',{templateId:scene.id},3,'POST',200)
  const source=(await read(s+'/plan')).plan
  expect(source.pages[2]).toMatchObject({links:[],pins:[cardId]})
  expect(source.pages[2].items[0].id).not.toBe(first.items[0].id)
  const command=(version:number,type:string,body={})=>send(s+'/commands',{type,...body},version,'POST',200)
  await command(4,'START')
  try{
    const note=await command(5,'ADD_NOTE',{text:'Первая'})
    await command(6,'EDIT_NOTE',{text:'Вторая',noteId:note.noteId})
    await command(7,'FINISH',{confirmed:true,summary:'Готово'})
  }finally{
    const game=await read(s)
    if(game.status==='ACTIVE')await command(game.version,'FINISH',{confirmed:true})
  }
  const events=await read(path+'/events')
  expect(events.items.map((e:any)=>e.text)).toEqual(['Готово','Вторая',null])
  expect((await read(other+'/events')).items).toEqual([])
  for(const basis of [{sessionId},{templateId:plan.id}]){
    const result=await send(path+'/drafts',{title:'Следующая',...basis})
    const target='sessions/'+result.id
    expect(await read(target)).toMatchObject({version:1,lastSeq:0,status:'DRAFT',progress:null,summary:''})
    await expect.poll(async()=>(await request.get(base+target+ref)).status()).toBe(200)
    const copy=(await read(target+'/plan')).plan
    expect(copy.pages.length).toBe('sessionId' in basis?3:2)
    expect(copy.pages[0].id).not.toBe(first.id)
    expect(copy.pages[0].links).toEqual([copy.pages[1].id])
    expect(copy.cards[0]).toMatchObject({id:cardId,revision:1})
    expect(copy.pages[0].pins).toEqual([cardId])
  }
})

test('Мир кампании, ссылка в сцене и повторное использование шаблона',async({request,page},info)=>{
  const {send}=api(request)
  const campaignId=(await send('campaigns',{name:'Долина '+randomUUID().slice(0,6)})).id
  const id=(await send('sessions',{campaignId,title:'Прибытие'})).id
  const button=(name:string)=>page.getByRole('button',{name,exact:true})
  await page.goto('/#'+id)
  await button('Объект кампании').click()
  const dialog=page.getByRole('dialog',{name:'Мир кампании'})
  await button('Новый объект').click()
  await dialog.getByLabel('Тип объекта').selectOption('PLACE')
  await dialog.getByLabel('Имя или название').fill('Порт')
  await button('Сохранить объект').click()
  await button('Назад к объектам').click()
  await button('Новый объект').click()
  await dialog.getByLabel('Имя или название').fill('Капитан')
  await button('Связь').click()
  await dialog.getByLabel('Характер связи').fill('Живёт в')
  await dialog.getByLabel('Цель связи').selectOption({index:1})
  await button('Сохранить объект').click()
  await button('Вставить ссылку').click()
  await button('Мир кампании').click()
  await dialog.locator('.record').filter({hasText:'Капитан'}).click()
  await button('Изменить объект').click()
  await dialog.getByLabel('Имя или название').fill('Капитан Риф')
  await button('Сохранить объект').click()
  await expect(dialog).toContainText('Редакция 2')
  await button('Закрыть мир кампании').click()
  await button('Капитан').click()
  await expect(dialog).toContainText('Редакция 1')
  await expect(button('Открыть последнюю редакцию')).toBeVisible()
  await dialog.getByText('Живёт в → Порт').click()
  await expect(dialog).toContainText('Капитан Риф → Живёт в')
  await page.setViewportSize({width:390,height:844})
  await expect(dialog).toBeVisible()
  expect(await dialog.evaluate(el=>el.scrollWidth-el.clientWidth)).toBeLessThanOrEqual(1)
  await page.screenshot({path:info.outputPath('world.png')})
  await button('Закрыть мир кампании').click()
  await button('Шаблоны').click()
  await page.getByLabel('Действие с шаблоном').selectOption('scene')
  await page.getByLabel('Имя шаблона').fill('Встреча')
  await button('Сохранить шаблон').click()
  await expect(page.getByText('Шаблон сохранён в кампании')).toBeVisible()
  await page.getByLabel('Действие с шаблоном').selectOption('add')
  await button('Добавить в конец плана').click()
  await expect(page.locator('.scene')).toHaveCount(2)
  await page.goto('/#'+campaignId)
  await button('Новая сессия').click()
  await page.getByLabel('Название',{exact:true}).fill('Корабль')
  await page.getByLabel('Основа сессии').selectOption({label:'Встреча · сцена'})
  await button('Создать').click()
  await expect(button('Капитан')).toBeVisible()
  await expect(page.locator('.scene')).toHaveCount(1)
})
