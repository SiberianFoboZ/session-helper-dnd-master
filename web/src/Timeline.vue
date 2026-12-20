<script setup lang="ts">
import { computed,ref,watch,onBeforeUnmount } from 'vue'
import { ChevronRight, Search, ScrollText, RotateCcw } from 'lucide-vue-next'
import type {Campaign,Session} from './api'

type Game={
  sessionId:string,campaignName:string,title:string,summary:string,finishedAt:string,
  doneCount?:number,skippedCount?:number,pageCount?:number,noteCount?:number
}
type Page={items:Game[],nextCursor:string|null}
const props=defineProps<{games:Session[],campaigns:Campaign[]}>()
const emit=defineEmits<{open:[id:string]}>()
const query=ref('')
const campaign=ref('')
const start=ref('')
const end=ref('')
const rows=ref<Game[]>([])
const next=ref<string|null>(null)
const loading=ref(false)
const unavailable=ref(false)
const warning=ref('')
const filtered=computed(()=>!!(campaign.value||query.value||start.value||end.value))
let token=0
let timer:number
let attempts=0

function midnight(day:string,after=false) {
  const date=new Date(day+'T00:00:00')
  if(after) date.setDate(date.getDate()+1)
  return date
}
const fallback=computed(()=>props.games.filter(g=>{
  if(g.status!=='FINISHED'||campaign.value && g.campaignId!==campaign.value) return false
  const at=new Date(g.updatedAt)
  if(start.value && at<midnight(start.value)||end.value && at>=midnight(end.value,true)) return false
  return !query.value.trim()|| (g.title+' '+g.summary).toLowerCase().includes(query.value.trim().toLowerCase())
}).map(g=>({
  sessionId:g.id,finishedAt:g.updatedAt,title:g.title,summary:g.summary,
  campaignName:props.campaigns.find(c=>c.id===g.campaignId)?.name||'Кампания'
})))
const missing=computed(()=>{
  if(unavailable.value||query.value.trim()||warning.value) return []
  const included=new Set(rows.value.map(s=>s.sessionId))
  const last=rows.value.at(-1)
  return fallback.value.filter(g=>!included.has(g.sessionId)&&
    (!next.value||!last||Date.parse(g.finishedAt)>Date.parse(last.finishedAt)))
})
const timeline=computed<Game[]>(()=>{
  if(warning.value) return []
  if(unavailable.value) return fallback.value
  return [...rows.value,...missing.value].sort((a,b)=>Date.parse(b.finishedAt)-Date.parse(a.finishedAt))
})
const months=new Intl.DateTimeFormat('ru-RU',{month:'long',year:'numeric'})
const days=new Intl.DateTimeFormat('ru-RU',{day:'numeric',month:'short',hour:'2-digit',minute:'2-digit'})
function month(g:Game){return months.format(new Date(g.finishedAt))}
function clear() {query.value='';campaign.value='';start.value='';end.value=''}

async function search(more=false) {
  clearTimeout(timer)
  const id=++token
  loading.value=true
  warning.value=''
  const params=new URLSearchParams()
  if(query.value.trim()) params.set('q',query.value.trim())
  if(campaign.value) params.set('campaignId',campaign.value)
  if(start.value) params.set('from',midnight(start.value).toISOString())
  if(end.value) params.set('to',midnight(end.value,true).toISOString())
  if(more && next.value) params.set('cursor',next.value)
  try {
    if(start.value && end.value && start.value>end.value) {
      warning.value='Дата начала должна быть не позднее даты окончания.'
      return
    }
    const r=await fetch('/api/v1/history?'+params,{cache:'no-store',signal:AbortSignal.timeout(5000)})
    if(id!==token) return
    if(r.status===422) {warning.value='Добавьте значимое слово для поиска.';return}
    if(!r.ok) throw Error()
    const data:Page=await r.json()
    if(id!==token) return
    unavailable.value=false
    rows.value=more?[...rows.value,...data.items]:data.items
    next.value=data.nextCursor
    if(!more && missing.value.length && ++attempts<=5) timer=window.setTimeout(()=>search(),1600)
  } catch {
    if(id===token) {unavailable.value=true;next.value=null}
  } finally {if(id===token) loading.value=false}
}
watch([query,campaign,start,end],()=>{
  ++token
  clearTimeout(timer)
  attempts=0
  rows.value=[]
  next.value=null
  loading.value=true
  timer=window.setTimeout(()=>search(),250)
})
watch(()=>props.games,()=>{attempts=0;search()})
onBeforeUnmount(()=>{++token;clearTimeout(timer)})
search()
</script>

