import {get} from './api'
import {shallowRef} from 'vue'
import {tokens} from './rules'

type Entry={id:string,locale:string|null,revision:number,title:string,aliases:string[],kind:string}
export const index=shallowRef<Entry[]>([])
let loading:Promise<void>|undefined
let expires=0
export function invalidate() {expires=0;index.value=[]}
export function dictionary() {
  if(expires>Date.now()) return
  return loading??=get<Entry[]>('rules/mentions').then(rows=>{
    index.value=rows
    expires=Date.now()+60000
  }).finally(()=>loading=undefined)
}
const fold=(value:string)=>value.toLowerCase().replaceAll('ё','е')
const word=/[\p{L}\p{N}_]/u
export function matches(text:string,query='') {
  const search=fold(query.trim())
  const source=fold(text.replace(tokens,s=>' '.repeat(s.length)))
  const hits:{entry:Entry,start:number,label:string,target:string}[]=[]
  for(const entry of index.value) {
    const target=(entry.locale?'srd:'+entry.id+'/'+entry.locale:'card:'+entry.id)+'/'+entry.revision
    for(const name of [entry.title,...entry.aliases]) {
      const term=fold(name)
      if(!term || term.length>300 || /[[\]\n]/.test(term)) continue
      if(search) {
        if(term.includes(search)) {
          hits.push({entry,target,start:text.length,label:entry.title.replace(/[[\]\n]/g,' ')})
          break
        }
        continue
      }
      if(term.length<3) continue
      let start=source.indexOf(term)
      while(start>=0 && (word.test(source[start-1]||'')||word.test(source[start+term.length]||'')))
        start=source.indexOf(term,start+1)
      if(start>=0) {
        hits.push({entry,target,start,label:text.slice(start,start+term.length)})
        break
      }
    }
  }
  return hits.sort((a,b)=>search?Number(fold(b.label)===search)-Number(fold(a.label)===search):
    a.start-b.start||b.label.length-a.label.length).slice(0,6)
}
