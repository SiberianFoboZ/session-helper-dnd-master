<script setup lang="ts">
import {computed,inject,ref,onMounted} from 'vue'
import {BookOpen,MapPin,Move,Trash2,X,Library} from 'lucide-vue-next'
import {get,type Picture,type Marker,type MarkerColor} from './api'
import {worldKey,type Entity} from './world'
import {browserKey,fragments,insertAtSelection} from './rules'
import {libraryKey} from './cards'
import RuleText from './RuleText.vue'
import Mentions from './Mentions.vue'
const categories={
  red:{name:'Враги',hex:'#bc2935'},
  green:{name:'Полезное',hex:'#147844'},
  blue:{name:'Пустая комната',hex:'#2461bd'},
  purple:{name:'Проверка навыка',hex:'#803abc'},
  orange:{name:'Добыча',hex:'#ec8616'}
} satisfies Record<MarkerColor,{name:string,hex:string}>
const category=(m:Marker)=>m.color?categories[m.color]:{name:'Без категории',hex:'#52636a'}
const plainNote=(m:Marker)=>fragments(m.note||'').map(part=>part.label).join('')
const props=defineProps<{picture:Picture,campaign:string,draft:boolean,locked:boolean}>()
const emit=defineEmits<{remove:[]}>()
const world=inject(worldKey)!
const rules=inject(browserKey)!
const library=inject(libraryKey)!
const objects=ref<Entity[]>([])
const selected=ref(-1)
const dialog=ref<HTMLDialogElement>()
const note=ref<HTMLTextAreaElement>()
const current=ref<Marker>()
const hovered=ref<Marker>()
const below=ref(false)
const mode=ref<'add'|'move'|''>('')
const unavailable=ref(false)
const src=computed(()=>'/api/v1/campaigns/'+props.campaign+'/images/'+props.picture.imageId)
onMounted(async()=>{
  if(!props.draft)return
  try{objects.value=(await get<{items:Entity[]}>('campaigns/'+props.campaign+'/objects')).items}
  catch{unavailable.value=true}
})
function showTip(event:Event,m:Marker){
  if(dialog.value?.open)return
  below.value=(event.currentTarget as HTMLElement).getBoundingClientRect().top<240
  hovered.value=m
}
function select(i:number,marker=props.picture.markers[i]){
  if(!marker)return
  hovered.value=undefined
  selected.value=i
  current.value={...marker,note:marker.note||''}
  mode.value=''
  dialog.value?.showModal()
}
function chooseMarker(event:Event){
  const list=event.target as HTMLSelectElement
  const index=Number(list.value)
  list.selectedIndex=0
  select(index)
}
function save(move=false){
  const m=current.value
  if(!props.draft||props.locked||!m?.label.trim())return
  const markers=props.picture.markers
  if(selected.value<0)selected.value=markers.length
  markers.splice(selected.value,1,{...m,label:m.label.trim()})
  dialog.value?.close()
  if(move)mode.value='move'
}
function deleteMarker(){
  if(!confirm('Удалить маркер «'+props.picture.markers[selected.value].label+'»?'))return
  props.picture.markers.splice(selected.value,1)
  dialog.value?.close()
}
function insert(card=false){
  const marker=current.value
  if(!marker||!note.value)return
  const insert=insertAtSelection(note.value,text=>{marker.note=text})
  if(card)library({insert})
  else rules(undefined,insert)
}
function place(event:MouseEvent){
  if(!props.draft||props.locked||!mode.value)return
  const b=(event.target as HTMLElement).getBoundingClientRect()
  const point={x:Math.max(0,Math.min(1,(event.clientX-b.left)/b.width)),y:Math.max(0,Math.min(1,(event.clientY-b.top)/b.height))}
  if(mode.value==='move') Object.assign(props.picture.markers[selected.value],point)
  else {
    const markers=props.picture.markers
    if(markers.length>=100)return
    select(-1,{...point,label:'Метка '+(markers.length+1),note:'',objectId:null,color:'blue'})
  }
  mode.value=''
}
function markerStyle(m:Marker){
  return {left:m.x*100+'%',top:m.y*100+'%',backgroundColor:category(m).hex,color:m.color==='orange'?'#291603':'white'}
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
      <button v-for="(m,i) in picture.markers" :key="i" class="marker" type="button" aria-haspopup="dialog"
        :aria-label="'Маркер '+(i+1)+' · '+m.label" :aria-description="category(m).name+' · '+plainNote(m)"
        :style="markerStyle(m)" @click="select(i)" @mouseenter="showTip($event,m)" @focus="showTip($event,m)"
        @mouseleave="hovered=undefined" @blur="hovered=undefined" @keydown.esc="hovered=undefined">{{i+1}}</button>
      <div v-if="hovered" role="tooltip" class="tip" :class="{below}"
        :style="{'--x':hovered.x*100+'%',top:hovered.y*100+'%'}">
        <small><i :style="{background:category(hovered).hex}"/>{{category(hovered).name}}</small>
        <strong>{{hovered.label}}</strong>
        <span v-if="hovered.note">{{plainNote(hovered)}}</span>
      </div>
    </div>
    <div class="legend" v-if="picture.markers.length">
      <span v-for="(c,key) in categories" :key="key"><i :style="{background:c.hex}"/>{{c.name}}</span>
    </div>
    <div class="tools">
      <button v-if="draft" type="button" class="secondary" :disabled="locked||picture.markers.length>=100" @click="mode=mode?'':'add'"><MapPin/>{{mode?'Отменить размещение':'Поставить маркер'}}</button>
      <select v-if="picture.markers.length" aria-label="Маркеры карты" @change="chooseMarker">
        <option :value="-1">Маркеры карты</option>
        <option v-for="(m,i) in picture.markers" :value="i" :key="i">{{i+1}} · {{m.label}} · {{category(m).name}}</option>
      </select>
    </div>
    <small v-if="mode">Нажмите на точку на карте.</small>
    <dialog ref="dialog" aria-label="Маркер карты" @close="current=undefined;hovered=undefined">
      <div class="point" v-if="current">
        <div class="row">
          <strong><i :style="{background:category(current).hex}"/>{{category(current).name}}</strong>
          <button type="button" class="icon" aria-label="Закрыть маркер" @click="dialog?.close()"><X/></button>
        </div>
        <template v-if="draft">
          <label>Название маркера<input v-model="current.label" maxlength="120" :disabled="locked" autofocus/></label>
          <div class="tools" role="group" aria-label="Цвет маркера">
            <button v-for="(c,key) in categories" :key="key" type="button" class="secondary choice"
              :aria-pressed="current.color===key" :disabled="locked" @click="current.color=key"><i :style="{background:c.hex}"/>{{c.name}}</button>
          </div>
          <label>Описание маркера<textarea ref="note" rows="4" v-model="current.note" maxlength="2000" placeholder="Что находится здесь?" :disabled="locked"/></label>
          <div class="tools">
            <button type="button" class="link" :disabled="locked" @click="insert()"><BookOpen/>Ссылка на правило</button>
            <button type="button" class="link" :disabled="locked" @click="insert(true)"><Library/>Ссылка на карточку</button>
          </div>
          <Mentions v-model="current.note" :max="2000" :disabled="locked"/>
          <p v-if="current.note.includes('](')"><RuleText :text="current.note"/></p>
          <small v-if="unavailable">Не удалось загрузить объекты кампании</small>
          <select v-else aria-label="Объект маркера" v-model="current.objectId" :disabled="locked">
            <option :value="null">Без привязки</option>
            <option v-for="o in objects" :key="o.id" :value="o.id">{{o.name}}</option>
          </select>
        </template>
        <template v-else><h2>{{current.label}}</h2><p v-if="current.note"><RuleText :text="current.note"/></p></template>
        <button v-if="current.objectId" class="link" @click="world({id:current.objectId})">Открыть объект кампании</button>
        <div class="tools" v-if="draft">
          <button type="button" :disabled="locked||!current.label.trim()" @click="save()">Сохранить маркер</button>
          <button type="button" class="link" :disabled="locked||!current.label.trim()" @click="save(true)"><Move/>Переместить</button>
          <button v-if="selected>=0" type="button" class="icon" aria-label="Удалить маркер" :disabled="locked" @click="deleteMarker"><Trash2/></button>
        </div>
      </div>
    </dialog>
  </figure>
</template>
<style scoped>
figure{margin:20px 0;padding:12px;border:1px solid var(--line);border-radius:12px}
figcaption{font-weight:600}
.map{position:relative;margin:18px 4px}
img{display:block;width:100%;border-radius:6px}
.aim{cursor:crosshair}
.marker{position:absolute;transform:translate(-50%,-50%);border-radius:50%;width:29px;height:29px;padding:0;border:2px solid white;box-shadow:0 2px 6px #14272299;font-size:13px}
.marker:hover,.marker:focus-visible{outline:3px solid #f0c975;z-index:2}
.tip{position:absolute;z-index:3;pointer-events:none;background:#142d2bf5;color:white;border-radius:10px;box-shadow:0 4px 16px #10202145;padding:12px 15px;font-size:14px;transform:translate(-50%,calc(-100% - 20px));max-height:min(212px,42vh);overflow:hidden}
.tip.below{transform:translate(-50%,20px)}
.tip{--half:min(155px,50%);width:min(310px,100%);left:clamp(var(--half),var(--x),calc(100% - var(--half)))}
.tip small{color:#f4ead1;display:block}
.tip strong,.tip span{display:block;white-space:pre-wrap}
.tip span{display:-webkit-box;-webkit-line-clamp:6;-webkit-box-orient:vertical;overflow:hidden}
.legend{display:flex;flex-wrap:wrap;gap:4px 12px;font-size:13px;margin-bottom:12px}
i{display:inline-block;width:12px;height:12px;border-radius:50%;vertical-align:middle;box-shadow:0 0 0 1px #ffffff90;flex:none}
strong i,small i,.legend i{margin-right:7px}
dialog{width:min(590px,94vw);max-height:90dvh;padding:clamp(16px,3vw,26px)}
.choice{padding:6px 9px;font-size:14px}
.choice[aria-pressed=true]{box-shadow:inset 0 0 0 2px var(--green);background:#e6efe8}
.point p{white-space:pre-wrap;margin:0}
.point textarea{display:block;margin-top:6px}
.tools{display:flex;gap:8px;flex-wrap:wrap;align-items:center}
.tools select{flex:1 1 140px}
.point{margin-top:10px;display:grid;grid-template-columns:minmax(0,1fr);gap:8px}
.link{margin:0}
</style>
