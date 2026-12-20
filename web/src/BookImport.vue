<script setup lang="ts">
import {computed,ref,shallowRef} from 'vue'
import {FileUp,X,Plus} from 'lucide-vue-next'
import {candidates,chapters,extract,normalize,splitPages,type Sheet,type Candidate,type Chapter} from './book'
import {kinds,type CardRef} from './cards'
import {get} from './api'
import {invalidate} from './mentions'
import {subjects,labels,scenes,translate,type Subject} from './sceneImport'
import type {Art} from './pdf'
import {tokens} from './rules'
const emit=defineEmits<{imported:[id:string]}>()
const dialog=ref<HTMLDialogElement>()
const name=ref('')
const fileName=ref('')
const sheets=shallowRef<Sheet[]>([])
const list=ref<Chapter[]>([])
const selected=ref(0)
const current=computed(()=>list.value[selected.value])
const text=ref<HTMLTextAreaElement>()
const mode=ref<'auto'|'headings'|'pages'>('auto')
const review=ref(false)
const busy=ref(false)
const status=ref('')
const error=ref('')
const ocr=ref(false),pictures=ref(false)
const images=ref<Art[]>([])
const world=ref<Subject[]>([])
let controller:AbortController|undefined
const translating=ref(false)
function russian(){
  run(async()=>{
    controller=new AbortController()
    translating.value=true
    try{
      current.value.translation=await translate(current.value.text,(n,total)=>status.value='Перевод · '+n+' / '+total,controller.signal)
    }catch(e){if(!controller.signal.aborted)throw e}
    finally{translating.value=false}
  })
}
const cards=ref<Candidate[]>([])
const chosen=computed(()=>list.value.filter(c=>c.include))
const complete=ref('')
const campaign=ref('')
type Entry=CardRef&{title:string,kind:string,locale:string|null,aliases:string[]}
const entries=shallowRef<Entry[]>([])
const personal=computed(()=>new Map(entries.value.filter(e=>!e.locale).map(e=>[e.kind+':'+normalize(e.title),e])))
const key=(item:Candidate)=>item.type+':'+normalize(item.name)
const fresh=computed(()=>cards.value.filter(item=>item.include&&!personal.value.has(key(item))))
const skipCount=computed(()=>sheets.value.filter(s=>!s.text.trim()).length)
const references=ref(true)
const locked=ref(false)
const fileKey=ref(0)
let batch='',book=''
function open(){
  if(!locked.value){
    fileKey.value++
    sheets.value=[]
    list.value=[]
    status.value=error.value=complete.value=''
    review.value=false
    mode.value='auto'
  }
  dialog.value?.showModal()
}
function close(){
  if(busy.value)return
  if(locked.value&&!confirm('Уже созданные карточки останутся в библиотеке. Закрыть импорт?'))return
  locked.value=false
  dialog.value?.close()
}
function split(){
  list.value=chapters(sheets.value,name.value,mode.value)
  selected.value=0
}
async function run(action:()=>Promise<void>){
  if(busy.value)return
  busy.value=true
  error.value=''
  try{await action()}catch(e){error.value=(e as Error).message}
  finally{busy.value=false;status.value=''}
}
function load(event:Event){
  const input=event.target as HTMLInputElement
  const file=input.files?.[0]
  if(!file)return
  run(async()=>{
    list.value=[]
    sheets.value=[]
    images.value=[]
    input.value=''
    fileName.value=file.name
    name.value=file.name.replace(/\.pdf$/i,'').slice(0,120)
    status.value='Открываем PDF…'
    const {readBook}=await import('./pdf')
    sheets.value=await readBook(file,(n,total)=>status.value='Чтение страниц · '+n+' / '+total,ocr.value,pictures.value?images.value:undefined)
    split()
  })
}
function divide(){
  const i=text.value?.selectionStart||0
  const c=current.value
  if(!c.text.slice(0,i).trim()||!c.text.slice(i).trim())return
  const rest=c.text.slice(i).trim()
  c.text=c.text.slice(0,i).trim()
  list.value.splice(selected.value+1,0,{title:rest.split('\n')[0].slice(0,120),text:rest,page:c.page,include:true})
  selected.value++
}
function merge(){
  const i=selected.value
  if(current.value.translation)list.value[i-1].translation=[list.value[i-1].translation,current.value.translation].filter(Boolean).join('\n\n')
  list.value[i-1].text+='\n\n'+current.value.text
  list.value.splice(i,1)
  selected.value--
}
function scan(){
  run(async()=>{
    if(!name.value.trim()||!chosen.value.length||chosen.value.length>300||chosen.value.some(c=>!c.text.trim()||!c.title.trim()))
      throw Error('Введите название и выберите от 1 до 300 непустых глав.')
    entries.value=await get<Entry[]>('rules/mentions')
    cards.value=candidates(list.value)
    world.value=subjects(list.value)
    for(const a of images.value){
      a.chapter=0
      list.value.forEach((c,i)=>{if(c.page<=a.page)a.chapter=i})
      if(!list.value[a.chapter].include)a.include=false
    }
    review.value=true
    batch=crypto.randomUUID()
    book=crypto.randomUUID()
  })
}
function add(){
  cards.value.push({chapter:list.value.findIndex(c=>c.include),name:'',type:'ITEM',description:'',include:true})
}
async function send(path:string,body:unknown,id:string){
  const data=JSON.stringify(body)
  if(new Blob([data]).size>(path==='campaigns/book'?60:9)*1024*1024)throw Error('Пакет слишком большой. Выберите меньше глав.')
  const r=await fetch('/api/v1/'+path,{method:'POST',headers:{'Idempotency-Key':id,'Content-Type':'application/json'},body:data})
  const value=await r.json().catch(()=>null)
  if(!r.ok)throw Error(value?.message||'Сервис недоступен. Повторите импорт.')
  return value
}
function linker(lookup:Map<string,string>){
  const names=[...lookup.keys()].filter(x=>x.length>=3&&!/[[\]\n]/.test(x)).sort((a,b)=>b.length-a.length)
  if(!names.length)return (raw:string)=>raw
  const pattern=new RegExp('(?<![\\p{L}\\p{N}_])(?:'+names.map(n=>n.replace(/[.*+?^$()|[\]\\]/g,'\\$&').replace(/е/g,'[её]')).join('|')+')(?![\\p{L}\\p{N}_])','giu')
  return (raw:string)=>{
  const existing=[...raw.matchAll(tokens)]
  const used=new Set<string>()
  return raw.replace(pattern,(label:string,pos:number)=>{
    const target=lookup.get(normalize(label))
    if(!target||used.has(target)||existing.some(m=>pos>=m.index!&&pos<m.index!+m[0].length))return label
    used.add(target)
    return '['+label+']('+target+')'
  })
  }
}
function save(){
  run(async()=>{
    const enabled=cards.value.filter(c=>c.include)
    if(enabled.some(c=>!c.name.trim())||new Set(enabled.map(key)).size!==enabled.length)
      throw Error('Заполните названия и исключите повторы одного типа.')
    if(fresh.value.length>500)throw Error('За один раз можно создать до 500 карточек.')
    const forms=fresh.value.map(item=>{
      const c=list.value[item.chapter]
      const data=extract(item.type,item.name,item.description)
      data.tags=['PDF']
      data.customFields=[{type:'TEXT',label:'Источник',value:fileName.value+' · '+c.title+' · начало главы, с. '+c.page}]
      return data
    })
    // Check chapter sizes using temporary references before writing either service.
    const mapped=new Map(fresh.value.map(item=>[key(item),{id:crypto.randomUUID(),revision:1}]))
    const lookup=new Map<string,string>()
    if(references.value){
      for(const e of entries.value.filter(e=>e.locale&&['ITEM','MONSTER','SPELL'].includes(e.kind)).sort((a,b)=>Number(a.locale==='ru')-Number(b.locale==='ru'))){
        for(const alias of [...e.aliases,e.title])lookup.set(normalize(alias),'srd:'+e.id+'/'+e.locale+'/'+e.revision)
      }
    }
    const appendix=new Map<number,string[]>()
    for(const item of enabled){
      const ref=personal.value.get(key(item))||mapped.get(key(item))!
      const target='card:'+ref.id+'/'+ref.revision
      lookup.set(normalize(item.name),target)
      const label=item.name.replace(/[[\]\n]/g,' ').trim()||kinds[item.type]
      const rows=appendix.get(item.chapter)||[]
      rows.push('- ['+label+']('+target+')')
      appendix.set(item.chapter,rows)
    }
    const selectedWorld=world.value.filter(s=>s.include)
    if(selectedWorld.length>500||selectedWorld.some(s=>!s.name.trim())||
      new Set(selectedWorld.map(s=>s.kind+':'+normalize(s.name))).size!==selectedWorld.length)
      throw Error('Проверьте имена и повторы. Допустимо до 500 объектов мира и квестов.')
    for(const s of selectedWorld){
      if(s.kind!=='QUEST')lookup.set(normalize(s.name),'world:'+s.id+'/1')
    }
    const linkText=linker(lookup)
    const parts=list.value.flatMap((c,i)=>{
      if(!c.include)return []
      const links=appendix.get(i)
      const full=linkText(c.text)+(links?'\n\n## Материалы главы\n'+links.join('\n'):'')
      const {pages,titles,edges}=scenes(full,c.title.trim())
      if(c.translation?.trim()){
        for(const part of splitPages(c.translation)){
          edges[pages.length-1].push(pages.length)
          pages.push(part)
          titles.push('Перевод · '+c.title.slice(0,100))
          edges.push([])
        }
      }
      const art=images.value.filter(a=>a.include&&a.chapter===i).map(({title,data})=>({title,data}))
      if(art.length>10||art.some(a=>!a.title.trim()))throw Error('Укажите названия и выберите до 10 иллюстраций на главу.')
      if(pages.length>100)throw Error('В главе слишком много текста. Разделите её на части.')
      return [{title:c.title.trim(),pages,titles,edges,images:art,
        subjects:selectedWorld.filter(s=>s.chapter===i).map(({id,kind,name,description})=>({id,kind,name,description}))}]
    })
    if(new Blob([JSON.stringify(parts)]).size>60*1024*1024-1024)throw Error('Выберите меньше глав для одного импорта.')
    status.value='Сохраняем карточки…'
    const created:(CardRef&{partial:boolean})[]=forms.length?(await send('cards/book',forms,batch)).items:[]
    locked.value=true
    invalidate()
    const ids=new Map<string,string>([...mapped.values()].map((temp,i)=>[temp.id,created[i].id]))
    for(const part of parts)part.pages=part.pages.map(text=>text.replace(/card:([a-f0-9-]{36})\//g,
      (match,id:string)=>ids.has(id)?'card:'+ids.get(id)+'/':match))
    status.value='Сохраняем главы…'
    const result=await send('campaigns/book',{name:name.value.trim(),chapters:parts},book)
    locked.value=false
    campaign.value=result.id
    complete.value='Глав — '+parts.length+'. Новых карточек — '+created.length+', из них требуют заполнения — '+created.filter(c=>c.partial).length+'. Использовано существующих — '+(enabled.length-created.length)+'.'
  })
}
function finish(){
  dialog.value?.close()
  emit('imported',campaign.value)
}
defineExpose({open})
</script>

