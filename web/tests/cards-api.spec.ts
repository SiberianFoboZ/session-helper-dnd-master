import { test,expect } from '@playwright/test'
import { randomUUID } from 'node:crypto'
import { readFileSync } from 'node:fs'

test('Редакции четырёх типов, проверка полей, конфликт, архив и повтор',async({request})=>{
  const examples=JSON.parse(readFileSync('../examples/session.json','utf8')).plan.cards
  const path='/api/v1/cards'
  const headers=(version?:number)=>({'Idempotency-Key':randomUUID(),...(version?{'If-Match':'"'+version+'"'}:{})})
  for(const {id:_,revision:__,...card} of examples){
    const tag=randomUUID()
    card.tags=[tag]
    const create={data:card,headers:headers()}
    const r=await request.post(path,create)
    expect(r.status(),await r.text()).toBe(201)
    const first=await r.json()
    expect(await (await request.post(path,create)).json()).toEqual(first)
    const url=path+'/'+first.id
    const updated={...card,name:card.name+' II'}
    const invalid=await request.put(url,{headers:headers(1),data:{...card,name:'  '}})
    expect(invalid.status()).toBe(422)
    const edit=await request.put(url,{headers:headers(1),data:updated})
    expect(edit.status(),await edit.text()).toBe(200)
    expect((await request.put(url,{headers:headers(1),data:updated})).status()).toBe(412)
    const list=await (await request.get(path,{params:{tag,type:card.type,q:updated.name.toLowerCase()}})).json()
    expect(list.items).toHaveLength(1)
    expect(list.items[0]).toMatchObject({id:first.id,revision:2,tags:[tag]})
    expect(await (await request.get(url)).json()).toMatchObject(updated)
    const archive=await request.patch(url,{headers:headers(2),data:{archived:true}})
    expect(archive.status()).toBe(200)
    expect((await (await request.get(path,{params:{tag}})).json()).items).toHaveLength(0)
    expect((await request.put(url,{headers:headers(3),data:updated})).status()).toBe(409)
    expect(await (await request.get(url+'/revisions/1')).json()).toMatchObject(card)
    expect((await request.patch(url,{headers:headers(3),data:{archived:false}})).status()).toBe(200)
    expect(await (await request.get(url)).json()).toMatchObject({version:4,revision:2,archived:false})
  }
  const {id,revision,...m}=examples[0]
  for(const bad of [{hp:0},{cr:'1/3'},{stats:{...m.details.stats,str:31}},{ac:1.5},{unknown:'x'}]){
    expect((await request.post(path,{headers:headers(),data:{...m,details:{...m.details,...bad}}})).status()).toBe(422)
  }
})
