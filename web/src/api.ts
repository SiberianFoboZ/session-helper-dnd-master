export type Campaign = {id:string,name:string}
export type Session = {id:string,campaignId:string,title:string,status:'DRAFT'|'ACTIVE'|'FINISHED',version:number,summary:string,updatedAt:string}
export type MarkerColor='red'|'green'|'blue'|'purple'|'orange'
export type Marker={x:number,y:number,label:string,note:string,objectId?:string|null,color?:MarkerColor|null}
export type Picture={imageId:string,title:string,markers:Marker[]}
export type Enemy={name:string,count:number,ac:number,hp:number,bonus:number,source:string}
export type Page = {enemies?:Enemy[],secret?:string,pictures?:Picture[],id:string,title:string,text:string,items:{id:string,text:string}[],links:string[],pins:string[]}
export type Plan = {pages:Page[],globalPins:string[]}
export type Detail = Session & {progress:null|{
  masterNotes?:Record<string,string>,currentPageId:string,backStack:string[],pageStates:Record<string,string>,checkedItemIds:string[]
}}
export type Entry = {seq:number,latestSeq:number,type:string,at:string,pageId:string|null,payload:{
  noteId?:string,
  text?:string,status?:string,checked?:boolean,itemId?:string,summary?:string
}}
export type Journal = {items:Entry[],hasEarlier:boolean}
export type Result = {id:string,version:number,status:Session['status']}

export async function get<T>(path:string):Promise<T> {
  const response = await fetch('/api/v1/'+path,{cache:'no-store'})
  if(response.status===401)location.reload()
  if (!response.ok) throw Error('Не удалось открыть данные. Проверьте подключение.')
  return response.json()
}

// Retain the same key for a retry if the response was lost.
export async function write<T=Result>(path:string, data:unknown, version?:number, method=path.endsWith('/plan')?'PUT':'POST'):Promise<T> {
  const body = JSON.stringify(data)
  const pending = 'pending:'+method+':'+path
  const last = JSON.parse(sessionStorage.getItem(pending) || 'null')
  const key = last?.body === body && last.version === version ? last.key : crypto.randomUUID()
  try { sessionStorage.setItem(pending,JSON.stringify({body,version,key})) }
  catch { sessionStorage.removeItem(pending) } // An oversized plan can still be saved on the server.
  const headers:Record<string,string> = {'Content-Type':'application/json','Idempotency-Key':key}
  if (version !== undefined) headers['If-Match'] = '"'+version+'"'
  const response = await fetch('/api/v1/'+path,{method,headers,body})
  if(response.status===401)location.reload()
  if (!response.ok) {
    const problem = await response.json().catch(()=>null)
    throw Error(problem?.message || 'Не удалось сохранить. Повторите действие.')
  }
  const result = await response.json()
  sessionStorage.removeItem(pending)
  return result
}
