<script setup lang="ts">
import {ref} from 'vue'
import {get} from './api'
import {Search,X} from 'lucide-vue-next'
type Hit={id:string,campaign:string,title:string,scene:string,page:number,excerpt:string}
const modal=ref<HTMLDialogElement>()
const query=ref(''),last=ref(''),error=ref('')
const hits=ref<Hit[]>([])
const busy=ref(false),more=ref(false)
async function find(next=false){
  if(busy.value)return
  busy.value=true
  error.value=''
  if(!next){last.value=query.value.trim();hits.value=[];more.value=false}
  try{
    const data=await get<{items:Hit[]}>('campaigns/search?q='+encodeURIComponent(last.value)+'&offset='+hits.value.length)
    hits.value.push(...data.items.slice(0,30))
    more.value=data.items.length>30
  }catch(e){error.value=(e as Error).message}
  finally{busy.value=false}
}
</script>
<template>
  <button class="secondary" @click="modal?.showModal()"><Search/>Поиск по кампаниям</button>
  <dialog ref="modal" aria-label="Поиск по кампаниям">
    <div class="row"><h2>Поиск по кампаниям</h2><button class="icon" aria-label="Закрыть поиск" @click="modal?.close()"><X/></button></div>
    <form class="row" @submit.prevent="find()">
      <input autofocus type="search" aria-label="Фраза в плане" placeholder="Название или текст страницы" v-model="query" maxlength="120"/>
      <button :disabled="busy||query.trim().length<2">Найти</button>
    </form>
    <p v-if="error" class="alert">{{error}}</p>
    <p v-else-if="last&&!busy&&!hits.length">Совпадений нет</p>
    <a v-for="h in hits" :key="h.id+h.page" :href="'#'+h.id" @click="modal?.close()">
      <small>{{h.campaign}} · {{h.title}}</small><strong>Страница {{h.page}} · {{h.scene}}</strong>
      <span>{{h.excerpt}}</span>
    </a>
    <button v-if="more" :disabled="busy" @click="find(true)">Ещё</button>
  </dialog>
</template>
<style scoped>
dialog{width:min(680px,95vw);max-height:85dvh}
a{display:grid;gap:5px;padding:12px 0;overflow-wrap:anywhere;border-bottom:1px solid #ddd}
</style>