<template>
  <section class="history">
    <div class="row heading">
      <h1>История сессий</h1>
      <button class="secondary" aria-label="Обновить историю" :disabled="loading" @click="search()"><RotateCcw/>Обновить</button>
    </div>
    <form class="paper filters" @submit.prevent="search()">
      <label class="search"><Search/><input type="search" v-model="query" placeholder="Название, итоги или текст заметки" maxlength="300"></label>
      <label>Кампания<select v-model="campaign" aria-label="Кампания"><option value="">Все кампании</option>
        <option v-for="c in campaigns" :value="c.id" :key="c.id">{{c.name}}</option>
      </select></label>
      <label>С даты<input type="date" v-model="start"></label>
      <label>По дату<input type="date" v-model="end"></label>
      <button v-if="filtered" type="button" class="link" @click="clear">Сбросить</button>
    </form>
    <p v-if="warning" class="alert" role="alert">{{warning}}</p>
    <p v-else-if="unavailable" class="alert" role="status">Поиск по заметкам временно недоступен. В списке из журнала можно искать по фрагменту названия или итога.</p>
    <p v-else-if="!loading && missing.length" class="notice" role="status">Новые игры уже можно открыть. Поисковый индекс обновляется.</p>
    <p v-if="loading" role="status">Загрузка истории…</p>
    <div v-if="!loading&&!timeline.length&&!warning" class="empty">
      <ScrollText :size="38"/>
      <h3>{{filtered?'Ничего не найдено':'История пока пуста'}}</h3>
      <p>{{filtered?'Измените запрос или даты.':'Завершённые игры появятся здесь.'}}</p>
    </div>
    <template v-for="(g,i) in timeline" :key="g.sessionId">
      <h2 v-if="!i || month(timeline[i-1])!==month(g)" class="month">{{month(g)}}</h2>
      <div class="timeline">
        <a class="session-card" :href="'#'+g.sessionId" @click.exact.prevent="emit('open',g.sessionId)">
          <div class="grow">
            <div class="meta"><time :datetime="g.finishedAt">{{days.format(new Date(g.finishedAt))}}</time><small>{{g.campaignName}}</small></div>
            <h3>{{g.title}}</h3>
            <p v-if="g.summary">{{g.summary}}</p>
            <div v-if="g.pageCount!==undefined" class="counts">
              <span>Пройдено {{g.doneCount}}/{{g.pageCount}}</span>
              <span>Пропущено {{g.skippedCount}}</span><span>Заметок {{g.noteCount}}</span>
            </div>
          </div>
          <ChevronRight/>
        </a>
      </div>
    </template>
    <button class="secondary" v-if="next&&!warning" :disabled="loading" @click="search(true)">Показать ещё</button>
  </section>
</template>

<style scoped>
.heading{margin-top:0}
.filters{display:grid;grid-template-columns:minmax(0,1fr) minmax(0,1fr) minmax(0,1fr) auto;align-items:end;gap:14px;padding:18px;margin-bottom:24px}
.filters label{font-size:14px;font-weight:600;min-width:0}
.filters input,.filters select{font-size:16px;font-weight:400;display:block;margin-top:4px}
.filters .search{max-width:none;grid-column:1/-1}
.filters input[type=search]{margin:0}
.filters .link{padding:10px 2px}
.month{font-size:22px;margin:24px 0 12px}
.month::first-letter{text-transform:uppercase}
.timeline{border-left:1px solid #c6c9b7;position:relative;padding:0 0 14px 20px;margin-left:6px}
.timeline::before{content:'';width:10px;height:10px;border-radius:50%;background:#ae834c;position:absolute;left:-6px;top:32px}
.session-card{margin:0;padding:20px}
.session-card svg{flex:none}
.meta,.counts{display:flex;flex-wrap:wrap;gap:6px 16px;font-size:14px;align-items:center}
.meta{margin-bottom:6px}
time{font-weight:600;color:#806237}
.session-card p{margin:6px 0;display:-webkit-box;-webkit-line-clamp:3;-webkit-box-orient:vertical;overflow:hidden}
.counts{color:var(--muted);margin-top:10px}
.notice{color:var(--green)}
@media(max-width:860px){
  .filters{grid-template-columns:repeat(2,minmax(0,1fr));gap:10px;padding:12px}
  .filters label:nth-child(2){grid-column:1/-1}
  .heading{flex-wrap:wrap}
  .filters input[type=date]{font-size:14px;padding:9px 4px}
  .session-card{padding:14px}
}
@media(max-width:520px){
  .heading .secondary{font-size:0;gap:0;padding:9px}
  .heading h1{font-size:25px}
  .filters .link{padding:4px 0;margin:0}
}
</style>
