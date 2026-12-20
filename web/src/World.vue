<script setup lang="ts">
import Network from './Network.vue'
import {computed,ref} from 'vue'
import {ArrowLeft,Plus,X,MapPin,User,Users,ChevronRight} from 'lucide-vue-next'
import {get,write} from './api'
import {fragments,type Insert} from './rules'
import {kinds,type Entity} from './world'

const props=defineProps<{campaign:string,name?:string}>()
const path=computed(()=>'campaigns/'+props.campaign)
const dialog=ref<HTMLDialogElement>()
const list=ref<Entity[]>([])
const stack=ref<Entity[]>([])
const current=computed(()=>stack.value.at(-1))
const form=ref<Entity>()
const insert=ref<Insert>()
const query=ref('')
const filter=ref('')
const busy=ref(false)
const error=ref('')
const icons={PC:Users,NPC:User,PLACE:MapPin}
const byId=computed(()=>new Map(list.value.map(o=>[o.id,o])))
const visible=computed(()=>list.value.filter(o=>(!filter.value||o.kind===filter.value)
  && (o.name+' '+o.description).toLowerCase().includes(query.value.trim().toLowerCase())))
const incoming=computed(()=>list.value.flatMap(o=>o.links.filter(link=>link.target===current.value?.id).map(link=>({source:o,label:link.label}))))
type Event={at:string,sessionId:string,seq:number,title:string,type:'STARTED'|'NOTE_ADDED'|'FINISHED',text?:string}
const events=ref<Event[]>([])
const showMap=ref(false)
const nodes=computed(()=>list.value.map(o=>({...o,caption:kinds[o.kind]})))
const timeline=ref(false)
const more=ref(false)
const labels={STARTED:'Начало игры',NOTE_ADDED:'Заметка',FINISHED:'Итоги'}
const plain=(text:string)=>fragments(text).map(p=>p.label).join('')
async function run(action:()=>Promise<void>){
  if(busy.value)return
  busy.value=true
  error.value=''
  try{await action()}catch(e){error.value=(e as Error).message}finally{busy.value=false}
}
function open(opts:{id?:string,version?:number,insert?:Insert}={}){
  if(dialog.value?.open)return
  insert.value=opts.insert
  form.value=undefined
  query.value=filter.value=''
  stack.value=[]
  list.value=[]
  showMap.value=false
  timeline.value=false
  dialog.value?.showModal()
  run(async()=>{
    list.value=(await get<{items:Entity[]}>(path.value+'/objects')).items
    if(opts.id){
      const revision=opts.version?await get<Entity>(path.value+'/objects/'+opts.id+'/revisions/'+opts.version):byId.value.get(opts.id)
      if(!revision)throw Error('Объект кампании не найден')
      stack.value=[revision]
    }
  })
}
function chronology(append=false){
  run(async()=>{
    showMap.value=false
    timeline.value=true
    if(!append){events.value=[];more.value=false}
    const data=await get<{items:Event[],more:boolean}>(path.value+'/events?cursor='+events.value.length)
    events.value.push(...data.items)
    more.value=data.more
  })
}
let original=''
function edit(object?:Entity){
  form.value=object?JSON.parse(JSON.stringify(object)):{id:'',version:0,kind:'NPC',name:'',description:'',links:[]}
  original=JSON.stringify(form.value)
}
function save(){
  const item=JSON.parse(JSON.stringify(form.value)) as Entity
  const {id,version,...data}=item
  run(async()=>{
    const result=await write(path.value+'/objects'+(id?'/'+id:''),data,version||undefined,id?'PUT':'POST')
    const saved={...item,name:item.name.trim(),id:result.id,version:result.version}
    list.value=[saved,...list.value.filter(o=>o.id!==id)]
    stack.value=[saved]
    form.value=undefined
  })
}
function choose(item:Entity){
  const label=item.name.replace(/[\[\]\r\n]/g,' ').trim()||kinds[item.kind]
  if(insert.value?.('['+label+'](world:'+item.id+'/'+item.version+')'))dialog.value?.close()
  else error.value='Ссылка не помещается в поле'
}
function visit(id:string){
  const item=byId.value.get(id)
  if(item)stack.value.push(item)
}
function discard(){
  return !form.value||JSON.stringify(form.value)===original||confirm('Закрыть без сохранения?')
}
function back(){
  if(!discard())return
  error.value=''
  if(form.value)form.value=undefined
  else stack.value.pop()
}
function close(){
  if(!busy.value&&discard())dialog.value?.close()
}
defineExpose({open})
</script>

