<script setup lang="ts">
import { computed,ref } from 'vue'
import { Plus, ArrowUp, ArrowDown, Trash2 } from 'lucide-vue-next'
import { type CardForm,type Custom, statKeys, stats, cr, modifier, labels, required, optional, choices, groups, groupNames } from './cards'
import Mentions from './Mentions.vue'
import CardPreview from './CardPreview.vue'

const props=defineProps<{card:CardForm,busy:boolean}>()
const emit=defineEmits<{save:[form:CardForm]}>()
const d=computed(()=>props.card.details)
const tags=ref(props.card.tags.join(', '))
const issue=computed(()=>{
  const identifiers=[...props.card.customFields.map(f=>f.label.trim().toLowerCase())]
  if(identifiers.length!==new Set(identifiers).size) return 'Названия дополнительных полей должны быть уникальными'
  const normalized=props.card.tags.map(t=>t.toLowerCase())
  if(normalized.length>20||normalized.some(t=>t.length>40)) return 'Допустимо 20 тегов по 40 символов'
  if(normalized.length!==new Set(normalized).size) return 'Удалите повторяющиеся теги'
  if(props.card.description.length>8000) return 'Сократите описание до 8 000 символов'
  return ''
})
function move<T>(items:T[],i:number,by:number) {
  items.splice(i+by,0,items.splice(i,1)[0])
}
function switchType(f:Custom) {
  f.value=f.type==='BOOLEAN'?false:f.type==='NUMBER'?0:''
}
function attune(e:Event) {
  const input=e.target as HTMLInputElement
  if(!input.checked && d.value.attunementRequirement && !confirm('Очистить условие настройки?')) {
    input.checked=true
    return
  }
  d.value.attunement=input.checked
  if(!input.checked) delete d.value.attunementRequirement
}
function submit() {
  if(issue.value||props.busy) return
  const form:CardForm=JSON.parse(JSON.stringify(props.card))
  form.name=form.name.trim()
  if(form.details.weightLb==='') delete form.details.weightLb
  emit('save',form)
}
</script>

