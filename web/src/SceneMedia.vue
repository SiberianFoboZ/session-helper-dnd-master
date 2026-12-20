<script setup lang="ts">
import {computed,inject,ref,onMounted} from 'vue'
import {MapPin,Move,Trash2} from 'lucide-vue-next'
import {get,type Picture,type Marker} from './api'
import {worldKey,type Entity} from './world'
import RuleText from './RuleText.vue'
const props=defineProps<{picture:Picture,campaign:string,draft:boolean,locked:boolean}>()
const emit=defineEmits<{remove:[]}>()
const world=inject(worldKey)!
const objects=ref<Entity[]>([])
const selected=ref(-1)
const current=computed(()=>props.picture.markers[selected.value])
const mode=ref<'add'|'move'|''>('')
const unavailable=ref(false)
const src=computed(()=>'/api/v1/campaigns/'+props.campaign+'/images/'+props.picture.imageId)
onMounted(async()=>{
  if(!props.draft)return
  try{objects.value=(await get<{items:Entity[]}>('campaigns/'+props.campaign+'/objects')).items}
  catch{unavailable.value=true}
})
function select(i:number){
  selected.value=i
  mode.value=''
}
function place(event:MouseEvent){
  if(!props.draft||props.locked||!mode.value)return
  const b=(event.target as HTMLElement).getBoundingClientRect()
  const point={x:Math.max(0,Math.min(1,(event.clientX-b.left)/b.width)),y:Math.max(0,Math.min(1,(event.clientY-b.top)/b.height))}
  if(mode.value==='move'&&current.value) Object.assign(current.value,point)
  else {
    const markers=props.picture.markers
    if(markers.length>=100)return
    markers.push({...point,label:'Метка '+(markers.length+1),note:'',objectId:null})
    selected.value=markers.length-1
  }
  mode.value=''
}
function markerStyle(m:Marker){
  return {left:m.x*100+'%',top:m.y*100+'%'}
}
function remove(){
  if(confirm('Убрать изображение и его маркеры со страницы?'))emit('remove')
}
</script>
<template>
  <figure>
    <div class="row" v-if="draft">
      <input aria-label="Название изображения" v-model="picture.title" maxlength="120" :disabled="locked"/>
      <button type="button" class="icon" aria-label="Убрать изображение" :disabled="locked" @click="remove"><Trash2/></button>
    </div>
    <figcaption v-else>{{picture.title}}</figcaption>
    <div class="map">
      <img :src="src" :alt="picture.title" draggable="false" :class="{aim:mode}" @click="place"/>
      <button v-for="(m,i) in picture.markers" :key="i" class="marker" :aria-pressed="i===selected" :title="m.label"
        :aria-label="'Маркер '+(i+1)+' · '+m.label" :style="markerStyle(m)" @click="select(i)">{{i+1}}</button>
    </div>
    <div class="tools">
      <button v-if="draft" type="button" class="secondary" :disabled="locked||picture.markers.length>=100" @click="mode=mode?'':'add'"><MapPin/>{{mode?'Отменить размещение':'Поставить маркер'}}</button>
      <select v-if="picture.markers.length" aria-label="Маркеры карты" :value="selected" @change="select(Number(($event.target as HTMLSelectElement).value))">
        <option :value="-1">Маркеры карты</option>
        <option v-for="(m,i) in picture.markers" :value="i" :key="i">{{i+1}} · {{m.label}}</option>
      </select>
    </div>
    <small v-if="mode">Нажмите на точку на карте.</small>
    <div class="point" v-if="current&&!mode">
      <template v-if="draft">
        <input aria-label="Название маркера" v-model="current.label" maxlength="120" :disabled="locked"/>
        <textarea aria-label="Описание маркера" v-model="current.note" maxlength="2000" placeholder="Что находится здесь?" :disabled="locked"/>
        <small v-if="unavailable">Не удалось загрузить объекты кампании</small>
        <select v-else aria-label="Объект маркера" v-model="current.objectId" :disabled="locked">
          <option :value="null">Без привязки</option>
          <option v-for="o in objects" :key="o.id" :value="o.id">{{o.name}}</option>
        </select>
        <div class="tools">
          <button type="button" class="link" :disabled="locked" @click="mode='move'"><Move/>Переместить</button>
          <button type="button" class="link" :disabled="locked" @click="picture.markers.splice(selected,1);select(-1)">Удалить маркер</button>
        </div>
      </template>
      <template v-else><b>{{current.label}}</b><p><RuleText :text="current.note"/></p></template>
      <button v-if="current.objectId" class="link" @click="world({id:current.objectId})">Открыть объект кампании</button>
    </div>
  </figure>
</template>
<style scoped>
figure{margin:20px 0;padding:12px;border:1px solid var(--line);border-radius:12px}
figcaption{font-weight:600}
.map{position:relative;margin:18px 4px}
img{display:block;width:100%;border-radius:6px}
.aim{cursor:crosshair}
.marker{position:absolute;transform:translate(-50%,-50%);border-radius:50%;width:29px;height:29px;padding:0;border:2px solid white;box-shadow:0 2px 6px #14272299;font-size:13px}
.marker[aria-pressed=true]{background:#9e501a;outline:3px solid #f0c975}
.tools{display:flex;gap:8px;flex-wrap:wrap;align-items:center}
.tools select{flex:1 1 140px}
.point{margin-top:10px;display:grid;grid-template-columns:minmax(0,1fr);gap:8px}
.link{margin:0}
</style>
