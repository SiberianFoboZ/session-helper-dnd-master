import {test,expect} from '@playwright/test'
import {randomUUID} from 'node:crypto'

test('Поиск по тексту перевода и метаданные без тел статей',async({request,page})=>{
  const rows=await (await request.get('/api/v1/rules/mentions')).json()
  const step=rows.find((r:any)=>r.title==='Туманный шаг')
  expect(step).toMatchObject({aliases:['Misty Step'],locale:'ru'})
  expect(step).not.toHaveProperty('body')
  await page.goto('/')
  await page.getByRole('button',{name:'Справочник SRD'}).click()
  await page.getByLabel('Искать по тексту статей').check()
  await page.getByPlaceholder('Название или раздел').fill('серебристый туман')
  const hit=page.locator('.hit').filter({hasText:'Туманный шаг'})
  await expect(hit).toContainText('«туман»')
  await hit.click()
  await expect(page.locator('.rules article')).toContainText('30 футов')
})

test('План → карточка → способность → статья без запросов к Catalog',async({request,page})=>{
  async function create(resource:string,data:object) {
    const response=await request.post('/api/v1/'+resource,{data,headers:{'Idempotency-Key':randomUUID()}})
    expect(response.status(),await response.text()).toBe(201)
    return (await response.json()).id
  }
  const name='Хранитель '+randomUUID().slice(0,8)
  const campaignId=await create('campaigns',{name})
  const id=await create('sessions',{campaignId,title:name})
  const form={type:'ABILITY',tags:[],customFields:[],details:{activation:'Действие'}}
  const step='srd:srd51.spell.misty-step/ru/1'
  const action=await create('cards',{...form,name:'Прыжок',description:'[Шаг]('+step+')'})
  const card=await create('cards',{...form,name,description:'[Прыжок](card:'+action+'/1)'})
  await page.goto('/#'+id)
  const editor=page.getByLabel('Текст страницы')
  await editor.fill('Невидимостью владеет '+name)
  await page.locator('.mentions button').filter({hasText:name}).click()
  await expect(editor).toHaveValue('Невидимостью владеет ['+name+'](card:'+card+'/1)')
  await expect(page.locator('.mentions button:visible')).toHaveCount(0)
  const url='/api/v1/sessions/'+id+'/references?target='+encodeURIComponent(step)
  await expect.poll(async()=>(await request.get(url)).status(),{timeout:12000}).toBe(200)
  await page.route('**/api/v1/{cards,rules}**',route=>route.abort())
  await page.reload()
  await page.locator('.reference').filter({hasText:name}).click()
  await page.locator('.cards .reference').filter({hasText:'Прыжок'}).click()
  const child=page.getByRole('dialog',{name:'Связанная карточка'})
  await expect(child).toContainText('Сохранено в сессии')
  await child.locator('.reference').click()
  await expect(page.locator('.rules article')).toContainText('Сохранено в сессии')
  await expect(page.locator('.rules article')).toContainText('Туманный шаг')
  await page.keyboard.press('Escape')
  await child.getByText('Назад').click()
  await expect(page.getByRole('dialog',{name:'Мои карточки'})).toContainText(name)
  await page.keyboard.press('Escape')
  await page.unrouteAll()
  await page.getByRole('button',{name:'Начать игру'}).click()
  const path='/api/v1/sessions/'+id
  try {
    await page.getByPlaceholder('Новая заметка…').fill('Полезен СВЕТ')
    await page.locator('.mentions button:visible').filter({hasText:'Свет · Заклинание · RU'}).click()
    await page.getByRole('button',{name:'Добавить',exact:true}).click()
    await page.getByRole('button',{name:'Исправить',exact:true}).click()
    await page.getByLabel('Исправленный текст').fill('Обнаружение магии')
    await page.locator('.mentions button:visible').filter({hasText:'Обнаружение магии · Заклинание · RU'}).click()
    await page.getByRole('button',{name:'Сохранить правку'}).click()
    for(const key of ['light','detect-magic']) {
      const ref=path+'/references?target=srd:srd51.spell.'+key+'/ru/1'
      await expect.poll(async()=>(await request.get(ref)).status()).toBe(200)
    }
  } finally {
    const game=await (await request.get(path)).json()
    if(game.status==='ACTIVE') await request.post(path+'/commands',{headers:{'Idempotency-Key':randomUUID(),'If-Match':'"'+game.version+'"'},data:{type:'FINISH',confirmed:true}})
  }
})
