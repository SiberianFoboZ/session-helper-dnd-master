import { nextTick, type InjectionKey } from 'vue'
import type {CardRef} from './cards'

export type RuleRef = {id:string,locale:string,revision:number}
export type RuleRow = RuleRef & {title:string,kind:string,section:string,snippet?:string}
export type Rule = RuleRow & {translation?:string,body:string,aliases:string[],path:string,commit:string,meta:Record<string,string>}
export type Insert = (text:string)=>boolean
export function insertAtSelection(field:HTMLTextAreaElement,update:(text:string)=>void):Insert {
  const {selectionStart:start,selectionEnd:end}=field
  return link=>{
    const text=field.value.slice(0,start)+link+field.value.slice(end)
    if(text.length>field.maxLength)return false
    update(text)
    nextTick(()=>{
      field.focus()
      field.setSelectionRange(start+link.length,start+link.length)
    })
    return true
  }
}
export const browserKey:InjectionKey<(rule?:RuleRef,insert?:Insert,viewOnly?:boolean)=>void> = Symbol('rules')

export async function readReference<T>(session:string,ref:RuleRef|CardRef) {
  const rule='locale' in ref
  if(session) {
    const target=(rule?'srd:'+ref.id+'/'+ref.locale:'card:'+ref.id)+'/'+ref.revision
    const saved=await fetch('/api/v1/sessions/'+session+'/references?target='+encodeURIComponent(target),{cache:'no-store'})
    if(saved.ok) return {data:await saved.json() as T,local:true}
  }
  const path=(rule?'rules/':'cards/')+ref.id+'/revisions/'+ref.revision+(rule?'?locale='+ref.locale:'')
  const response=await fetch('/api/v1/'+path)
  if(!response.ok) throw Error('Не удалось открыть редакцию. Проверьте доступность каталога.')
  return {data:await response.json() as T,local:false}
}

export function reference(rule:RuleRow) {
  const title=rule.title.replace(/[\[\]]/g,'')
  return '['+title+'](srd:'+rule.id+'/'+rule.locale+'/'+rule.revision+')'
}

export const tokens=/\[([^\[\]\n]{1,300})\]\((?:srd:([a-z0-9._-]{1,180})\/(ru|en)|(card|world):([a-f0-9-]{36}))\/(\d{1,9})\)/g

export function fragments(text:string) {
  const pieces:{label:string,rule?:RuleRef,card?:CardRef,world?:CardRef}[]=[]
  let start=0
  for(const m of text.matchAll(tokens)) {
    pieces.push({label:text.slice(start,m.index)})
    const revision=Number(m[6])
    if(m[4]==='world') pieces.push({label:m[1],world:{id:m[5],revision}})
    else if(m[4]) pieces.push({label:m[1],card:{id:m[5],revision}})
    else pieces.push({label:m[1],rule:{id:m[2],locale:m[3],revision}})
    start=m.index+m[0].length
  }
  pieces.push({label:text.slice(start)})
  return pieces
}
