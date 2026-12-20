<script setup lang="ts">
import { computed, inject, provide, onMounted, onBeforeUnmount, ref, watch, nextTick } from 'vue'
import {worldKey,type Template} from './world'
const world=inject(worldKey)!
import SceneMedia from './SceneMedia.vue'
import Encounter from './Encounter.vue'
import Formatted from './Formatted.vue'
import Network from './Network.vue'
import Recap from './Recap.vue'
import QuickPanel from './QuickPanel.vue'
import Mentions from './Mentions.vue'
import RuleText from './RuleText.vue'
import { reference,type RuleRow,browserKey } from './rules'
import { libraryKey,snapshotKey,type Card } from './cards'
const library=inject(libraryKey)!
import { Bold, Italic, Heading, List, Quote, ImagePlus, Lock, ArrowDown, ArrowUp, Check, ChevronLeft, ChevronRight, CornerUpLeft, Flag, Play, Plus, Send, Trash2, X, Copy, ArrowUpRight } from 'lucide-vue-next'
import { get, write, type Detail, type Plan, type Entry, type Journal } from './api'

const props=defineProps<{id:string,canStartBattle:boolean}>()
const emit=defineEmits(['changed','finished','battle'])
const path='sessions/'+props.id
const openRules=inject(browserKey)!
const editor=ref<HTMLTextAreaElement>()
const composer=ref<HTMLTextAreaElement>()
const draftKey='draft:'+props.id
const noteKey='note:'+props.id
const plan=ref<Plan>({pages:[],globalPins:[]})
const cards=ref<Card[]>([])
provide(snapshotKey,ref=>cards.value.find(c=>c.id===ref.id&&c.revision===ref.revision))
const removed=new Set<string>()
const game=ref<Detail>()
const pageIndex=ref(0)
const page=computed(()=>plan.value.pages[pageIndex.value])
const targets=computed(()=>plan.value.pages.filter(p=>p!==page.value&&!page.value.links.includes(p.id)))
const draft=computed(()=>game.value?.status==='DRAFT')
const live=computed(()=>game.value?.status==='ACTIVE')
const progress=computed(()=>game.value?.progress)
const states:Record<string,string>={DONE:'Пройдена',SKIPPED:'Пропущена',IN_PROGRESS:'В работе',NOT_STARTED:'Не начата'}
const state=(id:string)=>progress.value?.pageStates[id] || 'NOT_STARTED'
const count=(status:string)=>plan.value.pages.filter(p=>state(p.id)===status).length
const journal=ref<Entry[]>([])
const onlyPage=ref(false)
const editDialog=ref<HTMLDialogElement>()
const editing=ref<Entry>()
const revised=ref('')
const versionsDialog=ref<HTMLDialogElement>()
type Version={seq:number,at:string,text:string}
const versions=ref<Version[]>([])
const nextVersion=ref<number|null>(null)
const versionsId=ref('')
const earlier=ref(false)
const log=ref<HTMLDivElement>()
const note=ref('')
const target=ref('')
const finishDialog=ref<HTMLDialogElement>()
const summary=ref('')
const error=ref('')
const storageWarning=ref(false)
const busy=ref(false)
const saving=ref(false)
const saved=ref('')
const dirty=computed(()=>draft.value && JSON.stringify(plan.value)!==saved.value)
const valid=computed(()=>plan.value.pages.every(p=>p.title.trim() && p.items.every(i=>i.text.trim())
  && (p.pictures||[]).every(img=>img.title.trim()&&img.markers.every(m=>m.label.trim()))))
const upload=ref<HTMLInputElement>()
const preview=ref(false)
const reveal=ref(false)
const masterDialog=ref<HTMLDialogElement>()
const personalText=ref('')
const personalNote=computed(()=>progress.value?.masterNotes?.[page.value.id]||'')
function editPersonal(){
  personalText.value=personalNote.value
  error.value=''
  masterDialog.value?.showModal()
}
watch([()=>page.value?.id,()=>game.value?.status],()=>{reveal.value=false;preview.value=false})
function format(mark:string,inline=false){
  const field=editor.value!
  const {selectionStart:start,selectionEnd:end,value}=field
  const first=inline||start===0?start:value.lastIndexOf('\n',start-1)+1
  const part=value.slice(first,end)
  const replacement=inline?mark+(part||'текст')+mark:part.split('\n').map(s=>mark+s).join('\n')
  if(value.length+replacement.length-part.length>field.maxLength){error.value='Недостаточно места для форматирования';return}
  page.value.text=value.slice(0,first)+replacement+value.slice(end)
  nextTick(()=>{field.focus();field.setSelectionRange(first+mark.length,first+replacement.length-(inline?mark.length:0))})
}
function attach(){
  const file=upload.value?.files?.[0]
  if(!file)return
  upload.value!.value=''
  const scene=page.value
  protect(async()=>{
    if(file.size>4194304||!['image/jpeg','image/png'].includes(file.type))throw Error('Выберите PNG или JPEG до 4 МиБ')
    const res=await fetch('/api/v1/campaigns/'+game.value!.campaignId+'/images',{method:'POST',body:file})
    if(!res.ok)throw Error((await res.json().catch(()=>null))?.message||'Не удалось сохранить изображение')
    const {id}=await res.json()
    scene.pictures??=[]
    scene.pictures.push({imageId:id,title:file.name.slice(0,120),markers:[]})
  })
}
let timer:number
let stopped=false

