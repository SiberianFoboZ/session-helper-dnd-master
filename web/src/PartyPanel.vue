<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ChevronLeft, ChevronRight, Dices, Plus, Swords, Trash2, X } from 'lucide-vue-next'
import { get, write, type Enemy } from './api'
import MonsterSearch from './MonsterSearch.vue'
import RuleText from './RuleText.vue'
import HeroSheet from './HeroSheet.vue'
import { advance, changeHealth, copy, hero, ordered, roll, signed, stats, type Hero, type Party, type Turn } from './party'

const props=defineProps<{campaign:string,session?:string}>()
const path='campaigns/'+props.campaign+'/party'
const party=ref<Party>()
const fight=computed(()=>party.value?.battle)
const dialog=ref<HTMLDialogElement>()
const editing=ref<Hero>()
const setup=ref<Turn[]>()
const busy=ref(false)
const error=ref('')
const expanded=ref(true)
const amounts=ref<Record<string,number>>({})
const current=computed(()=>fight.value?.rows.find(r=>r.id===fight.value?.current))
const unit=(row:Turn)=>stats(party.value!,row)
const member=(id:string)=>party.value?.heroes.find(h=>h.id===id)
const available=computed(()=>party.value?.heroes.filter(h=>!setup.value?.some(r=>r.id===h.id)))
const message=(ex:unknown)=>ex instanceof Error?ex.message:'Проверьте подключение'
async function load(){
  if(busy.value)return
  busy.value=true
  error.value=''
  try {party.value=await get<Party>(path)}
  catch(ex){error.value=message(ex)}
  finally {busy.value=false}
}
watch(()=>props.session,id=>{if(id)void load()},{immediate:true})
async function commit(change:(next:Party)=>void){
  if(!party.value||busy.value)return false
  const next=copy(party.value)
  change(next)
  busy.value=true
  error.value=''
  try {
    const result=await write<{version:number}>(path,next,next.version,'PUT')
    party.value={...next,version:result.version}
    return true
  } catch(ex){error.value=message(ex);return false}
  finally {busy.value=false}
}
function open(){
  editing.value=undefined
  setup.value=undefined
  dialog.value?.showModal()
  void load()
}
const canStart=computed(()=>!!props.session && !!party.value && !busy.value && !fight.value)
const tracker=ref<HTMLElement>()
defineExpose({open,canStart,launch})
function reset(){
  editing.value=undefined
  setup.value=undefined
  error.value=''
  void load()
}
async function saveHero(){
  const h=copy(editing.value!)
  h.name=h.name.trim()
  if(await commit(p=>{
    const i=p.heroes.findIndex(item=>item.id===h.id)
    if(i<0)p.heroes.push(h)
    else p.heroes[i]=h
  })) editing.value=undefined
}
function remove(h:Hero){
  if(confirm('Удалить персонажа «'+h.name+'» из кампании?'))
    void commit(p=>{p.heroes=p.heroes.filter(item=>item.id!==h.id)})
}
function participant(h:Hero):Turn{
  return {id:h.id,initiative:roll(h.bonus),condition:''}
}
function opponents(e:Enemy):Turn[]{
  return Array.from({length:e.count},(_,i)=>({
    id:crypto.randomUUID(),name:e.count>1?e.name+' '+(i+1):e.name,
    initiative:roll(e.bonus),bonus:e.bonus,source:e.source,condition:'',
    hp:e.hp,maxHp:e.hp,ac:e.ac,temp:0
  }))
}
async function launch(enemies:Enemy[]){
  if(!canStart.value || !enemies.length)return
  const rows=ordered([...party.value!.heroes.map(participant),...enemies.flatMap(opponents)])
  if(await commit(p=>{p.battle={session:props.session!,round:1,current:rows[0].id,rows}})){
    expanded.value=true
    amounts.value={}
  }
  tracker.value?.scrollIntoView({block:'start'})
}
function prepare(){
  setup.value=fight.value?copy(fight.value.rows):party.value!.heroes.map(participant)
  editing.value=undefined
  dialog.value?.showModal()
}
function addEnemy(){
  setup.value!.push({id:crypto.randomUUID(),name:'',initiative:roll(0),hp:10,maxHp:10,temp:0,ac:10,condition:''})
}
async function start(){
  const rows=ordered(copy(setup.value!))
  for(const row of rows){
    if(!member(row.id)){
      row.name=row.name!.trim()
      if(!fight.value?.rows.some(r=>r.id===row.id))row.hp=row.maxHp
    }
  }
  const old=fight.value
  const current=old && rows.some(r=>r.id===old.current)?old.current:rows[0].id
  if(await commit(p=>{p.battle={session:props.session!,rows,current,round:old?.round??1}})){
    expanded.value=true
    dialog.value?.close()
  }
}
function end(){
  if(confirm('Завершить бой? Хиты персонажей сохранятся, очередь и противники будут удалены.'))
    void commit(p=>{p.battle=null})
}
function validAmount(row:Turn){
  const amount=amounts.value[row.id]??1
  return Number.isInteger(amount)&&amount>0&&amount<=9999
}
function heal(row:Turn,sign:number){
  const amount=amounts.value[row.id]??1
  if(validAmount(row))
    void commit(p=>changeHealth(stats(p,p.battle!.rows.find(r=>r.id===row.id)!),sign*amount))
}
</script>