<template>
  <form class="builder" @submit.prevent="submit">
    <fieldset :disabled="busy">
      <p v-if="card.origin" class="notice">Копия из SRD. Проверьте распознанные поля и дополните пропуски по оригиналу.
        <strong v-if="d.stats && statKeys.some(key=>!d.stats![key])">В источнике отсутствуют или некорректны отдельные характеристики. Укажите их вручную.</strong>
      </p>
      <label>Название<input v-model="card.name" required maxlength="120" pattern=".*\S.*"></label>
      <div class="grid">
        <label v-for="key in required[card.type]" :key="key">{{labels[key]}}
          <input v-model="d[key]" required maxlength="300" :list="choices[key]?key:undefined">
          <datalist v-if="choices[key]" :id="key"><option v-for="v in choices[key]" :key="v">{{v}}</option></datalist>
        </label>
        <template v-if="card.type==='MONSTER'">
          <label>Опасность<select v-model="d.cr" required><option value="">Выберите</option><option v-for="v in cr" :key="v">{{v}}</option></select></label>
          <label>Класс защиты<input type="number" min="0" max="99" required v-model.number="d.ac"></label>
          <label>Хиты<input type="number" min="1" max="99999" required v-model.number="d.hp"></label>
        </template>
        <template v-if="card.type==='ITEM'">
          <label>Вес в фунтах<input type="number" min="0" step="any" v-model.number="d.weightLb"></label>
          <label><input type="checkbox" :checked="d.attunement" @change="attune"> Нужна настройка</label>
          <label v-if="d.attunement">Условие настройки<input v-model="d.attunementRequirement" maxlength="300"></label>
          <label><input type="checkbox" :checked="!!d.charges" @change="d.charges=d.charges?undefined:{max:1,recovery:''}"> Заряды</label>
          <template v-if="d.charges">
            <label>Максимум зарядов<input type="number" min="1" max="9999" required v-model.number="d.charges.max"></label>
            <label>Восстановление зарядов<input v-model="d.charges.recovery" required maxlength="300"></label>
          </template>
        </template>
        <template v-if="card.type==='SPELL'">
          <label>Уровень<input type="number" min="0" max="9" required v-model.number="d.level"></label>
          <label><input type="checkbox" v-model="d.concentration"> Концентрация</label>
          <label><input type="checkbox" v-model="d.ritual"> Ритуал</label>
        </template>
      </div>
      <div class="scores" v-if="d.stats">
        <label v-for="key in statKeys" :key="key">{{stats[key]}}
          <input type="number" required min="1" max="30" v-model.number="d.stats[key]">
          <small>{{modifier(d.stats[key])}}</small>
        </label>
      </div>
      <div class="grid">
        <label v-for="key in optional[card.type]" :key="key">{{labels[key]}}<input maxlength="300" v-model="d[key]"></label>
      </div>
      <label v-if="card.type==='ITEM'">Свойства<textarea maxlength="8000" v-model="d.properties"/></label>
      <Mentions v-if="d.properties" v-model="d.properties" :disabled="busy"/>
      <label>Описание<textarea rows="4" maxlength="8000" v-model="card.description" :required="card.type==='SPELL'||card.type==='ABILITY'"/></label>
      <Mentions v-model="card.description" :disabled="busy" manual/>
      <label>Теги через запятую<input v-model="tags" @input="card.tags=($event.target as HTMLInputElement).value.split(',').map(s=>s.trim()).filter(Boolean)"></label>
      <section v-for="key in groups[card.type]" :key="key">
        <div class="row"><b>{{groupNames[key]}}</b>
          <button type="button" class="icon" :aria-label="'Добавить · '+groupNames[key]" @click="(d[key]??=[]).push({name:'',text:''})"><Plus/></button>
        </div>
        <div v-for="(a,i) in d[key]" :key="i" class="part">
          <div class="row">
            <input required maxlength="120" aria-label="Название действия или эффекта" placeholder="Название" v-model="a.name">
            <button type="button" class="icon" aria-label="Выше" :disabled="i===0" @click="move(d[key]!,i,-1)"><ArrowUp/></button>
            <button type="button" class="icon" aria-label="Ниже" :disabled="i===d[key]!.length-1" @click="move(d[key]!,i,1)"><ArrowDown/></button>
            <button type="button" class="icon" aria-label="Удалить действие" @click="d[key]!.splice(i,1)"><Trash2/></button>
          </div>
          <textarea aria-label="Текст действия или эффекта" rows="3" required maxlength="8000" v-model="a.text"/>
          <Mentions v-model="a.text" :disabled="busy"/>
        </div>
      </section>
      <section>
        <div class="row"><b>Свои поля</b>
          <button type="button" class="icon" aria-label="Добавить поле" :disabled="card.customFields.length>=30"
            @click="card.customFields.push({label:'',type:'TEXT',value:''})"><Plus/></button>
        </div>
        <div v-for="(f,i) in card.customFields" :key="i" class="part">
          <div class="row">
            <input aria-label="Подпись" required maxlength="60" placeholder="Подпись" v-model="f.label">
            <button type="button" class="icon" aria-label="Выше" :disabled="!i" @click="move(card.customFields,i,-1)"><ArrowUp/></button>
            <button type="button" class="icon" aria-label="Ниже" :disabled="i===card.customFields.length-1" @click="move(card.customFields,i,1)"><ArrowDown/></button>
            <button type="button" class="icon" aria-label="Удалить поле" @click="card.customFields.splice(i,1)"><Trash2/></button>
          </div>
          <div class="grid">
            <select aria-label="Тип поля" v-model="f.type" @change="switchType(f)"><option value="TEXT">Текст</option><option value="NUMBER">Число</option><option value="BOOLEAN">Флаг</option></select>
            <label v-if="f.type==='BOOLEAN'"><input type="checkbox" v-model="f.value"> Да</label>
            <input v-else-if="f.type==='NUMBER'" type="number" aria-label="Значение" step="any" v-model.number="f.value" required>
            <input v-else aria-label="Значение" maxlength="8000" v-model="f.value">
          </div>
        </div>
      </section>
    </fieldset>
    <div class="preview">
      <div>
        <div class="row"><b>Предпросмотр</b><button :disabled="busy||!!issue">Сохранить карточку</button></div>
        <p v-if="issue" class="alert">{{issue}}</p>
      </div>
      <CardPreview :card="card"/>
    </div>
  </form>
</template>

<style scoped>
.builder{display:grid;grid-template-columns:minmax(0,1.15fr) minmax(0,1fr);gap:24px;overflow:auto;align-items:start;overscroll-behavior:contain}
fieldset,.part,.grid,.preview{display:grid;gap:12px;min-width:0;margin:0;padding:0;border:none}
fieldset{padding:4px}
label{font-size:14px;font-weight:600;min-width:0}
input,textarea,select{font-weight:400;margin-top:4px}
.grid{grid-template-columns:repeat(2,minmax(0,1fr));align-items:center}
.scores{display:grid;grid-template-columns:repeat(6,minmax(0,1fr));text-align:center;gap:5px}
.scores input[type=number]{padding:8px 3px;text-align:center}
.preview{position:sticky;top:0;max-height:66vh;grid-template-rows:auto minmax(0,1fr)}
.preview article{overflow:auto}
section{border-top:1px solid var(--line);padding-top:10px}
.part{margin:10px 0}
.notice{background:#f5efda;padding:12px;border-radius:8px;margin:0}
@media(max-width:850px){.builder{display:block}.preview{position:static;margin-top:18px;max-height:none}.preview article{overflow:visible}}
@media(max-width:480px){.scores{grid-template-columns:repeat(3,1fr)}.grid{grid-template-columns:1fr}.row{gap:3px}.preview .row{flex-wrap:wrap}}
</style>
