<script setup lang="ts">
import {ref,onUnmounted} from 'vue'
import {X,Cpu} from 'lucide-vue-next'
import {get} from './api'
type Model={name:string,installed:boolean}
type Status={online:boolean,embed:Model,chat:Model}
const modal=ref<HTMLDialogElement>()
const status=ref<Status>()
const busy=ref(false),failed=ref(false)
let timer=0
function stop(){clearTimeout(timer)}
onUnmounted(stop)
async function check(){
  modal.value?.showModal()
  if(busy.value)return
  stop()
  busy.value=true
  failed.value=false
  try{status.value=await get<Status>('rules/models')}
  catch{failed.value=true}
  finally{
    busy.value=false
    if(modal.value?.open&&(failed.value||!status.value?.chat.installed||!status.value.embed.installed))
      timer=window.setTimeout(()=>{if(modal.value?.open)check()},10000)
  }
}
</script>
<template>
  <button class="browse" @click="check"><Cpu/>Модели Ollama</button>
  <dialog ref="modal" aria-label="Модели Ollama" @close="stop">
    <div class="row"><h2>Модели Ollama</h2><button aria-label="Закрыть модели" class="icon" @click="modal?.close()"><X/></button></div>
    <p v-if="failed">Справочник пока недоступен.</p>
    <p v-else-if="status&&!status.online">Нет соединения с Ollama. Проверьте состояние контейнера.</p>
    <template v-else-if="status">
      <p><b>Поиск по смыслу и подсказки</b><br/>{{status.embed.name}} · {{status.embed.installed?'Установлена':'Пока нет модели'}}</p>
      <p><b>Перевод и сводки</b><br/>{{status.chat.name}} · {{status.chat.installed?'Установлена':'Пока нет модели'}}</p>
      <p v-if="!status.chat.installed||!status.embed.installed">При первом запуске модели по умолчанию загружаются в фоне. Проверяем каждые 10 секунд. Журнал и обычный поиск доступны.</p>
      <p v-else>Обе модели установлены. Первый запрос по смыслу может запустить индексацию справочника.</p>
    </template>
    <button class="secondary" :disabled="busy" @click="check">{{busy?'Проверяем…':'Обновить статус'}}</button>
  </dialog>
</template>
<style scoped>
dialog{width:min(440px,92vw);overflow-wrap:anywhere}
</style>
