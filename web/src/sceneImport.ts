import {tokens} from './rules'
import {normalize,splitPages,type Chapter} from './book'

export const labels={NPC:'Персонаж',PLACE:'Локация',QUEST:'Квест'}
type Kind=keyof typeof labels
export type Subject={kind:Kind,id:string,name:string,description:string,chapter:number,include:boolean}
const heading=/^(?:сцена|scene)\s+(\d+)(?=[\s.:—–-]|$).*$/gimu
const subject=/^(npc|нип|персонаж|локация|место|location|place|quest|квест|задание)\s*[:—–-]\s*(.+)$/i
export function subjects(list:Chapter[]){
  const found:Subject[]=[],seen=new Set<string>()
  list.forEach((c,chapter)=>{
    if(!c.include)return
    const lines=c.text.split('\n').map(s=>s.trim())
    for(let i=0;i<lines.length;i++){
      const m=subject.exec(lines[i])
      if(!m)continue
      const kind:Kind=/npc|нип|персонаж/i.test(m[1])?'NPC':/quest|квест|задание/i.test(m[1])?'QUEST':'PLACE'
      const name=m[2].slice(0,120).trim(),key=kind+normalize(name)
      if(seen.has(key))continue
      seen.add(key)
      let end=i+1
      while(end<lines.length&&lines[end]&&!subject.test(lines[end])&&!/^(?:сцена |scene |(?:монстр|предмет|заклинание|item|spell|monster)\s*[:—–-])/i.test(lines[end]))end++
      const description=lines.slice(i+1,end).join('\n').slice(0,kind==='QUEST'?2000:8000)
      found.push({id:crypto.randomUUID(),kind,name,description,chapter,include:true})
    }
  })
  return found
}

export function scenes(raw:string,title:string){
  const starts=[...raw.matchAll(heading)]
  const pages:string[]=[],titles:string[]=[],edges:number[][]=[]
  const targets=new Map<string,number>()
  const branches=new Map<number,string[]>()
  for(let i=0;i<Math.max(starts.length,1);i++){
    const start=starts[i]
    const text=raw.slice(i?start.index:0,starts[i+1]?.index)
    if(start)targets.set(start[1],pages.length)
    const chunks=splitPages(text)
    for(const [j,chunk] of chunks.entries()){
      pages.push(chunk)
      const label=start?.[0].replace(tokens,'$1')||title
      titles.push(chunks.length===1?label.slice(0,120):label.slice(0,110)+' · '+(j+1))
    }
    const refs=[...text.matchAll(/(?:к сцене|в сцену|см\. сцену|to scene|see scene)\s+(\d+)/gi)]
    branches.set(pages.length-1,refs.map(m=>m[1]))
  }
  for(let i=0;i<pages.length;i++){
    const links=new Set<number>()
    for(const ref of branches.get(i)||[]){
      const target=targets.get(ref)
      if(target!==undefined&&target!==i)links.add(target)
    }
    if(!links.size&&i+1<pages.length)links.add(i+1)
    edges.push([...links])
  }
  return {pages,titles,edges}
}

export async function translate(text:string,progress:(n:number,total:number)=>void,signal:AbortSignal){
  const parts:string[]=[]
  while(text.length>0){
    let end=Math.min(text.length,700)
    if(end<text.length){
      const space=Math.max(text.lastIndexOf('\n',end),text.lastIndexOf(' ',end))
      if(space>350)end=space
      if(/[\uD800-\uDBFF]/.test(text[end-1]))end--
    }
    parts.push(text.slice(0,end))
    text=text.slice(end).trimStart()
  }
  const result:string[]=[]
  for(const [i,part] of parts.entries()){
    progress(i+1,parts.length)
    const r=await fetch('/api/v1/rules/translate',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({text:part}),signal})
    if(!r.ok)throw Error('Не удалось перевести главу. Проверьте готовность модели Ollama.')
    result.push((await r.json()).response)
  }
  return result.join('\n')
}
