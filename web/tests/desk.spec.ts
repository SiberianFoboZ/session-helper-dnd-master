import {test,expect} from '@playwright/test'
import {randomUUID} from 'node:crypto'
import {readFileSync} from 'node:fs'

const base='/api/v1/'
const headers=(v?:number)=>({'Idempotency-Key':randomUUID(),...(v?{'If-Match':'"'+v+'"'}:{})})

test('Цвета, подсказка и ссылки в описании маркера',async({page,request},info)=>{
  const campaignId=(await (await request.post(base+'campaigns',{headers:headers(),data:{name:'Карта '+randomUUID()}})).json()).id
  const id=(await (await request.post(base+'sessions',{headers:headers(),data:{campaignId,title:'Башня'}})).json()).id
  const png=await page.evaluate(()=>{
    const canvas=document.createElement('canvas')
    canvas.width=600;canvas.height=400
    return canvas.toDataURL().split(',')[1]
  })
  const imageId=(await (await request.post(base+'campaigns/'+campaignId+'/images',{
    headers:{'Content-Type':'image/png'},data:Buffer.from(png,'base64')
  })).json()).id
  const url=base+'sessions/'+id+'/plan'
  const markers=['red','green','blue','purple','orange',undefined].map((color,i)=>({
    x:0.04+i*0.18,y:0.5,label:'Точка '+i,note:'Стража',color
  }))
  const data={pages:[{id:randomUUID(),title:'Зал',text:'',items:[],pictures:[{imageId,title:'Башня',markers}]}]}
  expect((await request.put(url,{headers:headers(1),data})).status()).toBe(200)
  markers[0].color='unknown'
  expect((await request.put(url,{headers:headers(2),data})).status()).toBe(422)
  await page.goto('/#'+id)
  const pins=page.locator('figure .marker')
  await expect(pins).toHaveCount(6)
  expect(new Set(await pins.evaluateAll(nodes=>nodes.map(n=>getComputedStyle(n).backgroundColor))).size).toBe(6)
  await pins.last().focus()
  await expect(page.getByRole('tooltip')).toContainText('Без категории')
  await page.getByLabel('Маркеры карты').selectOption('4')
  await expect(page.getByLabel('Название маркера')).toHaveValue('Точка 4')
  await page.keyboard.press('Escape')
  await pins.first().click()
  const modal=page.getByRole('dialog',{name:'Маркер карты'})
  const note=modal.getByLabel('Описание маркера')
  await note.fill('Охраняет: ')
  await modal.getByText('Ссылка на правило').click()
  await page.getByPlaceholder('Название или раздел').fill('гоблин')
  await page.locator('.hit').filter({hasText:'Гоблин'}).first().click()
  await page.getByRole('button',{name:'Вставить ссылку'}).click()
  await expect(note).toHaveValue(/Охраняет: \[Гоблин\]\(srd:/)
  await modal.getByText('Сохранить маркер').click()
  await expect(page.getByRole('status')).toHaveText('Сохранено')
  await page.reload()
  await pins.first().hover()
  const tip=page.getByRole('tooltip')
  await expect(tip).toContainText('Охраняет: Гоблин')
  await expect(tip).not.toContainText('srd:')
  await page.screenshot({path:info.outputPath('markers.png')})
  await pins.first().click()
  await modal.getByRole('button',{name:'Гоблин'}).click()
  await expect(page.getByRole('dialog',{name:'Справочник SRD'})).toContainText('Гоблин')
})

test('Карта и тайная заметка в редакторе, шаблоне и скачанной кампании',async({page,request},info)=>{
  const name='Берег '+randomUUID().slice(0,6)
  async function post(url:string,data:object,v?:number){
    const r=await request.post(base+url,{headers:headers(v),data})
    expect(r.ok(),await r.text()).toBeTruthy()
    return (await r.json()).id
  }
  const campaignId=await post('campaigns',{name})
  const id=await post('sessions',{campaignId,title:'В заливе'})
  const place=await post('campaigns/'+campaignId+'/objects',{kind:'PLACE',name:'Пещера'})
  const button=(name:string)=>page.getByRole('button',{name,exact:true})
  const plan=async(id:string)=>(await (await request.get(base+'sessions/'+id+'/plan')).json()).plan
  await page.goto('/#'+id)
  const editor=page.getByLabel('Текст страницы')
  await editor.fill('Утёс')
  await editor.selectText()
  await button('Жирный').click()
  await button('Просмотр').click()
  await expect(page.locator('.formatted strong')).toHaveText('Утёс')
  await editor.fill('## Утёс\n- **[Вход в *пещеру*](world:'+place+'/1)**\n- *Лестница*\n> Не шуметь')
  await expect(page.locator('.formatted h3')).toHaveText('Утёс')
  await expect(page.locator('.formatted li strong button')).toHaveText('Вход в *пещеру*')
  await expect(page.locator('.formatted li em')).toHaveText('Лестница')
  await expect(page.locator('.formatted blockquote')).toContainText('Не шуметь')
  await button('Заметка мастера').click()
  await page.getByLabel('Скрытая заметка').fill('За уступом ловушка')
  await button('Настроить панель').click()
  await page.getByLabel('Компактный вид').check()
  const image=await page.evaluate(()=>{
    const c=document.createElement('canvas')
    c.width=620;c.height=320
    const ctx=c.getContext('2d')!
    ctx.fillStyle='#a2cace';ctx.fillRect(0,0,620,320)
    ctx.beginPath();ctx.ellipse(300,110,190,90,0,0,2*Math.PI)
    ctx.fillStyle='#e6dabc';ctx.fill()
    return c.toDataURL().split(',')[1]
  })
  await expect(page.getByRole('status')).toHaveText('Сохранено')
  await page.getByLabel('Файл изображения').setInputFiles({name:'Остров.png',mimeType:'image/png',buffer:Buffer.from(image,'base64')})
  await button('Поставить маркер').click()
  await page.locator('figure img').click({position:{x:90,y:70}})
  await page.getByLabel('Название маркера').fill('Вход')
  await button('Проверка навыка').click()
  await page.getByLabel('Описание маркера').fill('Проход у воды')
  await page.getByLabel('Объект маркера').selectOption(place)
  await button('Переместить').click()
  await page.locator('figure img').click({position:{x:130,y:90}})
  await expect(page.getByRole('status')).toHaveText('Сохранено')
  await page.reload()
  await expect(page.locator('.quick')).toHaveClass(/compact/)
  await expect(page.getByLabel('Скрытая заметка')).toHaveCount(0)
  await button('Маркер 1 · Вход').click()
  await expect(page.getByLabel('Описание маркера')).toHaveValue('Проход у воды')
  await expect(button('Проверка навыка')).toHaveAttribute('aria-pressed','true')
  await button('Враги').click()
  await page.keyboard.press('Escape')
  const original=(await plan(id)).pages[0]
  expect(original.pictures[0].markers[0].color).toBe('purple')
  const templateId=await post('sessions/'+id+'/templates',{name:'Место',pageId:original.id},(await (await request.get(base+'sessions/'+id)).json()).version)
  const next=await post('campaigns/'+campaignId+'/drafts',{templateId,title:'Возвращение'})
  expect((await plan(next)).pages[0]).toMatchObject({pictures:original.pictures,secret:original.secret})
  await button('Начать игру').click()
  try{
    await expect(button('Завершить')).toBeVisible()
    await expect(page.getByText('За уступом ловушка')).toHaveCount(0)
    await button('Маркер 1 · Вход').hover()
    await expect(page.getByRole('tooltip')).toContainText('Проверка навыка')
    await expect(page.getByRole('tooltip')).toContainText('Проход у воды')
    await button('Маркер 1 · Вход').click()
    await expect(page.getByText('Проход у воды')).toBeVisible()
    await page.setViewportSize({width:390,height:844})
    await page.screenshot({path:info.outputPath('map.png'),fullPage:true})
    await button('Открыть объект кампании').click()
    await expect(page.getByRole('dialog',{name:'Мир кампании'})).toContainText('Пещера')
    await button('Закрыть мир кампании').click()
    await button('Закрыть маркер').click()
    await button('Заметка мастера').click()
    await expect(page.getByText('За уступом ловушка')).toBeVisible()
    await button('Добавить личную запись').click()
    await page.getByLabel('Текст личной записи').fill('Стражник подкуплен')
    await button('Сохранить запись').click()
    await expect(page.getByText('Стражник подкуплен')).toBeVisible()
    await expect(page.locator('.journal')).not.toContainText('Стражник подкуплен')
    await button('Завершить').click()
    await button('Сохранить в истории').click()
    await expect(button('Завершить')).toHaveCount(0)
  }finally{
    const s=await (await request.get(base+'sessions/'+id)).json()
    if(s.status==='ACTIVE')await post('sessions/'+id+'/commands',{type:'FINISH',confirmed:true},s.version)
  }
  const recap=await (await request.get(base+'sessions/'+next+'/recap')).json()
  expect(JSON.stringify(recap)).not.toContain('Стражник подкуплен')
  expect(JSON.stringify(recap)).not.toContain('За уступом ловушка')
  await page.goto('/#'+campaignId)
  await button('Перенос кампании').click()
  const download=page.waitForEvent('download')
  await button('Скачать кампанию').click()
  const file=await (await download).path()
  const archive=JSON.parse(readFileSync(file,'utf8'))
  expect(archive.images).toHaveLength(1)
  expect(archive.sessions).toHaveLength(2)
  await page.getByLabel(/Архив кампании/).setInputFiles(file)
  await button('Импортировать копию').click()
  await expect(page.getByRole('heading',{name:name+' · копия'})).toBeVisible()
  const other=page.url().split('#')[1]
  expect(other).not.toBe(campaignId)
  const restored=await (await request.get(base+'campaigns/'+other+'/export')).json()
  expect(restored.images).toEqual(archive.images)
  expect(restored.sessions.find((s:any)=>s.status==='FINISHED').progress.masterNotes[original.id]).toBe('Стражник подкуплен')
  expect(restored.sessions.find((s:any)=>s.status==='FINISHED').journal).toEqual(archive.sessions.find((s:any)=>s.status==='FINISHED').journal)
  await page.locator('.session-card').filter({hasText:'Возвращение'}).click()
  await expect(page.locator('figure img')).toHaveJSProperty('naturalWidth',620)
  await button('Маркер 1 · Вход').click()
  await expect(page.getByLabel('Объект маркера')).toHaveValue(place)
  await expect(button('Проверка навыка')).toHaveAttribute('aria-pressed','true')
  await button('Закрыть маркер').click()
  await button('Заметка мастера').click()
  await expect(page.getByLabel('Скрытая заметка')).toHaveValue('За уступом ловушка')
  archive.sessions[0].plan.pages[0].pictures[0].markers[0].x=1.5
  const count=async()=>(await (await request.get(base+'campaigns')).json()).items.length
  const before=await count()
  expect((await request.post(base+'campaigns/import',{data:archive,headers:headers()})).status()).toBe(422)
  expect(await count()).toBe(before)
  expect((await request.post(base+'campaigns/'+other+'/images',{data:Buffer.from('invalid'),headers:{'Content-Type':'image/png'}})).status()).toBe(422)
})
