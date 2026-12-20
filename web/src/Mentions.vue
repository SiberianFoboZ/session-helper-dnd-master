<script setup lang="ts">
import {ref,watch,computed} from 'vue'
import {dictionary,matches,index} from './mentions'
import {kinds,type Kind} from './cards'
const props=defineProps<{modelValue:string,max?:number,manual?:boolean,disabled?:boolean}>()
const emit=defineEmits<{'update:modelValue':[text:string]}>()
const query=ref('')
const ready=ref(false)
const failed=ref(false)
const picker=ref(false)
watch([()=>props.modelValue,query,index],(_,__,cleanup)=>{
  ready.value=false
  if(!query.value.trim() && props.modelValue.length<3) return
  const timer=setTimeout(async()=>{
    try {await dictionary();ready.value=true;failed.value=false}
    catch {failed.value=true}
  },180)
  cleanup(()=>clearTimeout(timer))
},{immediate:true})
const options=computed(()=>ready.value?matches(props.modelValue,query.value).map(hit=>{
  const {start,label,target}=hit
  const append=query.value.trim().length>0
  const space=append && /\S$/.test(props.modelValue)?' ':''
  const text=props.modelValue.slice(0,start)+space+'['+label+']('+target+')'+props.modelValue.slice(append?start:start+label.length)
  return {...hit,text}
}):[])
function choose(text:string) {
  emit('update:modelValue',text)
  query.value=''
  picker.value=false
}
</script>
<template>
  <div v-if="manual||options.length" class="mentions">
    <button type="button" v-if="manual" class="link" @click="picker=!picker;query=''">{{picker?'Закрыть поиск':'Добавить ссылку'}}</button>
    <input v-if="picker" type="search" v-model="query" maxlength="120" placeholder="Название карточки или статьи" @keydown.enter.prevent/>
    <small v-if="picker&&failed">Справочник недоступен</small>
    <small v-else-if="picker&&ready&&query.trim()&&!options.length">Нет совпадений</small>
    <small v-if="options.length">{{query.trim()?'Добавить в конец':'Связать упоминание'}}</small>
    <button v-for="o in options" :key="o.target" type="button" class="secondary"
      :disabled="disabled||o.text.length>(max||8000)" @click="choose(o.text)">
      {{o.entry.title}} · {{kinds[o.entry.kind as Kind]||(o.entry.kind==='RULE'?'Правило':'Состояние')}} · {{o.entry.locale?.toUpperCase()||'Моя · '+o.entry.id.slice(0,6)}}
    </button>
  </div>
</template>
<style scoped>
.mentions{display:flex;align-items:center;flex-wrap:wrap;gap:6px;margin-block:6px}
.mentions button{margin:0;padding:5px 8px;font-size:13px;overflow-wrap:anywhere;max-width:100%}
</style>
