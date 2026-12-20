<script setup lang="ts">
import {ref,computed} from 'vue'
import {Plus,X,ArrowLeft,ArrowUp,ArrowDown} from 'lucide-vue-next'
import {get,write,type Session} from './api'
import {progress,type Quest,type Revision} from './adventure'
const props=defineProps<{campaign:string,session?:Session}>()
const path=computed(()=>'campaigns/'+props.campaign+'/quests')
const readonly=computed(()=>props.session?.status==='FINISHED')
const dialog=ref<HTMLDialogElement>()
const list=ref<Revision[]>([])
const history=ref<Revision[]>([])
const edit=ref<Quest>()
const source=ref<Revision>()
const busy=ref(false)
const error=ref('')
let initial=''
const stage=()=>({title:'',condition:'',done:false})
const grouped=computed(()=>{
  const result=new Map<string,Revision[]>()
  for(const item of list.value){
    if(!result.has(item.quest.thread))result.set(item.quest.thread,[])
    result.get(item.quest.thread)!.push(item)
  }
  return [...result.entries()]
})
async function run(action:()=>Promise<void>){
  if(busy.value)return
  busy.value=true
  error.value=''
  try{await action()}catch(e){error.value=(e as Error).message}finally{busy.value=false}
}
function open(){
  list.value=[]
  history.value=[]
  edit.value=undefined
  dialog.value?.showModal()
  run(async()=>{list.value=(await get<{items:Revision[]}>(path.value)).items})
}
function begin(row?:Revision){
  source.value=row
  edit.value=row?JSON.parse(JSON.stringify(row.quest)):{thread:'',title:'',note:'',stages:[stage()]}
  initial=JSON.stringify(edit.value)
}
function discard(){
  return !busy.value&&(!edit.value||initial===JSON.stringify(edit.value)||confirm('Отменить изменения квеста?'))
}
function back(){
  if(discard()){edit.value=undefined;history.value=[];error.value=''}
}
function close(){
  if(discard())dialog.value?.close()
}
function changes(row:Revision){
  run(async()=>{history.value=(await get<{items:Revision[]}>(path.value+'/'+row.id+'/revisions')).items})
}
async function persist(quest:Quest,row?:Revision){
  const result=await write(path.value+(row?'/'+row.id:''),{sessionId:props.session?.id??null,quest},row?.version,row?'PUT':'POST')
  list.value=[{id:result.id,version:result.version,at:new Date().toISOString(),sessionTitle:props.session?.title,quest},...list.value.filter(r=>r.id!==row?.id)]
  edit.value=undefined
}
function mark(row:Revision,index:number){
  const quest:Quest=JSON.parse(JSON.stringify(row.quest))
  quest.stages[index].done=!quest.stages[index].done
  run(()=>persist(quest,row))
}
function move(index:number,delta:number){
  const steps=edit.value!.stages
  steps.splice(index+delta,0,...steps.splice(index,1))
}
defineExpose({open})
</script>

