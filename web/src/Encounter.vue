<script setup lang="ts">
import {computed,ref} from 'vue'
import {Plus,Swords,X} from 'lucide-vue-next'
import type {Enemy} from './api'
import {copy,signed} from './party'
import MonsterSearch from './MonsterSearch.vue'
import RuleText from './RuleText.vue'

const props=defineProps<{enemies?:Enemy[],draft:boolean,live:boolean,locked:boolean,canStart:boolean}>()
const emit=defineEmits<{save:[enemies:Enemy[]],start:[enemies:Enemy[]]}>()
const dialog=ref<HTMLDialogElement>()
const list=ref<Enemy[]>([])
const count=computed(()=>list.value.reduce((n,r)=>n+Number(r.count),0))
const editing=ref(false)
function edit(){
  list.value=copy(props.enemies||[])
  editing.value=true
  dialog.value?.showModal()
}
function save(){
  if(count.value>50||props.locked)return
  emit('save',list.value.map(e=>({...e,name:e.name.trim()})))
  dialog.value?.close()
}
</script>

<template>
  <div v-if="draft||enemies?.length" :class="{encounter:enemies?.length}">
    <div v-if="enemies?.length">
      <div class="eyebrow">Подготовленный бой</div>
      <div class="enemy" v-for="(e,i) in enemies" :key="i">
        <strong>{{e.count}} × {{e.name}}</strong>
        <small>КБ {{e.ac}} · {{e.hp}} ХП · Иниц. {{signed(e.bonus)}}</small>
        <RuleText v-if="e.source" :text="e.source"/>
      </div>
    </div>
    <button v-if="draft" class="link" :disabled="locked" @click="edit"><Swords/>{{enemies?.length?'Изменить бой':'Подготовить бой'}}</button>
    <button v-else-if="live&&enemies?.length" :disabled="locked||!canStart" @click="emit('start',enemies)"><Swords/>Начать бой сцены</button>
    <small v-if="live&&enemies?.length">Инициатива группы и противников определяется броском d20.</small>
    <dialog ref="dialog" aria-label="Подготовка боя" @close="editing=false">
      <form v-if="editing" @submit.prevent="save">
        <div class="row"><h2>Подготовка боя</h2>
          <button type="button" class="icon" aria-label="Отменить подготовку" @click="dialog?.close()"><X/></button>
        </div>
        <MonsterSearch @add="list.push($event)"/>
        <div class="foe" v-for="(e,i) in list" :key="i">
          <label>Противник<input v-model="e.name" required maxlength="110" pattern=".*\S.*"></label>
          <label>Количество<input v-model.number="e.count" type="number" required min="1" max="50"></label>
          <label>КБ<input v-model.number="e.ac" type="number" required min="0" max="99"></label>
          <label>Хиты<input v-model.number="e.hp" type="number" required min="1" max="9999"></label>
          <label>Бонус инициативы<input v-model.number="e.bonus" type="number" required min="-30" max="99"></label>
          <button type="button" class="icon" aria-label="Убрать противника" @click="list.splice(i,1)"><X/></button>
          <div v-if="e.source" class="source"><RuleText :text="e.source"/></div>
        </div>
        <div class="row">
          <button type="button" class="secondary" @click="list.push({name:'',count:1,ac:10,hp:10,bonus:0,source:''})"><Plus/>Добавить вручную</button>
          <small>Противников {{count}} / 50</small>
        </div>
        <small>При запуске к бою присоединятся все персонажи кампании. У каждого противника будут свои хиты и ход.</small>
        <button :disabled="locked||count>50||(!list.length&&!enemies?.length)">{{list.length?'Сохранить бой':'Удалить бой из сцены'}}</button>
      </form>
    </dialog>
  </div>
</template>

<style scoped>
.encounter{margin:16px 0;padding:14px;border:1px solid var(--line);background:#f8f6ed;border-radius:10px}
.enemy,.foe{display:flex;flex-wrap:wrap;gap:10px;align-items:center;padding:10px 0}
.enemy strong{flex:1 1 130px}
.foe{align-items:end;border-top:1px solid var(--line)}
.foe label{flex:1 1 76px;min-width:0}
.foe label:first-child{flex-basis:170px}
.foe label:nth-child(5){flex-basis:128px}
.source{width:100%}
dialog{width:min(860px,96vw);max-height:90dvh;font-size:14px}
.row{flex-wrap:wrap}
small{display:block;margin:6px 0}
</style>