async function readJournal(older=false) {
  const params=new URLSearchParams({compact:'true'})
  if(older) params.set('beforeSeq',String(journal.value[0].seq))
  if(onlyPage.value) params.set('pageId',page.value.id)
  const data=await get<Journal>(path+'/journal?'+params)
  earlier.value=data.hasEarlier
  journal.value=older?[...data.items,...journal.value]:data.items
  await nextTick()
  if (!older && log.value) log.value.scrollTop=log.value.scrollHeight
}
async function load() {
  const data=await get<Detail>(path)
  if (!game.value || draft.value || data.status==='DRAFT') {
    const response=await get<{plan:Plan & {cards:Card[]}}>(path+'/plan')
    const {cards:copies,...structure}=response.plan
    cards.value=copies
    saved.value=JSON.stringify(structure)
    const backup=JSON.parse(sessionStorage.getItem(draftKey)||'null')
    plan.value=structure
    removed.clear()
    if (data.status==='DRAFT' && backup && backup.body!==saved.value &&
        confirm('В этой вкладке есть несохранённый план. Восстановить его вместо серверной версии?')) {
      plan.value=JSON.parse(backup.body)
      plan.value.globalPins??=[]
      for(const p of plan.value.pages) {p.links??=[];p.pins??=[]}
      for(const id of backup.removed||[]) removed.add(id)
    } else sessionStorage.removeItem(draftKey)
    pageIndex.value=Math.min(pageIndex.value,plan.value.pages.length-1)
  }
  game.value=data
  if (data.progress) {
    pageIndex.value=plan.value.pages.findIndex(p=>p.id===data.progress!.currentPageId)
    if (!note.value) target.value=page.value.id
    await readJournal()
  }
}

async function protect(action:()=>Promise<void>) {
  if (busy.value || saving.value) return
  busy.value=true
  error.value=''
  try { await action() }
  catch(e) {error.value=(e as Error).message}
  finally {busy.value=false}
}
onMounted(()=>protect(async()=>{
  const backup=JSON.parse(sessionStorage.getItem(noteKey)||'null')
  if(backup) {note.value=backup.text;target.value=backup.target}
  await load()
}))
onBeforeUnmount(()=>{stopped=true;clearTimeout(timer)})
function keepDraft(key:string,value:unknown) {
  try {
    sessionStorage.setItem(key,JSON.stringify(value))
    storageWarning.value=false
  } catch {
    sessionStorage.removeItem(key)
    storageWarning.value=true
  }
}
watch([note,target],()=>{
  if(note.value) keepDraft(noteKey,{text:note.value,target:target.value})
  else sessionStorage.removeItem(noteKey)
})
function schedule() {
  clearTimeout(timer)
  if (!dirty.value) {sessionStorage.removeItem(draftKey);storageWarning.value=false;return}
  keepDraft(draftKey,{body:JSON.stringify(plan.value),removed:[...removed]})
  if(valid.value && !stopped) timer=window.setTimeout(()=>save(),800)
}
watch(plan,schedule,{deep:true})

async function save() {
  if(!game.value || !dirty.value || saving.value || !valid.value) return
  clearTimeout(timer)
  saving.value=true
  error.value=''
  const body=JSON.stringify(plan.value)
  try {
    const confirmedPageRemovals=[...removed]
    const res=await write(path+'/plan',{...plan.value,confirmedPageRemovals},game.value.version)
    for(const id of confirmedPageRemovals) removed.delete(id)
    const ids=new Set(plan.value.globalPins.concat(plan.value.pages.flatMap(p=>p.pins)))
    cards.value=cards.value.filter(c=>ids.has(c.id))
    game.value.version=res.version
    saved.value=body
    if(!stopped) schedule()
  } catch(e){error.value=(e as Error).message}
  finally {saving.value=false}
}