<template>
  <section v-if="session" ref="tracker" class="tracker" aria-label="Инициатива">
    <div class="row">
      <template v-if="fight && current">
        <button class="secondary" :aria-expanded="expanded" @click="expanded=!expanded"><Swords/>Раунд {{fight.round}} · {{expanded?'Свернуть':'Развернуть'}}</button>
        <strong aria-live="polite">Ходит {{unit(current).name}}</strong>
        <button class="secondary" :disabled="busy||(fight.round===1&&current===fight.rows[0])" aria-label="Предыдущий ход" @click="commit(p=>advance(p.battle!,-1))"><ChevronLeft/></button>
        <button :disabled="busy" @click="commit(p=>advance(p.battle!,1))">Следующий ход<ChevronRight/></button>
      </template>
      <button v-else class="secondary" :disabled="busy||!party" @click="prepare"><Swords/>Инициатива</button>
    </div>
    <template v-if="fight && expanded">
      <div v-for="row in fight.rows" :key="row.id" class="turn" :class="{now:row.id===fight.current}" :aria-current="row.id===fight.current?'step':undefined">
        <b>{{row.initiative}}</b>
        <div><strong>{{unit(row).name}}</strong><small><RuleText v-if="row.source" :text="row.source"/><template v-else>{{member(row.id)?.player || (member(row.id)?'Персонаж':'Противник')}}</template> {{row.condition}}</small></div>
        <div>КБ {{unit(row).ac}}</div>
        <strong :class="{down:!unit(row).hp}">{{unit(row).hp}} / {{unit(row).maxHp}} ХП {{unit(row).temp?' + '+unit(row).temp:''}}</strong>
        <div class="row health">
          <input type="number" min="1" max="9999" :aria-label="'Количество для '+unit(row).name" :value="amounts[row.id]??1" @input="amounts[row.id]=($event.target as HTMLInputElement).valueAsNumber">
          <button class="secondary down" :disabled="busy||!validAmount(row)" @click="heal(row,-1)">Урон</button>
          <button class="secondary" :disabled="busy||!validAmount(row)" @click="heal(row,1)">Лечение</button>
        </div>
      </div>
      <div class="row"><button class="secondary" :disabled="busy" @click="prepare">Изменить состав и состояния</button>
        <button class="secondary" :disabled="busy" @click="end">Завершить бой</button></div>
    </template>
  </section>
  <div v-if="error&&!dialog?.open" class="alert">{{error}} <button @click="load">Перечитать группу</button></div>

  <dialog ref="dialog" aria-label="Группа кампании" @cancel="busy && $event.preventDefault()" @close="setup=undefined;editing=undefined;error=''">
    <div v-if="error" class="alert">{{error}} <button @click="reset">Сбросить и перечитать</button></div>
    <HeroSheet v-if="editing" :sheet="editing" :busy="busy" @cancel="editing=undefined" @save="saveHero"/>
    <form v-else-if="setup" @submit.prevent="start">
      <div class="row"><h2>Инициатива</h2><button type="button" class="icon" aria-label="Закрыть" :disabled="busy" @click="dialog?.close()"><X/></button></div>
      <small>Введите итоговую инициативу или бросьте d20. Бонусы персонажей учитываются при броске. При равенстве первым ходит тот, кто выше в списке.</small>
      <small v-if="!setup.length">Добавьте противника или выберите персонажей. Новые листы можно создать в разделе «Персонажи».</small>
      <fieldset :disabled="busy">
        <MonsterSearch @add="setup.push(...opponents($event))"/>
        <div v-for="(r,i) in setup" :key="r.id" class="combatant">
          <strong v-if="member(r.id)">{{unit(r).name}} <small>Бонус {{signed(member(r.id)!.bonus)}}</small></strong>
          <label v-else>Противник<input v-model="r.name" required maxlength="120" pattern=".*\S.*"></label>
          <label>Инициатива<input v-model.number="r.initiative" type="number" required min="-99" max="999"></label>
          <button class="secondary" type="button" aria-label="Бросить d20" @click="r.initiative=roll(member(r.id)?.bonus??r.bonus??0)"><Dices/></button>
          <template v-if="!member(r.id)">
            <label>КБ<input v-model.number="r.ac" type="number" required min="0" max="99"></label>
            <label v-if="fight?.rows.some(old=>old.id===r.id)">Хиты<input v-model.number="r.hp" type="number" required min="0" :max="r.maxHp"></label>
            <label v-else>Хиты<input v-model.number="r.maxHp" type="number" required min="1" max="9999"></label>
          </template>
          <label>Состояние<input v-model="r.condition" maxlength="120" placeholder="Напр. испуган"></label>
          <button type="button" class="icon" aria-label="Убрать из боя" @click="setup.splice(i,1)"><X/></button>
        </div>
        <div class="row">
          <button type="button" class="secondary" @click="addEnemy"><Plus/>Противник</button>
          <button v-for="h in available" :key="h.id" type="button" class="secondary" @click="setup.push(participant(h))"><Plus/>{{h.name}}</button>
        </div>
      </fieldset>
      <small v-if="setup.length>100">В очереди может быть до 100 участников. Уберите лишних перед сохранением.</small>
      <button :disabled="busy||!setup.length||setup.length>100">{{fight?'Сохранить очередь':'Начать бой'}}</button>
    </form>
    <template v-else>
      <div class="row"><h2>Персонажи кампании</h2><button class="icon" aria-label="Закрыть персонажей" :disabled="busy" @click="dialog?.close()"><X/></button></div>
      <p v-if="!party?.heroes.length">Создайте листы персонажей, чтобы добавить группу в бой одним действием.</p>
      <div v-for="h in party?.heroes" :key="h.id" class="row party-member">
        <div><strong>{{h.name}}</strong> · {{h.player}}<small>{{h.ancestry}} {{h.role}} · Ур. {{h.level}}</small></div>
        <div>КБ {{h.ac}} · {{h.hp}} / {{h.maxHp}} ХП<small>Инициатива {{signed(h.bonus)}} · Восприятие {{h.passive}}</small></div>
        <button class="secondary" :disabled="busy" @click="editing=copy(h)">Открыть лист</button>
        <button class="icon" aria-label="Удалить персонажа" :disabled="busy||fight?.rows.some(r=>r.id===h.id)" @click="remove(h)"><Trash2/></button>
      </div>
      <button :disabled="busy||!party||party.heroes.length>=50" @click="editing=hero()"><Plus/>Добавить персонажа</button>
    </template>
  </dialog>
