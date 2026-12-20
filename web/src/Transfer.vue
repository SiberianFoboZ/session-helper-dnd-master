<script setup lang="ts">
import {ref} from 'vue'
import {Download,Upload,X} from 'lucide-vue-next'
import type {Campaign} from './api'

const props=defineProps<{campaign?:Campaign}>()
const emit=defineEmits<{imported:[id:string]}>()
const dialog=ref<HTMLDialogElement>()
const busy=ref(false)
const error=ref('')
const data=ref('')
const name=ref('')
const description=ref('')
const key=ref('')
const fileKey=ref(0)
function show(){
  fileKey.value++
  data.value=error.value=name.value=description.value=''
  dialog.value?.showModal()
}
async function run(action:()=>Promise<void>){
  if(busy.value)return
  busy.value=true
  error.value=''
  try{await action()}catch(e){error.value=(e as Error).message}
  finally{busy.value=false}
}
function download(){
  run(async()=>{
    const r=await fetch('/api/v1/campaigns/'+props.campaign!.id+'/export',{cache:'no-store'})
    if(!r.ok)throw Error((await r.json().catch(()=>null))?.message||'Не удалось выгрузить кампанию')
    const link=document.createElement('a')
    link.href=URL.createObjectURL(await r.blob())
    link.download=props.campaign!.name.replace(/[^а-яёa-z0-9 _-]/gi,'_')+'.json'
    link.click()
    setTimeout(()=>URL.revokeObjectURL(link.href),30000)
  })
}
function select(event:Event){
  const input=event.target as HTMLInputElement
  const file=input.files?.[0]
  data.value=''
  if(!file)return
  run(async()=>{
    if(file.size>64*1024*1024)throw Error('Архив превышает 64 МиБ')
    const text=await file.text()
    let bundle
    try{bundle=JSON.parse(text)}catch{throw Error('Файл не содержит JSON')}
    if(bundle?.format!=='session-helper/1'||typeof bundle.name!=='string'||!Array.isArray(bundle.sessions)||!Array.isArray(bundle.images))
      throw Error('Неверный формат кампании')
    name.value=(bundle.name.slice(0,110)+' · копия')
    description.value='Сессий — '+bundle.sessions.length+', изображений — '+bundle.images.length
    key.value=crypto.randomUUID()
    data.value=text
  })
}
function rename(){key.value=crypto.randomUUID()}
function restore(){
  run(async()=>{
    const bundle=JSON.parse(data.value)
    bundle.name=name.value.trim()
    const response=await fetch('/api/v1/campaigns/import',{method:'POST',body:JSON.stringify(bundle),
      headers:{'Content-Type':'application/json','Idempotency-Key':key.value}})
    const result=await response.json().catch(()=>null)
    if(!response.ok)throw Error(result?.message||'Импорт отменён. Проверьте формат и размер файла.')
    data.value=''
    dialog.value?.close()
    emit('imported',result.id)
  })
}
</script>
<template>
  <button type="button" class="secondary" @click="show"><Download/>Перенос кампании</button>
  <dialog ref="dialog" aria-label="Перенос кампании" @cancel="busy&&$event.preventDefault()" @close="data=''">
    <div class="row"><h2>Перенос кампании</h2><button class="icon" :disabled="busy" aria-label="Закрыть перенос" @click="dialog?.close()"><X/></button></div>
    <section v-if="campaign">
      <h3>{{campaign.name}}</h3>
      <p>Файл содержит скрытые заметки мастера, карты, журнал и сохранённые карточки. Не передавайте его игрокам.</p>
      <button :disabled="busy" @click="download"><Download/>Скачать кампанию</button>
    </section>
    <form @submit.prevent="restore">
      <label>Архив кампании · JSON до 64 МиБ<input :key="fileKey" type="file" accept=".json,application/json" :disabled="busy" @change="select"/></label>
      <template v-if="data">
        <small>{{description}}</small>
        <label>Имя новой кампании<input maxlength="120" required :disabled="busy" v-model="name" @input="rename"/></label>
        <button :disabled="busy||!name.trim()"><Upload/>Импортировать копию</button>
      </template>
    </form>
    <p v-if="busy">Обработка…</p>
    <p v-if="error" role="alert" class="alert">{{error}}</p>
  </dialog>
</template>
<style scoped>
section{border-block:1px solid var(--line);padding:18px 0;margin:18px 0}
input[type=file]{max-width:100%}
form{grid-template-columns:minmax(0,1fr)}
</style>
