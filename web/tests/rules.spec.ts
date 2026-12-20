import {test,expect} from '@playwright/test'
import {execFileSync} from 'node:child_process'
import {readFileSync} from 'node:fs'

test('После запуска доступны все записи локального SRD',async({request},info)=>{
  const out=info.outputPath('bundle')
  execFileSync(process.execPath,['../catalog-service/prepare.mjs','../rules/srd-5.1/upstream/docs',out])
  type Entry={id:string,locale:string|null,kind:string}
  const expected:Entry[]=JSON.parse(readFileSync(out+'/rules.json','utf8'))
  expect(Number(readFileSync(out+'/count','utf8'))).toBe(expected.length)
  const response=await request.get('/api/v1/rules/mentions')
  expect(response.ok()).toBeTruthy()
  const actual:Entry[]=await response.json()
  const key=(entry:Entry)=>[entry.id,entry.locale,entry.kind].join('/')
  expect(actual.filter(entry=>entry.locale!==null).map(key).sort()).toEqual(expected.map(key).sort())
})

test('Справочник SRD, поиск и редакции',async({request})=>{
  const path='/api/v1/rules'
  const list=async(params:Record<string,string>)=>{
    const r=await request.get(path,{params})
    expect(r.ok()).toBeTruthy()
    return r.json()
  }
  const result=await list({limit:'1'})
  expect(result.total).toBeGreaterThanOrEqual(768)
  expect(result.nextCursor).toBe(1)
  const next=await list({limit:'1',cursor:String(result.nextCursor)})
  expect(next.items[0].id).not.toBe(result.items[0].id)
  for(const [kind,q,title] of [
    ['SPELL','огненный шар','Fireball'],['ITEM','ЖЕЗЛ ОГНЕННЫХ ШАРОВ','Wand of Fireballs'],
    ['MONSTER','аболет','Аболет'],['RULE','saving throws','Спасброски'],
    ['CONDITION','ослепленное','Ослеплённое'],['ABILITY','скрытая атака','Скрытая атака']
  ]) {
    const {items}=await list({kind,q})
    const rule=items.find((item:{title:string})=>item.title===title)
    expect(rule,title).toBeTruthy()
    const url=path+'/'+rule.id+'/revisions/'+rule.revision+'?locale='+rule.locale
    const doc=await (await request.get(url)).json()
    expect(doc).toMatchObject(rule)
    expect(doc.body.length).toBeGreaterThan(20)
    expect((await request.get(url.replace('/revisions/'+rule.revision,'/revisions/999999'))).status()).toBe(404)
  }
  expect((await request.get(path+'?limit=300')).status()).toBe(400)
})

test('Справочник можно открыть и закрыть с клавиатуры',async({page},info)=>{
  await page.goto('/')
  await page.getByRole('button',{name:'Справочник SRD'}).click()
  await page.getByLabel('Тип правила').selectOption('SPELL')
  await page.getByPlaceholder('Название или раздел').fill('Fireball')
  await page.locator('.hit').first().click()
  await expect(page.locator('article h2')).toHaveText('Fireball')
  await page.screenshot({path:info.outputPath('rule.png')})
  await page.getByText('К поиску').click()
  await expect(page.getByPlaceholder('Название или раздел')).toHaveValue('Fireball')
  await page.keyboard.press('Escape')
  await expect(page.getByRole('dialog')).toHaveCount(0)
})