function pin(card:Card,pageId:string|null,refresh=false) {
  return protect(async()=>{
    await save()
    if(dirty.value) return
    let revision=card.revision
    if(refresh) {
      const current=await get<Card>('cards/'+card.id)
      if(current.archived) throw Error('Сначала восстановите карточку из архива.')
      if(current.revision===revision) {window.alert('Уже используется последняя редакция.');return}
      if(!confirm('Обновить «'+current.name+'» до редакции '+current.revision+' во всей сессии?')) return
      revision=current.revision
    }
    const endpoint=refresh?'/pins/'+card.id+'/refresh':'/pins'
    await write(path+endpoint,refresh?{revision}:{cardId:card.id,revision,pageId},game.value!.version)
    await load()
  })
}

function editNote(entry:Entry) {
  editing.value=entry
  revised.value=entry.payload.text||''
  error.value=''
  editDialog.value?.showModal()
}
function historyOf(noteId:string,more=false) {
  return protect(async()=>{
    const url=path+'/notes/'+noteId+'/revisions'+(more?'?cursor='+nextVersion.value:'')
    const result=await get<{items:Version[],nextCursor:number|null}>(url)
    versions.value=more?[...versions.value,...result.items]:result.items
    nextVersion.value=result.nextCursor
    versionsId.value=noteId
    if(!more) versionsDialog.value?.showModal()
  })
}

