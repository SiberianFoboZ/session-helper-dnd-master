import {test,expect} from '@playwright/test'
import {randomUUID} from 'node:crypto'
import {scenes} from '../src/sceneImport'

test('Проверка готовности моделей при наличии и отсутствии Ollama',async({page,request})=>{
  const state=await (await request.get('/api/v1/rules/models')).json()
  expect(state).toMatchObject({online:expect.any(Boolean),chat:{name:expect.any(String)},embed:{installed:expect.any(Boolean)}})
  await page.goto('/')
  await page.getByRole('button',{name:'Модели Ollama'}).click()
  const dialog=page.getByRole('dialog',{name:'Модели Ollama'})
  await expect(dialog).toContainText(state.online?state.chat.name:'Нет соединения с Ollama')
  await dialog.getByRole('button',{name:'Закрыть модели'}).click()
  await expect(dialog).toBeHidden()
})

test('Ветвления и возврат к сцене',()=>{
  const graph=scenes('Сцена 1. Вход\nК сцене 2 или к сцене 3\nСцена 2. Мост\nСцена 3. Зал\nК сцене 1','Путь')
  expect(graph.edges).toEqual([[1,2],[2],[0]])
})

test('Скан, встроенная картинка и локальный OCR',async({page})=>{
  test.setTimeout(60000)
  await page.setContent('<canvas width="950" height="350"></canvas>')
  await page.evaluate(()=>{
    const canvas=document.querySelector('canvas')!
    const ctx=canvas.getContext('2d')!
    ctx.fillStyle='white'
    ctx.fillRect(0,0,950,350)
    ctx.fillStyle='black'
    ctx.font='68px Arial'
    ctx.fillText('Chapter 1. Winter',70,115)
    ctx.fillText('Winter Castle',70,235)
  })
  const buffer=await page.pdf()
  await page.goto('/')
  await page.getByRole('button',{name:'Импорт PDF'}).click()
  await page.getByLabel(/Распознать сканы/).check()
  await page.getByLabel(/Извлечь карты/).check()
  await page.getByLabel(/Книга приключения/).setInputFiles({name:'Winter.pdf',mimeType:'application/pdf',buffer})
  await expect(page.getByLabel('Текст главы')).toHaveValue(/Winter/i,{timeout:30000})
  await page.getByRole('button',{name:/Найти объекты/}).click()
  await page.getByLabel(/Сохранить · с. 1/).first().check()
  await page.getByRole('button',{name:'Создать кампанию и карточки'}).click()
  await page.getByRole('button',{name:'Открыть кампанию'}).click()
  await page.locator('.session-card').first().click()
  const {plan}=await (await page.request.get('/api/v1/sessions/'+page.url().split('#')[1]+'/plan')).json()
  expect(plan.pages[0].pictures).toHaveLength(1)
})

test('Объекты мира, квест, перевод, переходы и поиск',async({page,request})=>{
  const suffix=randomUUID().slice(0,8)
  await page.setContent('<p>Scene 1. Gate<br>NPC: Oliver<br>Keeper '+suffix+'<br>Location: Port<br>Quest: Rescue<br>Find the key<br>Go to scene 2<br>Scene 2. Ship</p>')
  const buffer=await page.pdf()
  await page.goto('/')
  await page.getByRole('button',{name:'Импорт PDF'}).click()
  await page.getByLabel(/Книга приключения/).setInputFiles({name:'Adventure.pdf',mimeType:'application/pdf',buffer})
  await page.route('**/rules/translate',r=>r.fulfill({json:{response:'Привратник'}}))
  await page.getByRole('button',{name:/Перевести главу/}).click()
  await expect(page.getByLabel(/Черновик перевода/)).toHaveValue('Привратник')
  await page.getByRole('button',{name:/Найти объекты/}).click()
  await expect(page.getByLabel('Название из книги')).toHaveCount(3)
  await page.getByRole('button',{name:'Создать кампанию и карточки'}).click()
  await page.getByRole('button',{name:'Открыть кампанию'}).click()
  await expect(page.locator('.session-card')).toHaveCount(1)
  const campaign=page.url().split('#')[1]
  const get=async(path:string)=>(await request.get('/api/v1/'+path)).json()
  expect((await get('campaigns/'+campaign+'/objects')).items).toHaveLength(2)
  expect((await get('campaigns/'+campaign+'/quests')).items).toHaveLength(1)
  await page.getByRole('button',{name:'Поиск по кампаниям'}).click()
  await page.getByLabel('Фраза в плане').fill(suffix)
  await page.getByRole('button',{name:'Найти',exact:true}).click()
  await page.getByRole('dialog',{name:'Поиск по кампаниям'}).getByRole('link').click()
  const {plan}=await get('sessions/'+page.url().split('#')[1]+'/plan')
  expect(plan.pages[0].title).toBe('Scene 1. Gate')
  expect(plan.pages[0].links).toEqual([plan.pages[1].id])
  expect(plan.pages[0].text).toContain('world:')
  expect(plan.pages[2].text).toEqual('Привратник')
})
