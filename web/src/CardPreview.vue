<script setup lang="ts">
import { computed, inject } from 'vue'
import { type CardForm, kinds, statKeys, stats, modifier, labels, required, optional, groups, groupNames } from './cards'
import RuleText from './RuleText.vue'
import { browserKey } from './rules'
const props=defineProps<{card:CardForm}>()
const d=computed(()=>props.card.details)
const rules=inject(browserKey)!
</script>

<template>
  <article class="sheet">
    <div class="eyebrow">{{kinds[card.type]}}</div>
    <h2>{{card.name||'Без названия'}}</h2>
    <small v-if="card.tags.length">{{card.tags.map(t=>'#'+t).join(' ')}}</small>
    <p v-if="card.pdfDraft">Из PDF · заполните недостающие характеристики в редакторе.</p>
    <div class="numbers" v-if="!card.pdfDraft&&card.type==='MONSTER'">
      <b>КД {{d.ac}}</b><b>Хиты {{d.hp}}</b><b>Опасность {{d.cr}}</b>
    </div>
    <div class="abilities" v-if="d.stats">
      <div v-for="key in statKeys" :key="key"><b>{{stats[key]}}</b>
        <div>{{d.stats[key]}}</div><small>{{modifier(d.stats[key])}}</small>
      </div>
    </div>
    <template v-for="key in [...required[card.type],...optional[card.type]]" :key="key">
      <div v-if="d[key]"><b>{{labels[key]}}</b> {{d[key]}}</div>
    </template>
    <template v-if="!card.pdfDraft&&card.type==='ITEM'">
      <div v-if="d.weightLb!==undefined && d.weightLb!==''"><b>Вес</b> {{d.weightLb}} фунт.</div>
      <div>{{d.attunement?'Требует настройки':'Без настройки'}} {{d.attunementRequirement}}</div>
      <div v-if="d.charges"><b>Заряды</b> {{d.charges.max}} · {{d.charges.recovery}}</div>
      <p v-if="d.properties"><RuleText :text="d.properties"/></p>
    </template>
    <div v-if="!card.pdfDraft&&card.type==='SPELL'">{{d.level===0?'Заговор':'Уровень '+d.level}}{{d.concentration?' · Концентрация':''}}{{d.ritual?' · Ритуал':''}}</div>
    <p v-if="card.description"><RuleText :text="card.description"/></p>
    <template v-for="key in groups[card.type]" :key="key">
      <h3 v-if="d[key]?.length">{{groupNames[key]}}</h3>
      <p v-for="(a,i) in d[key]" :key="i"><b>{{a.name}}</b> <RuleText :text="a.text"/></p>
    </template>
    <div v-for="(f,i) in card.customFields" :key="i"><b>{{f.label}}</b> {{f.type==='BOOLEAN'?(f.value?'Да':'Нет'):f.value}}</div>
    <button type="button" v-if="card.origin" class="link" @click="rules(card.origin,undefined,true)">Открыть оригинал SRD · ред. {{card.origin.revision}}</button>
  </article>
</template>

<style scoped>
.sheet{line-height:1.6;overflow-wrap:anywhere;background:#f8f6e9;padding:22px;border-radius:10px;border-top:4px solid #b78a46}
h2,h3{padding:8px 0 12px} h3{border-bottom:1px solid #d7cfb8;margin-top:16px}
.numbers{display:flex;gap:14px;flex-wrap:wrap;margin:13px 0}
.abilities{display:grid;grid-template-columns:repeat(6,1fr);text-align:center;border-block:1px solid #d7cfb8;padding:10px 0;margin-bottom:15px}
.abilities b{font-size:12px}
@media(max-width:500px){.sheet{padding:14px}.abilities{grid-template-columns:repeat(3,1fr)}}
</style>
