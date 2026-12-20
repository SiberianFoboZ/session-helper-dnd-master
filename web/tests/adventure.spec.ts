import {test,expect,type APIRequestContext} from '@playwright/test'
import {randomUUID} from 'node:crypto'

const base='/api/v1/'
const headers=(v?:number)=>({'Idempotency-Key':randomUUID(),...(v?{'If-Match':'"'+v+'"'}:{})})
function api(request:APIRequestContext){
  async function post(path:string,data:object,version?:number){
    const r=await request.post(base+path,{headers:headers(version),data})
    expect(r.ok(),await r.text()).toBeTruthy()
    return r.json()
  }
  async function read(path:string){
    const r=await request.get(base+path)
    expect(r.ok(),await r.text()).toBeTruthy()
    return r.json()
  }
  return {post,read}
}

test('Карта объектов и редактирование графа с обратным переходом',async({request,page},info)=>{
  const {post,read}=api(request)
  const campaignId=(await post('campaigns',{name:'Пути '+randomUUID().slice(0,6)})).id
  const world='campaigns/'+campaignId+'/objects'
  const place=await post(world,{kind:'PLACE',name:'Маяк'})
  await post(world,{kind:'NPC',name:'Ивар',links:[{target:place.id,label:'Охраняет'}]})
  const id=(await post('sessions',{campaignId,title:'Прилив'})).id
  await page.goto('/#'+id)
  const button=(name:string)=>page.getByRole('button',{name,exact:true})
  await button('Мир кампании').click()
  await button('Карта связей').click()
  await page.locator('.node').filter({hasText:'Ивар'}).click()
  await button('Охраняет Маяк').click()
  await button('Открыть объект').click()
  await expect(page.getByRole('dialog',{name:'Мир кампании'}).getByRole('heading',{name:'Маяк'})).toBeVisible()
  await button('Закрыть мир кампании').click()
  for(const title of ['Дорога','Маяк','Берег']){
    if(title!=='Дорога')await button('Страница').click()
    await page.getByLabel('Название страницы').fill(title)
  }
  await button('Граф сцен').click()
  const graph=page.getByRole('dialog',{name:'Граф сцен'})
  const connect=async(from:string,to:string)=>{
    await graph.locator('.node').filter({hasText:from}).click()
    await graph.getByLabel('Новый переход').selectOption({label:to})
    await button('Связать сцены').click()
  }
  await connect('Дорога','Маяк')
  await connect('Дорога','Берег')
  await connect('Маяк','Дорога')
  await page.screenshot({path:info.outputPath('scenes.png')})
  await button('Открыть сцену').click()
  await expect(page.getByLabel('Название страницы')).toHaveValue('Маяк')
  await expect(page.getByRole('status')).toHaveText('Сохранено')
  const {plan}=await read('sessions/'+id+'/plan')
  expect(plan.pages[0].links).toEqual([plan.pages[1].id,plan.pages[2].id])
  expect(plan.pages[1].links).toEqual([plan.pages[0].id])
  await page.setViewportSize({width:390,height:844})
  await button('Граф сцен').click()
  expect(await graph.evaluate(el=>el.scrollWidth-el.clientWidth)).toBeLessThanOrEqual(1)
  await button('Убрать переход').click()
  await button('Закрыть граф').click()
  await expect(page.getByRole('status')).toHaveText('Сохранено')
  expect((await read('sessions/'+id+'/plan')).plan.pages[1].links).toEqual([])
})

test('Квест между играми, условия, версии и автоматическая сводка',async({request,page})=>{
  const {post,read}=api(request)
  const campaignId=(await post('campaigns',{name:'Остров '+randomUUID().slice(0,6)})).id
  const id=(await post('sessions',{campaignId,title:'Первый рейс'})).id
  const path='sessions/'+id
  const quests='campaigns/'+campaignId+'/quests'
  const button=(name:string)=>page.getByRole('button',{name,exact:true})
  expect((await read(path+'/recap')).previous).toBeNull()
  await post(path+'/commands',{type:'START'},1)
  try{
    await page.goto('/#'+id)
    await button('Граф сцен').click()
    await expect(page.getByLabel('Новый переход')).toHaveCount(0)
    await button('Закрыть граф').click()
    await button('Сюжетные линии').click()
    await button('Новый квест').click()
    await page.getByLabel('Сюжетная линия',{exact:true}).fill('Мятеж')
    await page.getByLabel('Название квеста').fill('Пропавший капитан')
    await page.getByLabel('Название этапа').fill('След')
    await page.getByLabel('Условие выполнения').fill('Обнаружен след')
    await button('Добавить этап').click()
    await page.getByLabel('Название этапа').last().fill('Встреча')
    await page.getByLabel('Условие выполнения').last().fill('Найден капитан')
    await button('Сохранить квест').click()
    const dialog=page.getByRole('dialog',{name:'Сюжетные линии'})
    await expect(dialog.getByRole('checkbox').last()).toBeDisabled()
    const r=(await read(quests)).items[0]
    const put=(version:number)=>request.put(base+quests+'/'+r.id,{data:{quest:r.quest,sessionId:id},headers:headers(version)})
    r.quest.stages[1].done=true
    expect((await put(1)).status()).toBe(422)
    await dialog.getByRole('checkbox').first().click()
    await expect(dialog.getByRole('checkbox').first()).toBeChecked()
    r.quest.stages[1].done=false
    expect((await put(1)).status()).toBe(412)
    await button('Закрыть квесты').click()
    const note=await post(path+'/commands',{type:'ADD_NOTE',text:'Ошибка'},2)
    await post(path+'/commands',{type:'EDIT_NOTE',noteId:note.noteId,text:'Найден дневник'},3)
    await post(path+'/commands',{type:'FINISH',confirmed:true,summary:'Отплыли'},4)
    expect((await put(2)).status()).toBe(422)
    const next=(await post('sessions',{campaignId,title:'Второй рейс'})).id
    await page.goto('/#'+next)
    await page.getByText('В прошлой игре · Первый рейс').click()
    await expect(page.locator('details')).toContainText('Найден дневник')
    await expect(page.locator('details')).toContainText('1/2 · Встреча')
    await button('Сюжетные линии').click()
    await dialog.getByRole('checkbox').last().click()
    await expect(dialog.getByText('Завершён',{exact:true})).toBeVisible()
    await button('История квеста').click()
    await expect(dialog.locator('section')).toHaveCount(3)
    const recap=(await read('sessions/'+next+'/recap')).previous
    expect(recap.quests[0].version).toBe(2)
    expect(recap.notes).toEqual(['Найден дневник'])
    expect(recap.summary).toBe('Отплыли')
    const foreign=(await post('campaigns',{name:'Материк'})).id
    expect((await read('campaigns/'+foreign+'/quests')).items).toEqual([])
    const response=await request.post(base+'campaigns/'+foreign+'/quests',{headers:headers(),data:{quest:r.quest,sessionId:next}})
    expect(response.status()).toBe(422)
  }finally{
    const game=await read(path)
    if(game.status==='ACTIVE')await post(path+'/commands',{type:'FINISH',confirmed:true},game.version)
  }
})
