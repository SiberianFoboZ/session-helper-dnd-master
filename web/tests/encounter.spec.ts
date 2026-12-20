import {test,expect} from '@playwright/test'
import {randomUUID} from 'node:crypto'

test('Подготовленный бой из SRD запускается со страницы и принимает подкрепление',async({page,request})=>{
  page.setDefaultTimeout(5000)
  const button=(name:string)=>page.getByRole('button',{name,exact:true})
  const field=(name:string)=>page.getByLabel(name,{exact:true})
  const post=async(path:string,data:object,version?:number)=>{
    const res=await request.post('/api/v1/'+path,{data,headers:{'Idempotency-Key':randomUUID(),
      ...(version?{'If-Match':'"'+version+'"'}:{})}})
    expect(res.ok(),await res.text()).toBeTruthy()
    return res.json()
  }
  const campaignId=(await post('campaigns',{name:'Лес '+randomUUID()})).id
  const session=(await post('sessions',{campaignId,title:'Лагерь'})).id
  await page.goto('/#'+session)
  await button('Персонажи').click()
  await button('Добавить персонажа').click()
  await field('Имя персонажа').fill('Тара')
  await button('Сохранить персонажа').click()
  await expect(button('Открыть лист')).toBeVisible()
  await button('Закрыть персонажей').click()
  await button('Подготовить бой').click()
  await field('Поиск существ').fill('квиппер')
  await button('Квиппер').click()
  await expect(field('Бонус инициативы')).toHaveValue('3')
  await button('Убрать противника').click()
  await field('Поиск существ').fill('гоблин')
  await button('Гоблин').click()
  await expect(field('КБ')).toHaveValue('15')
  await expect(field('Хиты')).toHaveValue('7')
  await expect(field('Бонус инициативы')).toHaveValue('2')
  await field('Количество').fill('3')
  await button('Сохранить бой').click()
  await expect(page.getByRole('status')).toHaveText('Сохранено')
  await page.reload()
  await expect(page.getByText('3 × Гоблин')).toBeVisible()
  const readPlan=async(id:string)=>(await (await request.get('/api/v1/sessions/'+id+'/plan')).json()).plan
  const first=(await readPlan(session)).pages[0]
  const template=await post('sessions/'+session+'/templates',{name:'Засада',pageId:first.id},2)
  const other=await post('sessions',{campaignId,title:'Копия'})
  await post('sessions/'+other.id+'/scenes',{templateId:template.id},1)
  expect((await readPlan(other.id)).pages[1].enemies).toEqual(first.enemies)
  try{
    await button('Начать игру').click()
    await button('Начать бой сцены').click()
    await expect(page.locator('.turn')).toHaveCount(4)
    await expect(button('Начать бой сцены')).toBeDisabled()
    await expect(page.locator('.turn').filter({hasText:'Тара'})).toHaveCount(1)
    const goblin=page.locator('.turn').filter({hasText:'Гоблин 2'})
    await goblin.getByText('Урон').click()
    await expect(goblin).toContainText('6 / 7')
    await expect(page.locator('.turn').filter({hasText:'7 / 7'})).toHaveCount(2)
    await button('Изменить состав и состояния').click()
    await field('Поиск существ').fill('dire wolf')
    await button('Dire Wolf').click()
    await expect(field('Противник').last()).toHaveValue('Dire Wolf')
    await button('Сохранить очередь').click()
    await expect(page.locator('.turn')).toHaveCount(5)
    await expect(page.locator('.turn').filter({hasText:'Dire Wolf'})).toContainText('37 / 37')
    await expect(goblin).toContainText('6 / 7')
    await page.reload()
    await expect(page.locator('.turn')).toHaveCount(5)
    await expect(button('Начать бой сцены')).toBeDisabled()
  }finally{
    const state=await (await request.get('/api/v1/sessions/'+session)).json()
    if(state.status==='ACTIVE')await post('sessions/'+session+'/commands',{type:'FINISH',confirmed:true},state.version)
  }
})