const material=ref('')
const suggestions=ref<RuleRow[]>([])
const thinking=ref(false)
const hint=ref('')
watch(()=>page.value?.id,()=>{suggestions.value=[];hint.value=''})
let attempt=0
watch(plan,()=>{if(draft.value){material.value='';attempt++}},{deep:true})
async function suggest(){
  const scene=page.value
  thinking.value=true
  hint.value=''
  suggestions.value=[]
  try{
    const text=(scene.title+' '+scene.text).trim().slice(0,2000)
    const response=await fetch('/api/v1/rules/semantic',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({text})})
    if(!response.ok)throw Error()
    const data=await response.json()
    if(scene!==page.value)return
    suggestions.value=data.items.filter((r:RuleRow)=>!scene.text.includes('srd:'+r.id+'/')).slice(0,5)
    if(!suggestions.value.length)hint.value=data.status.failed?'Проверьте Ollama':data.status.building?'Идёт индексация. Повторите позднее.':'Нет новых подсказок'
  }catch{hint.value='Ollama недоступна. Можно найти правило вручную.'}
  finally{thinking.value=false}
}
function addSuggestion(row:RuleRow){
  const value=page.value.text+'\n'+reference(row)
  if(value.length>30000){hint.value='Не хватает места для ссылки';return}
  page.value.text=value
  suggestions.value=suggestions.value.filter(r=>r!==row)
}
async function prepare(token=++attempt,retries=5){
  try{
    const result=await fetch('/api/v1/'+path+'/prepare',{method:'POST'})
    if(!result.ok)throw Error()
    const data=await result.json()
    if(token!==attempt||stopped)return
    if(data.ready<data.total&&retries>0)window.setTimeout(()=>{if(!stopped&&token===attempt)void prepare(token,retries-1)},1300)
    material.value=data.ready===data.total?'Материалы готовы · '+data.total:'В сессии сохранено '+data.ready+' из '+data.total+'. Остальные загружаются в фоне.'
  }catch{material.value='Не удалось проверить материалы'}
}
function prepareDraft(){
  protect(async()=>{await save();if(!dirty.value)await prepare()})
}
function command(type:string, payload:Record<string,unknown>={}) {
  return protect(async()=>{
    if(type==='START') {
      await save()
      if(dirty.value) return
      void prepare()
    }
    await write(path+'/commands',{type,...payload},game.value!.version)
    if(type==='ADD_NOTE') note.value=''
    if(type==='SET_MASTER_NOTE')masterDialog.value?.close()
    if(type==='EDIT_NOTE') editDialog.value?.close()
    if(type==='FINISH') {finishDialog.value?.close();emit('finished')}
    if(type==='START'||type==='FINISH') emit('changed')
    await load()
  })
}
const graph=ref<HTMLDialogElement>()
const graphVisible=ref(false)
const nodes=computed(()=>plan.value.pages.map((p,i)=>({
  id:p.id,name:p.title||'Без названия',caption:(i+1)+' · '+(draft.value?'Сцена':states[state(p.id)]),
  links:p.links.map(target=>({target,label:'Переход'}))
})))
function toggleEdge(source:string,target:string){
  if(!draft.value||busy.value)return
  const links=plan.value.pages.find(p=>p.id===source)!.links
  const index=links.indexOf(target)
  if(index<0)links.push(target)
  else links.splice(index,1)
}
function visitScene(id:string){
  graph.value?.close()
  go(plan.value.pages.findIndex(p=>p.id===id))
}
function go(index:number) {
  if(live.value) command('NAVIGATE',{mode:'GOTO',pageId:plan.value.pages[index].id})
  else {
    pageIndex.value=index
    if(onlyPage.value&&!draft.value) protect(()=>readJournal())
  }
}
function addItem() {
  page.value.items.push({id:crypto.randomUUID(),text:''})
}
function addPage() {
  const pages=plan.value.pages
  pages.push({id:crypto.randomUUID(),title:'Сцена '+(pages.length+1),text:'',items:[],links:[],pins:[]})
  pageIndex.value=pages.length-1
}
function duplicate() {
  const p=page.value
  plan.value.pages.splice(pageIndex.value+1,0,{...p,id:crypto.randomUUID(),title:p.title.slice(0,110)+' · копия',
    enemies:p.enemies?.map(e=>({...e})),
    pictures:JSON.parse(JSON.stringify(p.pictures||[])),links:[...p.links],pins:[...p.pins],items:p.items.map(i=>({...i,id:crypto.randomUUID()}))})
  pageIndex.value++
}
function addLink(e:Event) {
  const select=e.target as HTMLSelectElement
  if(select.value) page.value.links.push(select.value)
  select.value=''
}
function move(by:number) {
  const pages=plan.value.pages
  const [p]=pages.splice(pageIndex.value,1)
  pageIndex.value+=by
  pages.splice(pageIndex.value,0,p)
}
function removePage() {
  const id=page.value.id
  const incoming=plan.value.pages.filter(p=>p.links.includes(id))
  if(!confirm('Удалить страницу, её пункты и закрепления? Входящих переходов будет удалено: '+incoming.length)) return
  removed.add(id)
  for(const p of incoming) p.links=p.links.filter(link=>link!==id)
  plan.value.pages.splice(pageIndex.value,1)
  pageIndex.value=Math.max(0,pageIndex.value-1)
}
function changeStatus(status:string) {
  if(status==='DONE' && page.value.items.some(i=>!progress.value?.checkedItemIds.includes(i.id))
    && !confirm('Остались открытые пункты. Завершить сцену?')) return
  command('SET_PAGE_STATUS',{pageId:page.value.id,status,confirmOpenItems:true})
}
const templateDialog=ref<HTMLDialogElement>()
const templateName=ref('')
const scenes=ref<Template[]>([])
const sceneId=ref('')
const scope=ref('session')
const notice=ref('')
function openTemplates(){
  return protect(async()=>{
    await save()
    if(dirty.value)return
    const result=await get<{items:Template[]}>('campaigns/'+game.value!.campaignId+'/templates')
    scenes.value=result.items.filter(t=>t.scene)
    scope.value='session'
    sceneId.value=scenes.value[0]?.id||''
    templateName.value=game.value!.title
    notice.value=''
    templateDialog.value?.showModal()
  })
}
function applyTemplate(){
  return protect(async()=>{
    if(scope.value==='add'){
      await write(path+'/scenes',{templateId:sceneId.value},game.value!.version)
      await load()
      pageIndex.value=plan.value.pages.length-1
      templateDialog.value?.close()
    } else {
      const scene=scope.value==='scene'
      const result=await write(path+'/templates',{name:templateName.value,pageId:scene?page.value.id:null},game.value!.version)
      if(scene){
        scenes.value.unshift({id:result.id,name:templateName.value,scene:true,pages:1})
        sceneId.value=result.id
      }
      notice.value='Шаблон сохранён в кампании'
    }
  })
}
function insertRule(personal=false,campaign=false) {
  const field=draft.value?editor.value:composer.value
  if(!field) return
  const {selectionStart:start,selectionEnd:end}=field
  const insert=(link:string)=>{
    const text=field.value.slice(0,start)+link+field.value.slice(end)
    if(text.length>field.maxLength) return false
    if(draft.value) page.value.text=text
    else note.value=text
    nextTick(()=>{
      field.focus()
      field.setSelectionRange(start+link.length,start+link.length)
    })
    return true
  }
  if(campaign) world({insert})
  else if(personal) library({insert})
  else openRules(undefined,insert)
}
function submitNote(){
  if(note.value.trim()) command('ADD_NOTE',{pageId:target.value||null,text:note.value})
}
function describe(e:Entry){
  const p=plan.value.pages.find(p=>p.id===e.pageId)
  switch(e.type){
    case 'NOTE_ADDED':return e.payload.text
    case 'STARTED':return 'Игра началась'
    case 'NAVIGATED':return 'Переход к сцене'
    case 'FINISHED':return 'Игра завершена'
    case 'PAGE_STATUS':return states[e.payload.status!]
    case 'ITEM_CHANGED':return (e.payload.checked?'Выполнено · ':'Снята отметка · ')+p?.items.find(i=>i.id===e.payload.itemId)?.text
  }
}
</script>

