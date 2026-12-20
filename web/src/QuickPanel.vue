<script setup lang="ts">
import {computed,inject,ref,watch} from 'vue'
import {ArrowUp,ArrowDown,Plus,RefreshCw,X,Pin} from 'lucide-vue-next'
import {kinds,libraryKey,type Card} from './cards'
import type {Plan,Page} from './api'

const props=defineProps<{plan:Plan,page:Page,cards:Card[],draft:boolean,locked:boolean}>()
const emit=defineEmits<{pin:[card:Card,pageId:string|null],refresh:[card:Card]}>()
const library=inject(libraryKey)!
const scope=ref<'page'|'session'>('page')
const search=ref('')
const preferences=ref({compact:false,globalFirst:false,hideScene:false,hideSession:false})
const settings=ref(false)
const type=ref('')
const warning=ref(false)
try{
  const previous=JSON.parse(localStorage.getItem('quick.settings')||'{}')
  for(const key of Object.keys(preferences.value) as (keyof typeof preferences.value)[])
    if(typeof previous[key]==='boolean')preferences.value[key]=previous[key]
}catch{warning.value=true}
watch(preferences,()=>{
  try{localStorage.setItem('quick.settings',JSON.stringify(preferences.value))}
  catch{warning.value=true}
},{deep:true})
const sections=computed(()=>{
  const groups=[
    {name:'Эта сцена',ids:props.page.pins},
    {name:'Вся сессия',ids:props.plan.globalPins}
  ]
  const result=groups.map((group,i)=>({
    ...group,cards:group.ids.flatMap(id=>{
      if(!props.draft && !preferences.value.hideScene && i===1 && props.page.pins.includes(id)) return []
      const card=props.cards.find(c=>c.id===id)
      if(!card||(type.value&&card.type!==type.value)||!card.name.toLowerCase().includes(search.value.toLowerCase())) return []
      return [card]
    })
  })).filter((g,i)=>props.draft||!(i?preferences.value.hideSession:preferences.value.hideScene))
  return preferences.value.globalFirst?result.reverse():result
})
function choose() {
  const pageId=scope.value==='page'?props.page.id:null
  library({choose:card=>{search.value='';emit('pin',card,pageId)}})
}
function move(ids:string[],id:string,offset:number) {
  const i=ids.indexOf(id)
  ids.splice(i+offset,0,ids.splice(i,1)[0])
}
</script>

<template>
  <section class="paper quick" :class="{compact:preferences.compact}">
    <h3><Pin :size="18"/> Быстрые ссылки</h3>
    <button class="link" :aria-expanded="settings" @click="settings=!settings">Настроить панель</button>
    <div class="prefs" v-if="settings">
      <label><input type="checkbox" v-model="preferences.compact"/> Компактный вид</label>
      <label><input type="checkbox" v-model="preferences.globalFirst"/> Сначала вся сессия</label>
      <label><input type="checkbox" v-model="preferences.hideScene"/> Скрывать сцену в игре</label>
      <label><input type="checkbox" v-model="preferences.hideSession"/> Скрывать общие в игре</label>
      <small>{{warning?'Настройки действуют до закрытия':'Сохранено в этом браузере'}}</small>
    </div>
    <template v-if="draft">
      <select aria-label="Где закрепить" v-model="scope">
        <option value="page">На этой странице</option>
        <option value="session">На всю сессию</option>
      </select>
      <button class="link" :disabled="locked" @click="choose"><Plus/>Закрепить карточку</button>
    </template>
    <select v-if="type||page.pins.length||plan.globalPins.length" aria-label="Тип быстрой ссылки" v-model="type">
      <option value="">Все типы</option><option v-for="(name,key) in kinds" :key="key" :value="key">{{name}}</option>
    </select>
    <input type="search" v-if="page.pins.length+plan.globalPins.length>3||search" v-model="search" placeholder="Поиск в ссылках">
    <small v-if="sections.every(s=>!s.cards.length)">{{!sections.length?'Разделы скрыты':search||type?'Нет совпадений':'Нет видимых закреплений'}}</small>
    <template v-for="section in sections" :key="section.name">
      <template v-if="section.cards.length">
        <div class="eyebrow">{{section.name}}</div>
        <div class="pin" v-for="c in section.cards" :key="c.id">
          <button class="open-pin" @click="library({snapshot:c})">
            {{c.name}}<small>{{kinds[c.type]}} · ред. {{c.revision}}</small>
          </button>
          <div v-if="draft" class="controls">
            <button class="icon" title="Выше" aria-label="Выше" :disabled="locked||section.ids[0]===c.id" @click="move(section.ids,c.id,-1)"><ArrowUp/></button>
            <button class="icon" title="Ниже" aria-label="Ниже" :disabled="locked||section.ids.at(-1)===c.id" @click="move(section.ids,c.id,1)"><ArrowDown/></button>
            <button class="icon" title="Обновить во всей сессии" aria-label="Обновить карточку" :disabled="locked" @click="emit('refresh',c)"><RefreshCw/></button>
            <button class="icon" title="Открепить" aria-label="Открепить" :disabled="locked" @click="section.ids.splice(section.ids.indexOf(c.id),1)"><X/></button>
          </div>
        </div>
      </template>
    </template>
  </section>
</template>

<style scoped>
.prefs{display:grid;gap:8px;margin-bottom:12px;font-size:14px}
.compact .open-pin{padding:5px;font-size:14px}
.compact .open-pin small{display:none}
.quick{padding:18px;max-height:75vh;overflow:auto}
.quick h3{margin-bottom:14px}
.quick select,.quick input[type=search]{font-size:14px;padding:8px}
.link{margin:4px 0 10px;padding-inline:0;font-size:14px}
.eyebrow{margin:16px 0 6px}
.pin{border-top:1px solid var(--line)}
.open-pin{display:block;width:100%;text-align:left;background:none;color:var(--green);padding:10px 4px}
.open-pin:hover{background:#e7efe8}
.open-pin small{display:block;font-size:13px;font-weight:400}
.controls{display:flex;justify-content:flex-end;gap:4px;margin-bottom:6px}
.controls svg{width:16px;height:16px}
</style>
