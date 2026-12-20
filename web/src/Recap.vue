<script setup lang="ts">
import {ref,onMounted} from 'vue'
import {get} from './api'
import {fragments} from './rules'
import {progress,type Recap} from './adventure'
const props=defineProps<{id:string}>()
const previous=ref<Recap|null>()
const failed=ref(false)
const generating=ref(false)
const story=ref('')
const unavailable=ref(false)
async function narrate(){
  const p=previous.value
  if(!p)return
  generating.value=true
  unavailable.value=false
  try{
    const text=[p.title,p.summary,...p.notes,...p.done.map(t=>'Пройдена сцена '+t),
      ...p.quests.map(r=>r.quest.title+' · '+progress(r.quest))].map(plain).join('\n').slice(0,12000)
    const response=await fetch('/api/v1/rules/narrative',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({text})})
    if(!response.ok)throw Error()
    story.value=(await response.json()).response
  }catch{unavailable.value=true}
  finally{generating.value=false}
}
const plain=(text:string)=>fragments(text).map(t=>t.label).join('')
async function load(){
  failed.value=false
  try{previous.value=(await get<{previous:Recap|null}>('sessions/'+props.id+'/recap')).previous}
  catch{failed.value=true}
}
onMounted(load)
</script>
<template>
  <details v-if="previous" class="paper">
    <summary>В прошлой игре · {{previous.title}}</summary>
    <p v-if="previous.summary">{{plain(previous.summary)}}</p>
    <p v-if="previous.done.length"><b>Пройдены</b> · {{previous.done.join(', ')}}</p>
    <p v-if="previous.skipped.length"><b>Пропущены</b> · {{previous.skipped.join(', ')}}</p>
    <p v-if="previous.remaining.length"><b>Остались открытыми</b> · {{previous.remaining.join(', ')}}</p>
    <template v-if="previous.notes.length">
      <h3>Последние заметки</h3>
      <p v-for="(note,i) in previous.notes" :key="i">{{plain(note)}}</p>
    </template>
    <template v-if="previous.quests.length">
      <h3>Изменения квестов</h3>
      <p v-for="r in previous.quests" :key="r.id">{{r.quest.thread}} · {{r.quest.title}} · {{progress(r.quest)}}</p>
    </template>
    <button v-if="!story" class="secondary" :disabled="generating" @click="narrate">{{generating?'Готовим пересказ…':'Выбрать главное с Ollama'}}</button>
    <small v-if="unavailable">Модель недоступна. Выше показана сводка по журналу.</small>
    <template v-if="story"><small>Фрагменты журнала, выбранные Ollama</small><p>{{story}}</p></template>
    <a :href="'#'+previous.id">Открыть журнал предыдущей игры →</a>
  </details>
  <button v-if="failed" class="link" @click="load">Повторить загрузку сводки</button>
</template>
<style scoped>
details{padding:14px 20px;margin:14px 0;background:#f4f0df}
summary,a{color:var(--green);font-weight:600;cursor:pointer}
p{max-height:10em;overflow:auto}
</style>