<template>
  <p v-if="storageWarning" class="alert">Локальная копия не поместилась. Дождитесь сохранения на сервере перед выходом.</p>
  <div v-if="error&&!masterDialog?.open&&!templateDialog?.open&&!finishDialog?.open&&!editDialog?.open" role="alert" class="alert">{{error}}
    <button class="secondary" @click="protect(load)">Перечитать</button>
  </div>
  <template v-if="game && page">
    <header class="row">
      <div class="grow">
        <div class="eyebrow">{{draft?'Подготовка':live?'Идёт игра':'Игра завершена'}}</div>
        <h1>{{game.title}}</h1>
      </div>
      <template v-if="draft">
        <small role="status">{{saving?'Сохранение…':!valid?'Проверьте заголовки, пункты и маркеры':dirty?'Есть изменения':'Сохранено'}}</small>
        <button v-if="dirty" class="secondary" :disabled="saving||busy||!valid" @click="save">Сохранить</button>
        <button :disabled="busy||saving||!valid" @click="command('START')"><Play/>Начать игру</button>
      </template>
      <small v-if="live&&note.trim()">Перед завершением отправьте или удалите заметку</small>
      <button v-if="live" :disabled="busy||!!note.trim()" @click="finishDialog?.showModal()"><Flag/>Завершить</button>
    </header>
    <p class="paper" v-if="game.summary"><b>Итоги игры</b><br>{{game.summary}}</p>
    <Recap :id="id"/>
    <dialog ref="graph" @close="graphVisible=false" aria-label="Граф сцен" style="width:min(1040px,95vw);max-height:90dvh">
      <div class="row"><h2>Граф сцен</h2><button class="icon" aria-label="Закрыть граф" @click="graph?.close()"><X/></button></div>
      <Network v-if="graphVisible" :nodes="nodes" :initial="page.id" :editable="draft" action="Открыть сцену" @toggle="toggleEdge" @open="visitScene"/>
      <small>Стрелки обозначают переходы, добавленные в план. Все страницы доступны по порядку.</small>
    </dialog>
    <div class="desk">
      <section class="paper outline">
        <h3>План сессии</h3>
        <button v-if="draft||live" class="link" :disabled="busy||saving||!valid" @click="prepareDraft">Подготовить материалы</button>
        <small v-if="material">{{material}}</small>
        <button class="link" :disabled="busy" @click="graphVisible=true;graph?.showModal()">Граф сцен</button>
        <template v-if="progress">
          <small>Пройдено {{count('DONE')}}/{{plan.pages.length}} · Пропущено {{count('SKIPPED')}}</small>
          <progress :max="plan.pages.length" :value="count('DONE')"/>
        </template>
        <button v-for="(p,i) in plan.pages" :key="p.id" class="scene" :class="{selected:i===pageIndex}" :disabled="busy" @click="go(i)">
          <span>{{i+1}}</span><div>{{p.title||'Без названия'}}<small v-if="p.enemies?.length">⚔ Бой</small><small v-if="progress">{{states[state(p.id)]}}</small></div>
        </button>
        <button class="link" v-if="draft" :disabled="plan.pages.length>=100||busy" @click="addPage"><Plus/>Страница</button>
        <button class="link" :disabled="busy||saving||!valid" @click="openTemplates">Шаблоны</button>
      </section>
      <section class="paper editor">
        <div class="row">
          <span class="eyebrow">Страница {{pageIndex+1}} / {{plan.pages.length}}</span>
          <div class="row page-controls" v-if="draft">
            <button class="icon" aria-label="Дублировать страницу" title="Дублировать страницу" :disabled="busy||plan.pages.length>=100" @click="duplicate"><Copy/></button>
            <button class="icon" aria-label="Поднять" :disabled="!pageIndex||busy" @click="move(-1)"><ArrowUp/></button>
            <button class="icon" aria-label="Опустить" :disabled="pageIndex===plan.pages.length-1||busy" @click="move(1)"><ArrowDown/></button>
            <button class="icon" aria-label="Удалить страницу" :disabled="plan.pages.length===1||busy" @click="removePage"><Trash2/></button>
          </div>
          <div class="row" v-else>
            <button v-if="live" aria-label="Назад по пути" class="icon" :disabled="busy||!progress?.backStack.length" @click="command('NAVIGATE',{mode:'BACK'})"><CornerUpLeft/></button>
            <button class="icon" aria-label="Предыдущая" :disabled="busy||!pageIndex" @click="go(pageIndex-1)"><ChevronLeft/></button>
            <button class="icon" aria-label="Следующая" :disabled="busy||pageIndex===plan.pages.length-1" @click="go(pageIndex+1)"><ChevronRight/></button>
          </div>
        </div>
        <template v-if="draft">
          <input aria-label="Название страницы" class="title-input" maxlength="120" v-model="page.title" :disabled="busy">
          <div class="format-tools" aria-label="Оформление страницы">
            <button type="button" class="icon" aria-label="Заголовок" :disabled="busy" @click="format('## ')"><Heading/></button>
            <button type="button" class="icon" aria-label="Жирный" :disabled="busy" @click="format('**',true)"><Bold/></button>
            <button type="button" class="icon" aria-label="Курсив" :disabled="busy" @click="format('*',true)"><Italic/></button>
            <button type="button" class="icon" aria-label="Список" :disabled="busy" @click="format('- ')"><List/></button>
            <button type="button" class="icon" aria-label="Цитата" :disabled="busy" @click="format('> ')"><Quote/></button>
            <button type="button" class="icon" aria-label="Добавить карту или изображение" :disabled="busy||saving||(page.pictures?.length||0)>=10" @click="upload?.click()"><ImagePlus/></button>
            <input ref="upload" hidden type="file" aria-label="Файл изображения" accept="image/png,image/jpeg" @change="attach"/>
            <button type="button" class="icon" :aria-pressed="preview" @click="preview=!preview">Просмотр</button>
          </div>
          <textarea ref="editor" aria-label="Текст страницы" rows="6" maxlength="30000" placeholder="Что происходит в этой сцене?" v-model="page.text" :disabled="busy"/>
          <Mentions v-model="page.text" :max="30000" :disabled="busy"/>
          <div class="actions">
            <button class="link" :disabled="busy" @click="insertRule()"><Plus/>Ссылка на правило</button>
            <button class="link" :disabled="busy" @click="insertRule(true)"><Plus/>Ссылка на карточку</button>
            <button class="link" :disabled="busy" @click="insertRule(false,true)"><Plus/>Объект кампании</button>
          </div>
          <button class="link" :disabled="busy||thinking" @click="suggest">{{thinking?'Подбираем статьи…':'Подсказки по сцене · Ollama'}}</button>
          <small v-if="hint">{{hint}}</small>
          <div v-for="r in suggestions" :key="r.id+r.locale" class="row">
            <button class="link" @click="openRules(r,undefined,true)">{{r.title}} · {{r.locale.toUpperCase()}}</button>
            <button class="secondary" :disabled="busy" @click="addSuggestion(r)">Вставить</button>
          </div>
          <Formatted v-if="preview||/\]\((srd|card|world):/.test(page.text)" :text="page.text"/>
        </template>
        <template v-else><h2>{{page.title}}</h2><Formatted :text="page.text"/></template>
        <Encounter :key="page.id" :enemies="page.enemies" :draft="draft" :live="live" :locked="busy"
          :can-start="canStartBattle" @save="page.enemies=$event" @start="emit('battle',$event)"/>
        <div class="secret" v-if="draft||live||page.secret||personalNote">
          <button class="link" :aria-expanded="reveal" @click="reveal=!reveal"><Lock/>{{reveal?'Скрыть заметку мастера':'Заметка мастера'}}</button>
          <template v-if="reveal">
            <textarea v-if="draft" v-model="page.secret" :disabled="busy" rows="4" maxlength="8000" aria-label="Скрытая заметка" placeholder="Секреты сцены, подсказки и ловушки"/>
            <Formatted v-else-if="page.secret" :text="page.secret"/>
            <small v-if="draft">Скрывается при смене сцены. Входит в шаблон и экспорт.</small>
            <template v-if="personalNote"><b>Личная запись игры</b><p>{{personalNote}}</p></template>
            <button v-if="live" class="secondary" :disabled="busy" @click="editPersonal">{{personalNote?'Изменить личную запись':'Добавить личную запись'}}</button>
          </template>
        </div>
        <SceneMedia v-for="(image,i) in page.pictures" :key="page.id+image.imageId" :picture="image" :campaign="game.campaignId" :draft="draft" :locked="busy"
          @remove="page.pictures?.splice(i,1)"/>
        <div v-for="(item,i) in page.items" :key="item.id" class="row task">
          <template v-if="draft">
            <input aria-label="Пункт плана" placeholder="Что нужно сделать?" maxlength="300" v-model="item.text" :disabled="busy">
            <button class="icon" aria-label="Удалить пункт" :disabled="busy" @click="page.items.splice(i,1)"><X/></button>
          </template>
          <label v-else><input type="checkbox" :checked="progress?.checkedItemIds.includes(item.id)" :disabled="!live||busy"
            @click.prevent="command('SET_ITEM',{itemId:item.id,pageId:page.id,checked:!progress?.checkedItemIds.includes(item.id)})">{{item.text}}</label>
        </div>
        <button class="link" v-if="draft" :disabled="page.items.length>=100||busy" @click="addItem"><Plus/>Пункт плана</button>
        <div v-if="draft||page.links.length" class="branches">
          <div class="eyebrow">Переходы</div>
          <div class="row" v-for="(id,i) in page.links" :key="id">
            <button class="link" :disabled="busy" @click="go(plan.pages.findIndex(p=>p.id===id))">
              <ArrowUpRight/>{{plan.pages.find(p=>p.id===id)?.title}}
            </button>
            <button v-if="draft" class="icon" :disabled="busy" aria-label="Удалить переход" @click="page.links.splice(i,1)"><X/></button>
          </div>
          <select v-if="draft&&targets.length" aria-label="Добавить переход" :disabled="busy" @change="addLink">
            <option value="">Добавить переход…</option>
            <option v-for="p in targets" :key="p.id" :value="p.id">{{p.title}}</option>
          </select>
          <small v-if="draft&&plan.pages.length===1">Добавьте ещё одну страницу для перехода.</small>
        </div>
        <div v-if="live" class="actions">
          <button :disabled="busy" v-if="state(page.id)!=='DONE'" @click="changeStatus('DONE')"><Check/>Пройдена</button>
          <button :disabled="busy" class="secondary" v-if="state(page.id)!=='SKIPPED'" @click="changeStatus('SKIPPED')">Пропустить</button>
          <button :disabled="busy" class="secondary" v-if="state(page.id)!=='IN_PROGRESS'" @click="changeStatus('IN_PROGRESS')">Вернуть в работу</button>
        </div>
      </section>
      <QuickPanel :plan="plan" :page="page" :cards="cards" :draft="draft" :locked="busy||saving||!valid"
        @pin="pin" @refresh="pin($event,null,true)"/>
    </div>
    <section class="paper journal" v-if="!draft">
      <div class="row filter"><h3>Журнал сессии</h3>
        <label><input type="checkbox" v-model="onlyPage" :disabled="busy" @change="protect(()=>readJournal())"> Только эта сцена</label>
      </div>
      <div ref="log" class="log">
        <small v-if="!journal.length">Пока нет записей</small>
        <button v-if="earlier" class="link" @click="protect(()=>readJournal(true))">Показать предыдущие</button>
        <div class="entry" v-for="e in journal" :key="e.seq">
          <small>{{new Date(e.at).toLocaleTimeString('ru-RU',{hour:'2-digit',minute:'2-digit'})}}</small>
          <b>{{plan.pages.find(p=>p.id===e.pageId)?.title || 'Сессия'}}</b>
          <div :class="{muted:e.type!=='NOTE_ADDED'}">
            <RuleText :text="describe(e)"/>
            <div v-if="e.payload.noteId" class="note-actions">
              <button v-if="live" class="link" :disabled="busy" @click="editNote(e)">Исправить</button>
              <button v-if="e.latestSeq!==e.seq" class="link" :disabled="busy" @click="historyOf(e.payload.noteId)">Изменено · История правок</button>
            </div>
          </div>
        </div>
      </div>
      <form class="composer" v-if="live" @submit.prevent="submitNote">
        <select aria-label="Куда добавить заметку" v-model="target"><option value="">Вся игра</option><option v-for="p in plan.pages" :key="p.id" :value="p.id">{{p.title}}</option></select>
        <textarea ref="composer" placeholder="Новая заметка…" rows="2" maxlength="8000" v-model="note" :disabled="busy" @keydown.ctrl.enter.prevent="submitNote"/>
        <button :disabled="busy||!note.trim()"><Send/>Добавить</button>
      </form>
      <Mentions v-if="live" v-model="note" :disabled="busy"/>
      <div v-if="live" class="actions">
        <button class="link" :disabled="busy" @click="insertRule()"><Plus/>Ссылка в заметку</button>
        <button class="link" :disabled="busy" @click="insertRule(true)"><Plus/>Карточка в заметку</button>
        <button class="link" :disabled="busy" @click="insertRule(false,true)"><Plus/>Объект кампании</button>
      </div>
    </section>
    <dialog ref="masterDialog" aria-label="Личная запись игры" @cancel="busy&&$event.preventDefault()">
      <form @submit.prevent="command('SET_MASTER_NOTE',{pageId:page.id,text:personalText})">
        <h2>Личная запись игры</h2>
        <small>Только для этой сцены. Входит в экспорт кампании. В журнале и сводке не появится.</small>
        <textarea aria-label="Текст личной записи" v-model="personalText" maxlength="8000" rows="6" :disabled="busy"/>
        <p v-if="error" role="alert" class="alert">{{error}}</p>
        <div class="row">
          <button type="button" class="secondary" :disabled="busy" @click="masterDialog?.close()">Отмена</button>
          <button :disabled="busy||personalText.trim()===personalNote">{{personalText.trim()?'Сохранить запись':'Удалить запись'}}</button>
        </div>
      </form>
    </dialog>
    <dialog ref="templateDialog" aria-label="Шаблоны кампании" @cancel="busy&&$event.preventDefault()">
      <form @submit.prevent="applyTemplate">
        <div class="row"><h2>Шаблоны кампании</h2>
          <button type="button" class="icon" aria-label="Закрыть шаблоны" :disabled="busy" @click="templateDialog?.close()"><X/></button>
        </div>
        <label>Действие с шаблоном
          <select v-model="scope" :disabled="busy" @change="notice='';error='';templateName=scope==='scene'?page.title:game.title">
            <option value="session">Сохранить весь план</option>
            <option value="scene">Сохранить текущую сцену</option>
            <option v-if="draft" value="add">Добавить сцену из шаблона</option>
          </select>
        </label>
        <template v-if="scope==='add'">
          <label v-if="scenes.length">Шаблон сцены<select v-model="sceneId" required>
            <option v-for="s in scenes" :key="s.id" :value="s.id">{{s.name}}</option>
          </select></label>
          <small v-else>В этой кампании пока нет шаблонов сцен.</small>
          <button :disabled="busy||!sceneId||plan.pages.length>=100">Добавить в конец плана</button>
        </template>
        <template v-else>
          <label>Имя шаблона<input v-model="templateName" maxlength="120" required :disabled="busy" @input="notice=''"/></label>
          <small>{{scope==='scene'?'Текст, пункты и закрепления страницы без переходов к другим сценам.':'Все сцены, переходы и закрепления без прогресса и заметок.'}}</small>
          <button :disabled="busy||!templateName.trim()||!!notice">Сохранить шаблон</button>
        </template>
        <small v-if="notice">{{notice}}</small>
        <p v-if="error" class="alert">{{error}}</p>
      </form>
    </dialog>
    <dialog ref="editDialog" aria-label="Исправить заметку">
      <form @submit.prevent="command('EDIT_NOTE',{noteId:editing?.payload.noteId,text:revised})">
        <div class="row"><h2>Исправить заметку</h2>
          <button class="icon" type="button" aria-label="Отмена" @click="editDialog?.close()"><X/></button>
        </div>
        <textarea aria-label="Исправленный текст" v-model="revised" rows="6" maxlength="8000" required :disabled="busy"/>
        <Mentions v-model="revised" :disabled="busy" manual/>
        <p class="alert" v-if="error">{{error}}</p>
        <button :disabled="busy||!revised.trim()||revised.trim()===editing?.payload.text">Сохранить правку</button>
      </form>
    </dialog>
    <dialog ref="versionsDialog" aria-label="История правок" class="versions">
      <div class="row"><h2>История правок</h2>
        <button class="icon" aria-label="Закрыть историю" @click="versionsDialog?.close()"><X/></button>
      </div>
      <section v-for="(v,i) in versions" :key="v.seq">
        <small>Редакция {{i+1}} · {{new Date(v.at).toLocaleString('ru-RU')}}</small>
        <p><RuleText :text="v.text"/></p>
      </section>
      <button v-if="nextVersion" :disabled="busy" @click="historyOf(versionsId,true)">Следующие редакции</button>
    </dialog>
    <dialog ref="finishDialog">
      <form @submit.prevent="command('FINISH',{confirmed:true,summary})">
        <div class="row"><h2>Завершить игру?</h2><button type="button" class="icon" aria-label="Отмена" @click="finishDialog?.close()"><X/></button></div>
        <p>Незавершённых сцен — {{plan.pages.length-count('DONE')-count('SKIPPED')}}. Пропущено — {{count('SKIPPED')}}. Журнал останется доступным для чтения.</p>
        <textarea rows="4" placeholder="Итоги игры" maxlength="8000" v-model="summary"/>
        <p class="alert" v-if="error">{{error}}</p>
        <button :disabled="busy">Сохранить в истории</button>
      </form>
    </dialog>
  </template>
</template>

<style scoped>
.format-tools{display:flex;flex-wrap:wrap;gap:3px;align-items:center;margin:6px 0}
.format-tools button[aria-pressed=true]{background:#dceadd}
.secret{border-block:1px solid var(--line);margin:14px 0;padding:6px 0}
.secret .link{margin:0}
</style>