</template>

<style scoped>
dialog{width:min(900px,96vw);max-height:90dvh}
.tracker{margin:-12px 0 18px}
.row,.combatant{flex-wrap:wrap;gap:8px;justify-content:flex-start}
.row>strong,.party-member>div:first-child,h2{flex:1}
.party-member,.combatant,.turn{border-top:1px solid var(--line);padding:12px 8px}
.party-member{margin:8px 0}
small{display:block}
.tracker button,.combatant button{padding:7px 12px}
.turn{display:grid;align-items:center;grid-template-columns:48px minmax(110px,1fr) 84px minmax(140px,auto) 270px;gap:12px;margin:6px 0;background:var(--paper);border-radius:8px;border-left:4px solid transparent}
.turn b{text-align:center;font: bold 22px var(--serif)}
.now{border-left-color:var(--gold);background:#f8edd6}
.down{color:#9f382e}
.health input{width:84px;padding:6px}
fieldset{border:none;padding:0;min-width:0;margin:0}
.combatant{display:flex;align-items:end;gap:8px;font-size:14px;margin-bottom:10px}
.combatant label,.combatant strong{flex:1 1 118px}
.combatant label:has(input[type=number]){flex:0 1 92px}
.combatant input{padding:8px}
.alert{position:sticky;top:0;z-index:1}
@media(max-width:820px){
  dialog{padding:16px}
  .turn{grid-template-columns:32px 1fr auto}
  .health{grid-column:1/-1}
  .turn>strong{grid-column:2/-1}
}
</style>
