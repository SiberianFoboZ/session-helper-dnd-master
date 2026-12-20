// Compile the immutable distribution once, during docker build.
import {readFileSync, readdirSync, mkdirSync, writeFileSync} from 'node:fs'
import {join} from 'node:path'
import {createHash} from 'node:crypto'
import assert from 'node:assert/strict'

const [, , root, output] = process.argv
const commit='07425b6e88e41e8b72868b87fccbd42c5bb2711d'
const aliases=JSON.parse(readFileSync(new URL('./aliases.json',import.meta.url),'utf8'))
const hash=s=>createHash('sha256').update(s).digest('hex')
const rows=[]
const seen=new Set()
const sources=readdirSync(root,{recursive:true}).map(p=>p.replaceAll('\\','/'))
  .filter(p=>p.endsWith('.md') && p!=='about-project.md').sort()
assert(sources.length>=768,'Incomplete SRD source')
for(const key of Object.keys(aliases)) assert(sources.includes(key),key)

for (const path of sources) {
  const text=readFileSync(join(root,path),'utf8').replace(/\r+\n/g,'\n')
  const locale=/[а-яё]/i.test(text)?'ru':'en'
  const type=path.startsWith('spellcasting/spells/')?'SPELL':
    path.startsWith('gamemaster_rules/magic_items/')?'ITEM':
    path.startsWith('gamemaster_rules/monsters/')?'MONSTER':'RULE'
  const bestiary=/\/(monstersa-z|srd-bestiary-misc-creatures)\.md$/.test(path)
  const headings=[...text.matchAll(/^(#{1,6})[ \t]+(.+)$/gm)]
  assert(headings.length,path)
  const parents=[]
  const name=path.split('/').at(-1).slice(0,-3).replaceAll('_','-')
  const base='srd51.'+type.toLowerCase()+'.'+(name==='index'?path.split('/').slice(0,-1).join('.')+'.index':name)
  const meta={}
  for (const line of text.slice(0,headings[0].index).split('\n')) {
    const m=line.match(/^(name|level|school|classes|cr|type):\s*(.*)$/i)
    if(m) meta[m[1]]=m[2].trim()
    else if(meta.classes && line.trim()) meta.classes+=', '+line.trim()
  }
  for (const [i,h] of headings.entries()) {
    if (i && type!=='RULE') break
    const level=h[1].length
    const title=h[2].replace(/[*`]/g,'').trim()
    while(parents.length && parents.at(-1).level>=level) parents.pop()
    const section=parents.map(p=>p.title).join(' › ')
    parents.push({title,level})
    const next=headings.slice(i+1).find(x=>x[1].length<=level)
    const end=(!i && !bestiary)?text.length:(next?.index??text.length)
    const body=text.slice(h.index+h[0].length,end).trim()
    if (i && !body) continue
    const kind=bestiary && level>=4?'MONSTER':
      i && path==='rules/conditions.md'?'CONDITION':
      level>=3 && path.startsWith('character/classes/')?'ABILITY':type
    let id=base
    if (i || bestiary) id+='.'+hash(section+'>'+title).slice(0,16)
    if (seen.has(id) && i) id+='.'+hash(body).slice(0,10)
    assert(!seen.has(id),id)
    seen.add(id)
    rows.push({id,kind,title,locale,section,body,path,commit,meta,
      aliases:i?[]:aliases[path]||[]})
  }
}
const translations=JSON.parse(readFileSync(join(process.argv[4]||join(root,'../../ru'),'spells.json'),'utf8'))
for(const [key,t] of Object.entries(translations)) {
  const original=rows.find(row=>row.path==='spellcasting/spells/'+key+'.md' && row.locale==='en')
  assert(original && !rows.some(row=>row.id===original.id && row.locale==='ru'),key)
  for(const field of ['title','school','time','range','components','duration','body']) assert(t[field]?.trim(),field)
  const body=`_${t.school}_

**Время накладывания** ${t.time}
**Дистанция** ${t.range}
**Компоненты** ${t.components}
**Длительность** ${t.duration}

${t.body}`
  rows.push({...original,locale:'ru',title:t.title,aliases:[original.title],body,translation:'project'})
}
const json=JSON.stringify(rows)
const digest=hash(json)
console.log(sources.length,'files',rows.length,'entries',Buffer.byteLength(json),'bytes',digest)
if(output) {
  mkdirSync(output,{recursive:true})
  writeFileSync(join(output,'rules.json'),json)
  writeFileSync(join(output,'digest'),digest)
  writeFileSync(join(output,'count'),String(rows.length))
}
