<script setup lang="ts">
import {extract} from './book'
import { invalidate } from './mentions'
import { readReference } from './rules'
import { provide,ref, watch, nextTick } from 'vue'
import { ArrowLeft, X, Plus, Copy, Archive, Link2, Pencil, Library } from 'lucide-vue-next'
import { get,write } from './api'
import { libraryKey,blank,cardLink,fromRule,kinds,type Card,type CardForm,type CardRef,type CardRow,type Kind,type LibraryOptions } from './cards'
import type { Insert } from './rules'
import CardEditor from './CardForm.vue'
import CardPreview from './CardPreview.vue'

const props=defineProps<{session:string}>()
const linked=ref<HTMLDialogElement>()
const stack=ref<{data:Card,local:boolean}[]>([])
const linkError=ref('')
let linkSerial=0
provide(libraryKey,async opts=>{
  if(!opts?.card) return
  const token=++linkSerial
  linkError.value=''
  if(!linked.value?.open) linked.value?.showModal()
  try {
    const copy=await readReference<Card>(props.session,opts.card)
    if(token===linkSerial) stack.value.push(copy)
  } catch(e) {if(token===linkSerial) linkError.value=(e as Error).message}
})
function previous() {
  ++linkSerial
  if(linkError.value) linkError.value=''
  else stack.value.pop()
  if(!stack.value.length) linked.value?.close()
}

const dialog=ref<HTMLDialogElement>()
const rows=ref<CardRow[]>([])
const card=ref<Card>()
const draft=ref<CardForm>()
const insert=ref<Insert>()
const choose=ref<LibraryOptions['choose']>()
const local=ref(false)
const filter=ref('')
const query=ref('')
const tag=ref('')
const archived=ref(false)
const busy=ref(false)
const editing=ref(false)
const error=ref('')
const cursor=ref<number|null>(null)
const createType=ref<Kind>('MONSTER')
let serial=0
let timer:number
let initial=''

async function search(more=false) {
  clearTimeout(timer)
  const token=++serial
  error.value=''
  busy.value=true
  if(!more) {rows.value=[];cursor.value=null}
  try {
    const params=new URLSearchParams({q:query.value,type:filter.value,tag:tag.value,archived:String(archived.value),cursor:String(more?cursor.value:0)})
    const data=await get<{items:CardRow[],nextCursor:number|null}>('cards?'+params)
    if(token===serial) {
      rows.value.push(...data.items)
      cursor.value=data.nextCursor
    }
  } catch(e) { if(token===serial) error.value=(e as Error).message }
  finally { if(token===serial) busy.value=false }
}
watch([filter,query,tag,archived],()=>{
  clearTimeout(timer)
  ++serial
  busy.value=true
  timer=window.setTimeout(()=>search(),180)
})
async function run(action:()=>Promise<void>) {
  if(busy.value) return
  busy.value=true
  error.value=''
  try {await action()}
  catch(e){error.value=(e as Error).message}
  finally {busy.value=false}
}
function begin(form:CardForm,edit=false) {
  editing.value=edit
  error.value=''
  draft.value=form
  initial=JSON.stringify(form)
}
function edit(copy=false) {
  const {id,revision,version,archived,...data}=card.value!
  const form:CardForm=JSON.parse(JSON.stringify(data))
  if(form.pdfDraft){
    form.details=extract(form.type,form.name,form.description).details
    delete form.pdfDraft
  }
  if(copy) form.name=(form.name.slice(0,110)+' · копия')
  begin(form,!copy)
}
function discard() {
  return !draft.value||initial===JSON.stringify(draft.value)||confirm('Закрыть без сохранения изменений?')
}
function close() {
  if(!busy.value&&discard()) dialog.value?.close()
}
function back() {
  if(!discard()||busy.value) return
  error.value=''
  if(draft.value && card.value) {draft.value=undefined;return}
  draft.value=undefined
  card.value=undefined
  search()
}
function open(opts:LibraryOptions={}) {
  if(dialog.value?.open) return
  clearTimeout(timer)
  ++serial
  busy.value=false
  error.value=''
  draft.value=undefined
  card.value=undefined
  insert.value=opts.insert
  choose.value=opts.choose
  local.value=!!opts.snapshot
  dialog.value?.showModal()
  if(opts.snapshot) card.value=opts.snapshot
  else if(opts.source) begin(fromRule(opts.source))
  else if(opts.card) {
    const c=opts.card
    run(async()=>{
      const copy=await readReference<Card>(props.session,c)
      card.value=copy.data
      local.value=copy.local
    })
  } else search()
}
function pin() {
  if(card.value) choose.value?.(card.value)
  dialog.value?.close()
}
function select(id:string) {
  run(async()=>{card.value=await get<Card>('cards/'+id)})
}
function save(data:CardForm) {
  run(async()=>{
    const prev=editing.value?card.value:undefined
    const result=await write<CardRef & {version:number,archived:boolean}>(prev?'cards/'+prev.id:'cards',data,prev?.version,prev?'PUT':'POST')
    invalidate()
    card.value={...data,...result}
    draft.value=undefined
    await nextTick()
    dialog.value?.querySelector('article')?.scrollTo(0,0)
  })
}
function archive() {
  run(async()=>{
    const c=card.value!
    const res=await write<{version:number,archived:boolean}>('cards/'+c.id,{archived:!c.archived},c.version,'PATCH')
    invalidate()
    c.version=res.version
    c.archived=res.archived
  })
}
function add() {
  if(insert.value?.(cardLink(card.value!))) dialog.value?.close()
  else error.value='Ссылка не помещается. Сократите текст.'
}
defineExpose({open})
</script>