<template>
<dialog ref="dialog" :class="{wide:showMap&&!current}" aria-label="Мир кампании" @cancel.prevent="close">
  <div class="row">
    <button v-if="form||current" class="icon" aria-label="Назад к объектам" :disabled="busy" @click="back"><ArrowLeft/></button>
    <div class="grow"><small>{{name}}</small><h2>Мир кампании</h2></div>
    <button class="icon" aria-label="Закрыть мир кампании" :disabled="busy" @click="close"><X/></button>
  </div>
  <p v-if="error" class="alert" role="alert">{{error}}</p>
  <form v-if="form" :inert="busy" @submit.prevent="save">
    <label>Тип объекта<select v-model="form.kind"><option v-for="(label,key) in kinds" :key="key" :value="key">{{label}}</option></select></label>
    <label>Имя или название<input required maxlength="120" v-model="form.name"/></label>
    <label>Описание<textarea rows="5" maxlength="8000" v-model="form.description"/></label>
    <div class="row"><h3>Связи</h3>
      <button type="button" v-if="list.some(o=>o.id!==form!.id)" class="secondary" :disabled="form.links.length>=100" @click="form.links.push({target:'',label:''})"><Plus/>Связь</button>
    </div>
    <div v-for="(link,i) in form.links" :key="i" class="row">
      <input aria-label="Характер связи" placeholder="Живёт в…" required maxlength="120" v-model="link.label"/>
      <select aria-label="Цель связи" v-model="link.target" required>
        <option value="">Выберите объект</option>
        <option v-for="o in list.filter(o=>o.id!==form!.id)" :key="o.id" :value="o.id">{{o.name}} · {{kinds[o.kind]}}</option>
      </select>
      <button type="button" class="icon" aria-label="Убрать связь" @click="form.links.splice(i,1)"><X/></button>
    </div>
    <button :disabled="busy||!form.name.trim()">Сохранить объект</button>
  </form>
  <article v-else-if="current">
    <small>{{kinds[current.kind]}} · Редакция {{current.version}}</small>
    <h2>{{current.name}}</h2>
    <p>{{current.description}}</p>
    <div class="tools">
      <button v-if="insert" @click="choose(current)">Вставить ссылку</button>
      <button class="secondary" v-if="current.version===byId.get(current.id)?.version" @click="edit(current)">Изменить объект</button>
      <button v-else class="secondary" @click="visit(current.id)">Открыть последнюю редакцию</button>
    </div>
    <h3 v-if="current.links.length">Связи с объектами кампании</h3>
    <button class="record" v-for="link in current.links" :key="link.target" @click="visit(link.target)">{{link.label}} → {{byId.get(link.target)?.name}}<ChevronRight/></button>
    <h3 v-if="incoming.length">Сейчас на объект ссылаются</h3>
    <button class="record" v-for="r in incoming" :key="r.source.id" @click="visit(r.source.id)">{{r.source.name}} → {{r.label}} → {{current.name}}<ChevronRight/></button>
  </article>
  <template v-else>
    <div class="tools">
      <button :disabled="busy" :class="{secondary:timeline||showMap}" @click="timeline=false;showMap=false">Объекты</button>
      <button :disabled="busy" :class="{secondary:!showMap}" @click="showMap=true;timeline=false">Карта связей</button>
      <button :disabled="busy" :class="{secondary:!timeline}" @click="chronology()">Хронология</button>
    </div>
    <Network v-if="showMap" :nodes="nodes" action="Открыть объект" @open="visit"/>
    <template v-else-if="timeline">
      <p v-if="!events.length&&!busy">Здесь появятся заметки и итоги игр этой кампании.</p>
      <a class="event" v-for="e in events" :key="e.sessionId+e.seq" :href="'#'+e.sessionId" @click="dialog?.close()">
        <small>{{new Date(e.at).toLocaleString('ru-RU')}} · {{labels[e.type]}}</small>
        <h3>{{e.title}}</h3><p v-if="e.text">{{plain(e.text)}}</p>
      </a>
      <button v-if="more" class="link" :disabled="busy" @click="chronology(true)">Более ранние события</button>
    </template>
    <template v-else>
      <div class="tools">
        <input type="search" v-model="query" placeholder="Имя, место или описание"/>
        <select aria-label="Фильтр объектов" v-model="filter"><option value="">Все типы</option><option v-for="(name,key) in kinds" :key="key" :value="key">{{name}}</option></select>
        <button class="secondary" :disabled="busy" @click="edit()"><Plus/>Новый объект</button>
      </div>
      <p v-if="!visible.length&&!busy">{{list.length?'Нет совпадений':'Создайте персонажа, NPC или локацию для этой кампании.'}}</p>
      <button class="record" v-for="object in visible" :key="object.id" @click="visit(object.id)">
        <component :is="icons[object.kind]"/><span class="grow">{{object.name}}</span><small>{{kinds[object.kind]}}</small><ChevronRight/>
      </button>
    </template>
  </template>
</dialog>
</template>

<style scoped>
dialog.wide{width:min(1040px,95vw)}
dialog{width:min(740px,95vw);max-height:90dvh;overflow:auto}
@media(max-width:500px){dialog{padding:18px}h2{font-size:23px}}
.tools{display:flex;gap:10px;flex-wrap:wrap;margin:16px 0}
.tools input,.tools select{flex:1 1 150px}
article,form,article h3{margin-top:20px}
.record,.event{display:flex;width:100%;gap:12px;padding:14px 6px;background:transparent;color:var(--ink);text-align:left;border-radius:0;border-top:1px solid var(--line);justify-content:space-between}
.event{display:block}
.record:hover,.event:hover{background:#ecf1e7}
</style>
