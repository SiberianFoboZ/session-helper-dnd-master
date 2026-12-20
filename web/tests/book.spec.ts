import {test,expect} from '@playwright/test'
import {randomUUID} from 'node:crypto'
import {chapters,candidates,extract,splitPages} from '../src/book'

test('Разметка приключения и блоки характеристик без явных префиксов',()=>{
  const parts=chapters([{number:1,text:'Глава 1. Гора\nЛис\nМаленький зверь, нейтральный\nКласс Защиты 12\nХиты 9\nСкорость 30 фт.\n8 14 10 3 12 7\nОпасность 1/4\nГлава 2. Ночь\nЗвон\n1-й уровень, вызов\nВремя накладывания: 1 действие\nДистанция: касание\nКомпоненты: В\nДлительность: 1 час\nСфера\nЧудесный предмет, редкий'}],'Путь')
  expect(parts.length).toBe(2)
  const list=candidates(parts)
  expect(list.map(x=>x.type)).toEqual(['MONSTER','SPELL','ITEM'])
  expect(extract('MONSTER','Лис',list[0].description).details).toMatchObject({ac:12,hp:9,stats:{wis:12},cr:'1/4'})
  expect(extract('SPELL','Звон',list[1].description).details).toMatchObject({school:'вызов',level:1})
  expect(splitPages('г'.repeat(70000)).map(s=>s.length)).toEqual([29999,29999,10002])
})

test('PDF с закладками → кампания, сессии, карточки и повторный импорт',async({page,request},info)=>{
  const suffix=randomUUID().slice(0,6)
  const names=['Лис '+suffix,'Кристалл '+suffix,'Звон '+suffix]
  await page.setContent(`<style>body{font:16px Arial}h1{font-size:28px}section{break-before:page}</style>
    <h1>Глава 1. В пути</h1><p>Впереди ждёт ${names[0]}.</p>
    <p>Монстр: ${names[0]}<br>Маленький зверь, нейтральный<br>Класс защиты 12<br>Хиты 9<br>Скорость 30 фт.<br>8 14 10 3 12 7<br>Опасность 1/4<br>Действия<br>Укус. Урон 1к4.</p>
    <section><h1>Глава 2. Башня</h1><p>Туманный шаг открывает проход.</p>
    <p>Предмет: ${names[1]}<br>Чудесный предмет, редкий<br>Светится рядом с водой.</p>
    <p>Заклинание: ${names[2]}<br>1-й уровень, вызов<br>Время накладывания: 1 действие<br>Дистанция: 30 футов<br>Компоненты: В<br>Длительность: 1 час<br>Слышен звук колокола.</p></section>`)
  const pdf=await page.pdf({outline:true,tagged:true})
  const button=(name:string)=>page.getByRole('button',{name,exact:true})
  const run=async(repeat=false)=>{
    await page.goto('/')
    await button('Импорт PDF').click()
    await page.getByLabel(/Книга приключения/).setInputFiles({name:'Поход '+suffix+'.pdf',mimeType:'application/pdf',buffer:pdf})
    const modal=page.getByRole('dialog',{name:'Импорт PDF'})
    await expect(modal.getByLabel('Глава',{exact:true}).locator('option')).toHaveCount(2)
    await button('Найти объекты · глав 2').click()
    await expect(modal.locator('details')).toHaveCount(3)
    if(!repeat)await page.screenshot({path:info.outputPath('book.png')})
    await button('Создать кампанию и карточки').click()
    await expect(modal).toContainText('Новых карточек — '+(repeat?0:3)+', из них требуют заполнения — 0')
    await button('Открыть кампанию').click()
    await expect(page.locator('.session-card')).toHaveCount(2)
  }
  await run()
  await page.locator('.session-card').last().click()
  await expect(page.getByLabel('Текст страницы')).toHaveValue(/srd:srd51.spell.misty-step/)
  await button('Подготовить материалы').click()
  await expect(page.getByText(/Материалы готовы · [1-9]/)).toBeVisible({timeout:10000})
  await page.locator('.reference').filter({hasText:names[2]}).first().click()
  await expect(page.getByRole('dialog',{name:'Мои карточки'})).toContainText('Уровень 1')
  await button('Закрыть карточки').click()
  for(const name of names){
    const rows=await (await request.get('/api/v1/cards',{params:{q:name,tag:'PDF'}})).json()
    expect(rows.items).toHaveLength(1)
  }
  await run(true)
})

test('Неполная карточка PDF хранит исходный текст и заполняется позже',async({request,page})=>{
  const name='Страж '+randomUUID().slice(0,6)
  const card=extract('MONSTER',name,'Маленький зверь\nХиты 12\nКласс защиты 14')
  card.tags=['PDF']
  const params={headers:{'Idempotency-Key':randomUUID()},data:[card]}
  const response=await request.post('/api/v1/cards/book',params)
  expect(response.ok(),await response.text()).toBeTruthy()
  const [item]=(await response.json()).items
  expect(item.partial).toBe(true)
  expect((await (await request.post('/api/v1/cards/book',params)).json()).items[0]).toEqual(item)
  await page.goto('/')
  await page.getByRole('button',{name:'Мои карточки'}).click()
  await page.getByPlaceholder('Поиск карточек').fill(name)
  await page.locator('.entry-card').filter({hasText:name}).click()
  const modal=page.getByRole('dialog',{name:'Мои карточки'})
  await expect(modal).toContainText('заполните недостающие характеристики')
  await modal.getByText('Изменить',{exact:true}).click()
  await expect(modal.getByLabel('Класс защиты')).toHaveValue('14')
  await expect(modal.getByLabel('Хиты',{exact:true})).toHaveValue('12')
  await expect(modal.getByLabel('СИЛ',{exact:false}).first()).toHaveValue('')
})

test('Заклинание из русского SRD заполняет конструктор',async({page})=>{
  await page.goto('/')
  await page.getByRole('button',{name:'Справочник SRD'}).click()
  await page.getByPlaceholder('Название или раздел').fill('Благословение')
  await page.locator('.hit').filter({hasText:'Благословение'}).first().click()
  await page.getByText('Создать на основе').click()
  const editor=page.getByRole('dialog',{name:'Мои карточки'})
  await expect(editor.getByLabel('Уровень')).toHaveValue('1')
  await expect(editor.getByLabel('Школа')).toHaveValue('очарование')
  await expect(editor.getByLabel('Концентрация')).toBeChecked()
})
