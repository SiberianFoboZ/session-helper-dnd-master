<script setup lang="ts">
import {computed,ref,nextTick,onMounted,useId} from 'vue'
import {ArrowRight,Focus} from 'lucide-vue-next'

type Node={id:string,name:string,caption:string,links:{target:string,label:string}[]}
const props=defineProps<{nodes:Node[],initial?:string,action:string,editable?:boolean}>()
const emit=defineEmits<{open:[id:string],toggle:[source:string,target:string]}>()
const selected=ref(props.initial||props.nodes[0]?.id)
const target=ref('')
const viewport=ref<HTMLDivElement>()
const marker=useId()
const chosen=computed(()=>props.nodes.find(n=>n.id===selected.value)??props.nodes[0])
const available=computed(()=>props.nodes.filter(n=>n!==chosen.value&&!chosen.value.links.some(e=>e.target===n.id)))
const layout=computed(()=>{
  const byId=new Map(props.nodes.map(n=>[n.id,n]))
  const columns:number[]=[]
  const positions=new Map<string,{x:number,y:number}>()
  // Place each connected branch by distance from its first page. Cycles reuse a position.
  for(const root of props.nodes){
    if(positions.has(root.id))continue
    const queue=[{node:root,depth:0}]
    for(let i=0;i<queue.length;i++){
      const {node,depth}=queue[i]
      if(positions.has(node.id))continue
      const row=columns[depth]||0
      columns[depth]=row+1
      positions.set(node.id,{x:32+depth*240,y:38+row*112})
      for(const edge of node.links){
        const child=byId.get(edge.target)
        if(child&&!positions.has(child.id))queue.push({node:child,depth:depth+1})
      }
    }
  }
  const edges=props.nodes.flatMap(n=>n.links.map(link=>{
    const from=positions.get(n.id)!,to=positions.get(link.target)!
    const x=from.x+176,y=from.y+35,b=to.x,c=to.y+35
    const lane=Math.min(from.y,to.y)-16
    const d=b-x===64?'M'+x+' '+y+' C'+(x+32)+' '+y+' '+(b-32)+' '+c+' '+b+' '+c:
      'M'+x+' '+y+' h18 V'+lane+' H'+(b-18)+' V'+c+' H'+b
    return {d,key:n.id+link.target,active:selected.value===n.id||selected.value===link.target}
  })).sort((a,b)=>Number(a.active)-Number(b.active))
  return {positions,edges,width:columns.length*240,height:Math.max(1,...columns)*112+32}
})
function focus(id:string){
  selected.value=id
  target.value=''
  nextTick(()=>{
    const view=viewport.value,pos=layout.value.positions.get(id)
    if(view&&pos)view.scrollTo({left:pos.x+88-view.clientWidth/2,top:pos.y+35-view.clientHeight/2})
  })
}
function toggle(id:string){
  emit('toggle',chosen.value.id,id)
  focus(chosen.value.id)
}
onMounted(()=>{if(chosen.value)focus(chosen.value.id)})
</script>

<template>
<div v-if="chosen">
  <div class="selector">
    <select aria-label="Центр схемы" :value="chosen.id" @change="focus(($event.target as HTMLSelectElement).value)">
      <option v-for="n in nodes" :key="n.id" :value="n.id">{{n.name}} · {{n.caption}}</option>
    </select>
    <button type="button" class="secondary" aria-label="Показать выбранный узел" @click="focus(chosen.id)"><Focus/></button>
  </div>
  <div class="viewport" ref="viewport">
    <div class="board" :style="{width:layout.width+'px',height:layout.height+'px'}">
      <svg :width="layout.width" :height="layout.height" aria-hidden="true">
        <defs><marker :id="marker" markerWidth="6" markerHeight="6" refX="5" refY="3" orient="auto"><path d="M0 0 L6 3 L0 6Z" fill="#996827"/></marker></defs>
        <path v-for="edge in layout.edges" :key="edge.key" :d="edge.d" fill="none" :stroke="edge.active?'#b47a2a':'#a9b7aa'" :stroke-width="edge.active?2.5:1.5" :marker-end="'url(#'+marker+')'"/>
      </svg>
      <button v-for="n in nodes" :key="n.id" type="button" class="node" :aria-pressed="chosen.id===n.id"
        :title="n.name" :style="{left:layout.positions.get(n.id)!.x+'px',top:layout.positions.get(n.id)!.y+'px'}" @click="focus(n.id)">
        <small>{{n.caption}}</small><strong>{{n.name}}</strong>
      </button>
    </div>
  </div>
  <div class="selector"><h3 class="grow">{{chosen.name}}</h3><button type="button" @click="emit('open',chosen.id)">{{action}}</button></div>
  <div v-for="link in chosen.links" :key="link.target" class="selector">
    <button type="button" class="link" @click="focus(link.target)">{{link.label}} <ArrowRight/> {{nodes.find(n=>n.id===link.target)?.name}}</button>
    <button type="button" class="secondary" v-if="editable" @click="toggle(link.target)">Убрать переход</button>
  </div>
  <div v-for="n in nodes.filter(n=>n.links.some(l=>l.target===chosen.id))" :key="n.id">
    <button class="link" type="button" @click="focus(n.id)">{{n.name}} <ArrowRight/> {{n.links.find(l=>l.target===chosen.id)?.label}} → {{chosen.name}}</button>
  </div>
  <div v-if="editable&&available.length" class="selector">
    <select aria-label="Новый переход" v-model="target"><option value="">Выберите сцену</option><option v-for="n in available" :key="n.id" :value="n.id">{{n.name}}</option></select>
    <button type="button" class="secondary" :disabled="!target" @click="toggle(target)">Связать сцены</button>
  </div>
</div>
<p v-else>Добавьте объекты, чтобы увидеть их связи.</p>
</template>

<style scoped>
.viewport{overflow:auto;max-height:42dvh;overscroll-behavior:contain;background:radial-gradient(#d4d8cb 1px,transparent 1px) 0 0/18px 18px,#f5f5ed;border:1px solid var(--line);border-radius:12px}
.board{position:relative;margin:auto}
.node{position:absolute;width:176px;height:70px;display:block;text-align:left;background:var(--paper);border:1px solid #a7b7ac;color:var(--ink);padding:9px 12px;box-shadow:0 3px 6px #18373012}
.node:hover{border-color:var(--green)}
.node[aria-pressed=true]{background:var(--green);color:white}
.node small,.node strong{display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.node[aria-pressed=true] small{color:#ede2c3}
.selector{display:flex;gap:8px;align-items:center;flex-wrap:wrap;margin:12px 0}
.selector select{flex:1 1 150px;margin:0}
.link{margin:0;text-align:left}
</style>