<template>
  <dialog ref="dialog" aria-label="Импорт PDF" @cancel.prevent="complete?finish():close()">
    <div class="row"><h2>Импорт PDF</h2><button aria-label="Закрыть импорт" class="icon" :disabled="busy" @click="complete?finish():close()"><X/></button></div>
    <template v-if="complete">
      <h3>{{name}}</h3><p>{{complete}}</p><p>Предметы, монстры и заклинания доступны в разделе «Мои карточки» по тегу PDF.</p>
      <button @click="finish">Открыть кампанию</button>
    </template>
    <template v-else>
      <p v-if="error" class="alert" role="alert">{{error}}</p>
      <p v-if="busy">{{status||'Загрузка…'}}</p>
      <button v-if="translating" @click="controller?.abort()">Остановить перевод</button>
      <fieldset :disabled="busy||locked">
        <template v-if="!review">
          <label><input type="checkbox" v-model="ocr"/> Распознать сканы (OCR, русский и английский)</label>
          <label><input type="checkbox" v-model="pictures"/> Извлечь карты и иллюстрации</label>
          <label>Книга приключения · PDF до 100 МиБ<input :key="fileKey" type="file" accept=".pdf,application/pdf" @change="load"/></label>
          <small>PDF читается в браузере. Выберите опции до открытия файла. OCR обрабатывает страницы с менее чем 12 символами.</small>
          <template v-if="list.length">
            <label>Название кампании<input v-model="name" maxlength="120"/></label>
            <label>Разделение на главы<select v-model="mode" @change="split">
              <option value="auto">Закладки или заголовки</option><option value="headings">По заголовкам</option><option value="pages">По страницам</option>
            </select></label>
            <small>Смена способа сбросит правки глав. Страниц без текста — {{skipCount}}. Каждая выбранная глава станет черновиком сессии.</small>
            <div class="row"><select aria-label="Глава" v-model="selected"><option v-for="(c,i) in list" :key="i" :value="i">{{i+1}} · {{c.title}} · с. {{c.page}}</option></select>
              <label><input type="checkbox" v-model="current.include"/> Включить</label></div>
            <input aria-label="Заголовок главы" maxlength="120" v-model="current.title"/>
            <textarea ref="text" aria-label="Текст главы" rows="10" v-model="current.text"/>
            <button class="secondary" @click="russian">Перевести главу на русский · Ollama</button>
            <label v-if="current.translation!==undefined">Черновик перевода · сохранится после оригинала. Очистите, чтобы исключить.
              <textarea rows="6" v-model="current.translation"/></label>
            <div class="buttons"><button class="secondary" @click="divide">Разделить у курсора</button>
              <button class="secondary" :disabled="!selected" @click="merge">Объединить с предыдущей</button></div>
            <button @click="scan">Найти объекты · глав {{chosen.length}}</button>
          </template>
        </template>
        <template v-else>
          <p>{{name}} · глав {{chosen.length}} · найдено объектов {{cards.length+world.length}}</p>
          <details v-for="s in world" :key="s.id">
            <summary>{{s.include?'✓':'—'}} {{s.name}} · {{labels[s.kind]}}</summary>
            <label><input type="checkbox" v-model="s.include"/> Включить в кампанию</label>
            <input aria-label="Название из книги" v-model="s.name" maxlength="120"/>
            <textarea aria-label="Описание из книги" rows="4" v-model="s.description" :maxlength="s.kind==='QUEST'?2000:8000"/>
          </details>
          <p v-if="pictures">Иллюстраций найдено — {{images.length}}. Отметьте нужные, до 10 на главу.</p>
          <div v-for="(a,i) in images" :key="i" class="art">
            <img loading="lazy" :src="'data:image/jpeg;base64,'+a.data" :alt="a.title"/>
            <label><input type="checkbox" v-model="a.include" :disabled="!list[a.chapter].include"/> Сохранить · с. {{a.page}}</label>
            <input aria-label="Название иллюстрации" maxlength="120" v-model="a.title"/>
            <select aria-label="Глава иллюстрации" v-model="a.chapter"><option v-for="(c,n) in list" :key="n" :value="n" :disabled="!c.include">{{c.title}}</option></select>
          </div>
          <small>Описание ограничено 8 000 символами, полный текст остаётся в главе. Проверьте имена и границы описаний. Совпадения по типу и названию используют существующую карточку. Неполные блоки сохраняются с исходным текстом.</small>
          <label><input type="checkbox" v-model="references"/> Связать упоминания с SRD</label>
          <details v-for="(item,i) in cards" :key="i">
            <summary>{{item.include?'✓':'—'}} {{item.name||'Новый объект'}} · {{kinds[item.type]}} · {{personal.has(key(item))?'Уже есть':'Создать'}}</summary>
            <label><input type="checkbox" v-model="item.include"/> Включить объект</label>
            <input aria-label="Имя объекта" v-model="item.name" maxlength="120"/>
            <select aria-label="Вид объекта" v-model="item.type"><option value="ITEM">Предмет</option><option value="SPELL">Заклинание</option><option value="MONSTER">Монстр</option></select>
            <select aria-label="Исходная глава" v-model="item.chapter"><option v-for="(c,n) in list" :value="n" :key="n" :disabled="!c.include">{{c.title}}</option></select>
            <textarea aria-label="Описание из PDF" v-model="item.description" rows="6" maxlength="8000"/>
          </details>
          <div class="buttons"><button class="secondary" @click="add"><Plus/>Добавить объект</button><button class="link" @click="review=false">Вернуться к главам</button></div>
        </template>
      </fieldset>
      <p v-if="locked&&!busy">Карточки уже сохранены. Повтор завершит перенос глав без дублирования.</p>
      <small v-if="review">Кампанию увидите только вы. Карточки из PDF попадут в общую библиотеку всех мастеров.</small>
      <button v-if="review" :disabled="busy" @click="save"><FileUp/>{{locked?'Повторить':'Создать кампанию и карточки'}}</button>
    </template>
  </dialog>
</template>

<style scoped>
.art{display:grid;gap:6px}
.art img{max-width:100%;max-height:180px}
dialog{width:min(780px,96vw);max-height:92dvh}
fieldset{display:grid;grid-template-columns:minmax(0,1fr);min-width:0;gap:13px;border:0;margin:15px 0;padding:0}
.buttons{display:flex;gap:10px;flex-wrap:wrap}
.buttons button{margin:0}
.row label{white-space:nowrap}
details{padding:10px;background:#f5f4ea;border-radius:9px}
summary{cursor:pointer;font-weight:600}
details>*+*{margin-top:8px}
</style>