<template>
<dialog ref="dialog" aria-label="Сюжетные линии" @cancel.prevent="close">
  <div class="row">
    <button class="icon" v-if="edit||history.length" aria-label="К списку квестов" @click="back"><ArrowLeft/></button>
    <h2 class="grow">Сюжетные линии</h2>
    <button class="icon" aria-label="Закрыть квесты" @click="close"><X/></button>
  </div>
  <p v-if="error" role="alert" class="alert">{{error}}</p>
  <form v-if="edit" :inert="busy" @submit.prevent="run(()=>persist(edit!,source))">
    <label>Сюжетная линия<input list="threads" required maxlength="120" v-model.trim="edit.thread" placeholder="Война гильдий"/></label>
    <datalist id="threads"><option v-for="[thread] in grouped" :key="thread">{{thread}}</option></datalist>
    <label>Название квеста<input required maxlength="120" v-model.trim="edit.title"/></label>
    <section v-for="(s,i) in edit.stages" :key="i">
      <div class="row">
        <b class="grow">Этап {{i+1}}</b>
        <button type="button" class="icon" aria-label="Этап выше" :disabled="i===0||s.done||edit.stages[i-1].done" @click="move(i,-1)"><ArrowUp/></button>
        <button type="button" class="icon" aria-label="Этап ниже" :disabled="i===edit.stages.length-1||s.done" @click="move(i,1)"><ArrowDown/></button>
        <button type="button" class="icon" aria-label="Убрать этап" :disabled="edit.stages.length===1||s.done" @click="edit.stages.splice(i,1)"><X/></button>
      </div>
      <input aria-label="Название этапа" placeholder="Найти свидетеля" required maxlength="120" v-model.trim="s.title"/>
      <textarea aria-label="Условие выполнения" placeholder="Что должно произойти для завершения этапа?" required maxlength="500" v-model.trim="s.condition"/>
    </section>
    <button type="button" class="secondary" :disabled="edit.stages.length>=50" @click="edit.stages.push(stage())"><Plus/>Добавить этап</button>
    <label>Заметка мастера<textarea maxlength="2000" v-model="edit.note"/></label>
    <button>Сохранить квест</button>
  </form>
  <template v-else-if="history.length">
    <section v-for="r in history" :key="r.version">
      <small>Редакция {{r.version}} · {{new Date(r.at).toLocaleString('ru-RU')}} · {{r.sessionTitle||'Вне сессии'}}</small>
      <h3>{{r.quest.thread}} · {{r.quest.title}}</h3>
      <p v-for="(s,i) in r.quest.stages" :key="i">{{s.done?'✓':'○'}} {{s.title}} — {{s.condition}}</p>
      <p v-if="r.quest.note">{{r.quest.note}}</p>
    </section>
  </template>
  <template v-else>
    <p v-if="readonly">Текущее состояние кампании. Для просмотра прежних этапов откройте историю квеста.</p>
    <div class="row actions" v-else>
      <small>{{session?'Изменения сохранятся в сессии «'+session.title+'»':'Изменения сохранятся вне сессии'}}</small>
      <button :disabled="busy" @click="begin()"><Plus/>Новый квест</button>
    </div>
    <p v-if="!list.length&&!busy">Пока нет квестов. Объединяйте их общим названием сюжетной линии.</p>
    <div v-for="[thread,rows] in grouped" :key="thread">
      <h3 class="thread">{{thread}} · {{rows.filter(r=>r.quest.stages.every(s=>s.done)).length}}/{{rows.length}}</h3>
      <section v-for="r in rows" :key="r.id">
        <h3>{{r.quest.title}}</h3>
        <small>{{progress(r.quest)}}</small>
        <label v-for="(s,i) in r.quest.stages" :key="i" class="step">
          <input type="checkbox" :checked="s.done" :disabled="busy||readonly||(i>0&&!r.quest.stages[i-1].done)||!!r.quest.stages[i+1]?.done"
            @click.prevent="mark(r,i)"/>
          <span><b>{{s.title}}</b><br/><small>{{s.condition}}</small></span>
        </label>
        <p v-if="r.quest.note">{{r.quest.note}}</p>
        <div class="actions">
          <button v-if="!readonly" class="link" :disabled="busy" @click="begin(r)">Изменить квест</button>
          <button class="link" :disabled="busy" @click="changes(r)">История квеста</button>
        </div>
      </section>
    </div>
  </template>
</dialog>
</template>
<style scoped>
dialog{width:min(720px,95vw);max-height:90dvh}
section{border:1px solid var(--line);border-radius:12px;padding:16px;margin:12px 0;background:#faf9f2}
form,.thread{margin-top:20px}
.thread{color:var(--green)}
.step{display:flex;gap:10px;align-items:flex-start;margin-top:12px;white-space:pre-wrap}
.step input{accent-color:var(--green);flex:none;width:18px;height:18px}
.actions,.link{margin-top:8px}
textarea{margin-top:8px}
</style>
