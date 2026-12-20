<script setup lang="ts">
import {ref,watch,onBeforeUnmount} from 'vue'
import {get,type Enemy} from './api'
import {readReference,reference,type Rule,type RuleRow} from './rules'
import {Search,Plus} from 'lucide-vue-next'

const emit=defineEmits<{add:[enemy:Enemy]}>()
const query=ref('')
const matches=ref<RuleRow[]>([])
const next=ref<number|null>(null)
const loading=ref(false)
const selecting=ref(false)
const notice=ref('')
let timer:number
let serial=0
watch(query,()=>{
  clearTimeout(timer)
  serial++
  matches.value=[]
  next.value=null
  notice.value=''
  loading.value=!!query.value.trim()
  if(loading.value)timer=window.setTimeout(()=>search(),230)
})
onBeforeUnmount(()=>{clearTimeout(timer);serial++})

async function search(cursor=0){
  const token=++serial
  loading.value=true
  notice.value=''
  try{
    const params=new URLSearchParams({q:query.value.trim(),kind:'MONSTER',limit:'6',cursor:String(cursor)})
    const result=await get<{items:RuleRow[],nextCursor:number|null}>('rules?'+params)
    if(token!==serial)return
    matches.value.push(...result.items)
    next.value=result.nextCursor
    if(!matches.value.length)notice.value='Существа не найдены. Попробуйте другое название или добавьте вручную.'
  }catch{
    if(token===serial)notice.value='Справочник недоступен. Можно добавить противника вручную.'
  }finally{if(token===serial)loading.value=false}
}

async function select(row:RuleRow){
  selecting.value=true
  const token=++serial
  try{
    const {data}=await readReference<Rule>('',row)
    if(token!==serial)return
    const body=data.body.replace(/\*/g,'')
    const ac=Number(body.match(/(?:Armor Class|Класс (?:защиты|брони)|КД)\s*:?\s*(\d+)/i)?.[1])
    const hp=Number(body.match(/(?:Hit Points|Хиты)\s*:?\s*(\d+)/i)?.[1])
    const dex=Number(body.match(/^\s*\|\s*\d+\s*\([^)]*\)\s*\|\s*(\d+)/m)?.[1]
      ?? body.match(/СИЛ\s+ЛВК\s+ВЫН\s+\d+\s*\([^)]*\)\s*(\d+)/i)?.[1])
    if(!ac||!hp||!dex){
      notice.value='В статье «'+data.title+'» нет полного набора характеристик. Выберите базовое существо или добавьте противника вручную.'
      return
    }
    emit('add',{name:data.title.slice(0,110),count:1,ac,hp,
      bonus:Math.floor(dex/2)-5,source:reference(row)})
    matches.value=[]
    next.value=null
    notice.value='Добавлено · '+data.title
  }catch{notice.value='Не удалось прочитать статью. Повторите выбор.'}
  finally{selecting.value=false;loading.value=false}
}
</script>

<template>
  <div class="lookup">
    <label><Search/>Существа из справочника SRD
      <input type="search" aria-label="Поиск существ" v-model="query" :disabled="selecting" maxlength="120" placeholder="Гоблин, волк, Dire Wolf…">
    </label>
    <small v-if="loading||selecting">Загрузка…</small>
    <small v-else-if="notice">{{notice}}</small>
    <div class="results">
      <button v-for="r in matches" :key="r.id+r.locale" type="button" class="secondary" :disabled="selecting||loading" @click="select(r)">
        <Plus/>{{r.title}}
      </button>
      <button v-if="next!==null" type="button" class="link" :disabled="loading||selecting" @click="search(next)">Ещё</button>
    </div>
  </div>
</template>

<style scoped>
.lookup{padding:14px;background:#f2f1e8;border-radius:10px;margin-bottom:12px}
label{display:block;font-weight:600}
label svg{width:17px;height:17px;vertical-align:middle;margin-right:8px}
.results{display:flex;flex-wrap:wrap;gap:6px}
.results button{padding:6px 10px;font-size:14px;margin-top:8px}
</style>
