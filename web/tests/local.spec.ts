import {test,expect} from '@playwright/test'
import {randomUUID} from 'node:crypto'

test('Локальный мастер открывает журнал без почты и cookie',async({page,request})=>{
  const api='/api/v1/'
  const me=await (await request.get(api+'auth/me')).json()
  expect(me).toMatchObject({local:true,account:{login:'session-manager'}})
  expect((await request.storageState()).cookies).toEqual([])
  for(const path of ['campaigns','sessions','history','cards','rules']){
    expect((await request.get(api+path)).status()).toBe(200)
  }
  for(const action of ['code','verify','logout']){
    const result=await request.post(api+'auth/'+action,{data:{}})
    expect(result.status()).toBe(404)
  }
  const name='Локальная кампания '+randomUUID()
  const created=await request.post(api+'campaigns',{data:{name},headers:{'Idempotency-Key':randomUUID()}})
  expect(created.status()).toBe(201)
  await page.goto('/#'+(await created.json()).id)
  await expect(page.getByText('Локально · session-manager')).toBeVisible()
  await expect(page.getByRole('heading',{name})).toBeVisible()
  await expect(page.getByRole('button',{name:/Выйти/})).toHaveCount(0)
  await expect(page.getByLabel('Электронная почта')).toHaveCount(0)
  expect((await (await page.request.get(api+'auth/me')).json()).account.id).toBe(me.account.id)
})
