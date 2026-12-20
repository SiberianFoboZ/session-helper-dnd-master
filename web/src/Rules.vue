<script setup lang="ts">
import { ref, nextTick, watch, inject } from 'vue'
import {canAdapt,libraryKey} from './cards'
const library=inject(libraryKey)!
const readonly=ref(false)
import { ArrowLeft, BookOpen, Search, X, Link2, ExternalLink } from 'lucide-vue-next'
import MarkdownIt from 'markdown-it'
import { get } from './api'
import { readReference,reference,type Insert,type RuleRef,type RuleRow,type Rule } from './rules'

const props=defineProps<{session:string}>()
const content=ref(false)
const semantic=ref(false)
const model=ref('')
async function meaning(){
  if(!query.value.trim())return
  clearTimeout(timer)
  const token=++serial
  busy.value=true
  semantic.value=true
  error.value=model.value=''
  items.value=[]
  cursor.value=null
  total.value=0
  try{
    const r=await fetch('/api/v1/rules/semantic',{method:'POST',headers:{'Content-Type':'application/json'},
      body:JSON.stringify({text:query.value,kind:filter.value})})
    if(!r.ok)throw Error()
    const data=await r.json()
    if(token!==serial)return
    items.value=data.items
    total.value=data.items.length
    const s=data.status
    model.value=s.model+' · '+s.ready+'/'+s.total+(s.ready<s.total?' · '+(s.failed?'Проверьте Ollama':'Идёт индексация, повторите поиск позже'):'')
  }catch{if(token===serial)error.value='Не удалось обратиться к Ollama. Обычный поиск доступен.'}
  finally{if(token===serial)busy.value=false}
}
const local=ref(false)
const md=new MarkdownIt({html:false,linkify:false,breaks:true})
// Upstream links target a different site layout. Never load remote resources from a rule.
md.renderer.rules.image=()=> ''
md.renderer.rules.link_open=md.renderer.rules.link_close=()=> ''
const kinds:Record<string,string>={RULE:'Правила',CONDITION:'Состояния',MONSTER:'Существа',SPELL:'Заклинания',ITEM:'Предметы',ABILITY:'Способности'}
const dialog=ref<HTMLDialogElement>()
const input=ref<HTMLInputElement>()
const query=ref('')
const filter=ref('')
const items=ref<RuleRow[]>([])
const total=ref(0)
const cursor=ref<number|null>(null)
const detail=ref<Rule>()
const busy=ref(false)
const error=ref('')
const insert=ref<Insert>()
const list=ref<HTMLElement>()
let serial=0
let timer:number
let scroll=0

async function search(more=false) {
  semantic.value=false
  model.value=''
  const token=++serial
  clearTimeout(timer)
  detail.value=undefined
  busy.value=true
  error.value=''
  if(!more) {items.value=[];total.value=0;cursor.value=null}
  try {
    const params=new URLSearchParams({content:String(content.value),kind:filter.value,q:query.value,cursor:String(more?cursor.value:0)})
    const res=await get<{items:RuleRow[],total:number,nextCursor:number|null}>('rules?'+params)
    if(token!==serial) return
    items.value.push(...res.items)
    total.value=res.total
    cursor.value=res.nextCursor
  } catch {if(token===serial) error.value='Справочник временно недоступен. План и журнал продолжают работать.'}
  finally {if(token===serial) busy.value=false}
}
watch([query,filter,content],()=>{
  clearTimeout(timer)
  ++serial
  timer=window.setTimeout(()=>search(),180)
})
async function show(rule:RuleRef,session="") {
  clearTimeout(timer)
  const token=++serial
  scroll=list.value?.scrollTop||0
  busy.value=true
  error.value=''
  try {
    const res=await readReference<Rule>(session,rule)
    if(token===serial) {detail.value=res.data;local.value=res.local}
  } catch {if(token===serial) error.value='Не удалось открыть эту редакцию. Проверьте доступность каталога.'}
  finally {if(token===serial) busy.value=false}
}
function open(rule?:RuleRef,callback?:Insert,viewOnly=false) {
  readonly.value=viewOnly
  insert.value=callback
  detail.value=undefined
  dialog.value?.showModal()
  if(rule) show(rule,props.session)
  else {search();nextTick(()=>input.value?.focus())}
}
function adapt() {
  library({source:detail.value,insert:insert.value})
  dialog.value?.close()
}
function back() {
  detail.value=undefined
  error.value=''
  if(!items.value.length) search()
  nextTick(()=>{if(list.value) list.value.scrollTop=scroll})
}
function add() {
  if(!detail.value || !insert.value) return
  if(insert.value(reference(detail.value))) dialog.value?.close()
  else error.value='Не хватает места для ссылки. Сократите текст и повторите.'
}
defineExpose({open})
</script>

