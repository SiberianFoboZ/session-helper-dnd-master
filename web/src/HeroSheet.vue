<script setup lang="ts">
import { abilities, details, signed, type Hero } from './party'
const props=defineProps<{sheet:Hero,busy:boolean}>()
defineEmits(['save','cancel'])
const numbers={level:['Уровень',1,20],ac:['Класс брони',0,99],hp:['Хиты',0,9999],maxHp:['Макс. хиты',1,9999],
  temp:['Врем. хиты',0,9999],bonus:['Бонус инициативы',-30,99],speed:['Скорость, фт',0,999],passive:['Пасс. восприятие',0,99]} as const
let lastDex=props.sheet.dex
function dexterity(event:Event){
  const h=props.sheet
  const value=(event.target as HTMLInputElement).valueAsNumber
  if(Number.isInteger(value)){
    h.bonus=Number(h.bonus)+Math.floor(value/2)-Math.floor(lastDex/2)
    lastDex=value
  }
}
</script>

<template>
  <form @submit.prevent="$emit('save')">
    <div class="row"><h2>Лист персонажа</h2><button type="button" class="secondary" :disabled="busy" @click="$emit('cancel')">Назад</button></div>
    <fieldset :disabled="busy">
      <label>Имя персонажа<input v-model="sheet.name" required maxlength="120" autofocus></label>
      <label>Игрок<input v-model="sheet.player" maxlength="120"></label>
      <label>Класс и подкласс<input v-model="sheet.role" maxlength="120"></label>
      <label>Раса<input v-model="sheet.ancestry" maxlength="120"></label>
      <label>Предыстория<input v-model="sheet.background" maxlength="120"></label>
    </fieldset>
    <fieldset :disabled="busy" class="stats">
      <label v-for="([title,min,max],key) in numbers" :key="key">{{title}}
        <input v-model.number="sheet[key]" type="number" required :min="min" :max="key==='hp'?sheet.maxHp:max">
      </label>
    </fieldset>
    <div class="row"><strong>Характеристики</strong><small>Бонус мастерства +{{2+Math.floor((sheet.level-1)/4)}}</small></div>
    <fieldset :disabled="busy" class="abilities">
      <label v-for="(title,key) in abilities" :key="key">{{title}}
        <input v-model.number="sheet[key]" :aria-label="title" type="number" min="1" max="30" required
          @input="key==='dex' && dexterity($event)">
        <strong>{{signed(Math.floor(sheet[key]/2)-5)}}</strong>
      </label>
    </fieldset>
    <small>Модификатор Ловкости уже включён в бонус инициативы. Бонус можно изменить вручную.</small>
    <details v-for="(title,key) in details" :key="key">
      <summary>{{title}} {{sheet[key]?'· заполнено':''}}</summary>
      <textarea v-model="sheet[key]" :aria-label="title" rows="4" maxlength="6000" :disabled="busy"/>
    </details>
    <button :disabled="busy||!sheet.name.trim()">Сохранить персонажа</button>
  </form>
</template>

<style scoped>
fieldset{display:grid;grid-template-columns:repeat(auto-fit,minmax(130px,1fr));gap:12px;border:none;padding:0;margin:0;min-width:0}
.stats{grid-template-columns:repeat(4,1fr)}
.abilities{grid-template-columns:repeat(6,1fr);text-align:center}
label{font-size:14px;min-width:0}
.abilities label{background:#f2f1e8;padding:8px 4px;border-radius:8px}
.abilities input{text-align:center;margin-bottom:4px}
summary{cursor:pointer;font-weight:600}
@media(max-width:760px){.stats,.abilities{grid-template-columns:repeat(2,1fr)}}
</style>