<template>
  <dialog ref="dialog" class="cards" :class="{wide:draft}" aria-label="Мои карточки" @cancel.prevent="close" @close="insert=undefined">
    <div class="row">
      <button v-if="!local&&(draft||card)" class="icon" aria-label="Назад к карточкам" :disabled="busy" @click="back"><ArrowLeft/></button>
      <Library v-else/>
      <h2 class="grow">{{draft?(editing?'Изменить':'Создать')+' · '+kinds[draft.type]:'Мои карточки'}}</h2>
      <button class="icon" aria-label="Закрыть карточки" :disabled="busy&&!!draft" @click="close"><X/></button>
    </div>
    <small v-if="!local">Общая библиотека. Все мастера на этом сервере могут читать и изменять карточки.</small>
    <div class="alert" role="alert" v-if="error">{{error}}</div>
    <CardEditor v-if="draft" :card="draft" :busy="busy" @save="save"/>
    <template v-else-if="card">
      <div class="tools">
        <span class="badge">Редакция {{card.revision}}{{card.archived?' · В архиве':''}}</span>
        <small v-if="local">Сохранено в сессии</small>
        <button v-if="choose&&!card.archived" :disabled="busy" @click="pin">Закрепить</button>
        <button v-if="insert&&!card.archived" :disabled="busy" @click="add"><Link2/>Вставить ссылку</button>
        <button v-if="card.version&&!card.archived" class="secondary" :disabled="busy" @click="edit()"><Pencil/>Изменить</button>
        <button v-if="!local" class="secondary" :disabled="busy" @click="edit(true)"><Copy/>Копировать</button>
        <button v-if="card.version" class="secondary" :disabled="busy" @click="archive"><Archive/>{{card.archived?'Восстановить':'В архив'}}</button>
      </div>
      <CardPreview :card="card" class="scroll"/>
    </template>
    <template v-else>
      <div class="tools">
        <select v-model="createType" aria-label="Тип новой карточки"><option v-for="(label,t) in kinds" :key="t" :value="t">{{label}}</option></select>
        <button :disabled="busy" @click="begin(blank(createType))"><Plus/>Создать карточку</button>
      </div>
      <div class="tools filters">
        <input type="search" placeholder="Поиск карточек" maxlength="120" v-model="query">
        <input type="search" placeholder="Тег" maxlength="40" v-model="tag">
        <select aria-label="Фильтр карточек" v-model="filter"><option value="">Все типы</option><option v-for="(label,t) in kinds" :key="t" :value="t">{{label}}</option></select>
        <label><input type="checkbox" v-model="archived"> Архив</label>
      </div>
      <div class="scroll">
        <p v-if="busy">Открываем…</p>
        <p v-if="!rows.length&&!busy">{{query||filter||tag||archived?'Карточки не найдены':'Создайте первую карточку или выберите основу в справочнике SRD.'}}</p>
        <button class="entry-card" v-for="row in rows" :key="row.id" :disabled="busy" @click="select(row.id)">
          <div class="grow"><b>{{row.name}}</b><small>{{kinds[row.type]}} · ред. {{row.revision}} {{row.tags.join(' · ')}}</small>
            <small>{{row.description}}</small></div>
        </button>
        <button class="link" v-if="cursor!==null" @click="search(true)">Показать ещё</button>
      </div>
    </template>
  </dialog>
  <dialog ref="linked" class="cards" aria-label="Связанная карточка" @close="++linkSerial;stack=[];linkError=''">
    <div class="row">
      <button class="link" @click="previous"><ArrowLeft/>Назад</button>
      <small v-if="stack.length">Редакция {{stack.at(-1)!.data.revision}}{{stack.at(-1)!.local?' · Сохранено в сессии':''}}</small>
      <button class="icon" aria-label="Закрыть связанную карточку" @click="linked?.close()"><X/></button>
    </div>
    <div v-if="linkError" class="alert">{{linkError}}</div>
    <CardPreview v-else-if="stack.length" :key="stack.length" :card="stack.at(-1)!.data" class="scroll"/>
    <p v-else>Открываем…</p>
  </dialog>
</template>

<style scoped>
.cards[open]{display:flex;flex-direction:column;gap:16px;width:min(790px,96vw);max-height:92dvh;min-height:48dvh;padding:clamp(14px,3vw,28px)}
.cards.wide{width:min(1180px,96vw);height:92dvh}
.tools{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.tools select,.tools input[type=search]{flex:1;min-width:126px}
.filters{padding-block:14px;border-block:1px solid var(--line)}
.scroll{overflow:auto;overscroll-behavior:contain}
.entry-card{width:100%;color:var(--ink);text-align:left;background:none;border-bottom:1px solid var(--line);border-radius:0}
.entry-card:hover{background:#e5efe8}
.entry-card small{display:block;font-weight:400}
@media(max-width:540px){.cards h2{font-size:21px}.tools button{padding:8px}.tools{gap:6px}.tools button svg{display:none}}
</style>