<template>
  <dialog ref="dialog" class="rules" aria-label="Справочник SRD" @close="insert=undefined">
    <div class="row">
      <div class="row"><BookOpen/><h2>Справочник</h2><small>SRD 5.1</small></div>
      <button class="icon" aria-label="Закрыть справочник" @click="dialog?.close()"><X/></button>
    </div>
    <p role="alert" v-if="error" class="alert">{{error}}</p>
    <template v-if="detail">
      <div class="row tools">
        <button class="link" @click="back"><ArrowLeft/>К поиску</button>
        <button v-if="!readonly && canAdapt(detail)" class="secondary" @click="adapt">Создать на основе</button>
        <button v-if="insert" @click="add"><Link2/>Вставить ссылку</button>
      </div>
      <article>
        <small>{{kinds[detail.kind]}} · {{detail.locale.toUpperCase()}} · Редакция {{detail.revision}}{{local?' · Сохранено в сессии':''}}</small>
        <small v-if="detail.translation"> · Перевод проекта, черновик</small>
        <p v-if="detail.section">{{detail.section}}</p>
        <h2>{{detail.title}}</h2>
        <p v-if="detail.aliases.length">{{detail.aliases.join(', ')}}</p>
        <div v-html="md.render(detail.body)"></div>
        <footer>
          <a :href="'https://github.com/palikhov/srd-dnd-5e-ru/blob/'+detail.commit+'/docs/'+detail.path" target="_blank" rel="noopener">Исходный документ <ExternalLink :size="14"/></a>
          <p>This work includes material taken from the System Reference Document 5.1 (“SRD 5.1”) by Wizards of the Coast LLC and available at <a href="https://dnd.wizards.com/resources/systems-reference-document" target="_blank" rel="noopener">D&amp;D</a>. The SRD 5.1 is licensed under the <a href="https://creativecommons.org/licenses/by/4.0/legalcode" target="_blank" rel="noopener">Creative Commons Attribution 4.0 International License</a>.</p>
          <p v-if="detail.translation">Русский перевод проекта «За ширмой» · 19.12.2026 · требуется вычитка. Источник на английском языке.</p>
          Перевод сообщества <a href="https://github.com/palikhov/srd-dnd-5e-ru#перевод" target="_blank" rel="noopener">«Киборги и Чародеи»</a> · <a href="https://creativecommons.org/licenses/by-sa/4.0/" target="_blank" rel="noopener">CC BY-SA 4.0</a>. Текст разделён на статьи для поиска.
        </footer>
      </article>
    </template>
    <template v-else>
      <div class="row tools">
        <label class="search"><Search/><input type="search" ref="input" maxlength="120" v-model="query" placeholder="Название или раздел" /></label>
        <select v-model="filter" aria-label="Тип правила">
          <option value="">Все разделы</option>
          <option v-for="(name,key) in kinds" :key="key" :value="key">{{name}}</option>
        </select>
      </div>
      <div class="row tools"><label><input type="checkbox" v-model="content"/> Искать по тексту статей</label>
        <button class="secondary" :disabled="!query.trim()" @click="meaning">По смыслу · Ollama</button>
        <button v-if="semantic" class="link" @click="search()">Обычный поиск</button>
      </div>
      <small v-if="model">{{model}}</small>
      <small role="status">{{busy?'Загрузка…':total?'Найдено · '+total:'Нет совпадений'}}</small>
      <div class="hits" ref="list">
        <button class="hit" v-for="item in items" :key="item.id+item.locale" @click="show(item)">
          <div class="grow">{{item.title}}<small>{{kinds[item.kind]}} {{item.section?'· '+item.section:''}}</small><small v-if="item.snippet">{{item.snippet}}</small></div>
          <span class="badge">{{item.locale.toUpperCase()}}</span>
        </button>
        <button v-if="cursor!==null || error" class="link" :disabled="busy" @click="semantic?meaning():search(cursor!==null)">{{error?'Повторить':'Показать ещё'}}</button>
      </div>
    </template>
  </dialog>
</template>

<style scoped>
.rules[open]{width:min(740px,96vw);height:min(820px,92dvh);display:flex;flex-direction:column;gap:15px;padding:clamp(14px,3vw,28px)}
.tools{flex-wrap:wrap}
.tools button{margin:0}
.tools select{width:auto;flex:1}
.tools .search{max-width:none;flex:2;min-width:200px}
.hits,article{overflow:auto;overscroll-behavior:contain}
.hit{width:100%;text-align:left;background:transparent;color:var(--ink);border-top:1px solid var(--line);border-radius:0}
.hit:hover{background:#e8efe7}
.hit small{display:block;font-weight:400}
article h2{margin:12px 0}
article :deep(p){white-space:normal}
article :deep(table){border-collapse:collapse;display:block;overflow:auto;margin-top:12px}
article :deep(td),article :deep(th){padding:6px;border:1px solid var(--line)}
footer{border-top:1px solid var(--line);margin-top:24px;padding:16px 0;color:var(--muted);font-size:13px}
footer a{text-decoration:underline}
</style>
