<script setup lang="ts">
import {h,type VNode} from 'vue'
import MarkdownIt from 'markdown-it'
import RuleText from './RuleText.vue'
import {tokens} from './rules'
const props=defineProps<{text:string}>()
const md=new MarkdownIt('zero').enable(['heading','list','blockquote','emphasis','newline'])
const internal=new RegExp(tokens.source,'y')
md.inline.ruler.before('text','internal',(state,silent)=>{
  if(state.src[state.pos]!=='[')return false
  internal.lastIndex=state.pos
  const match=internal.exec(state.src)
  if(!match)return false
  if(!silent)state.push('internal','',0).content=match[0]
  state.pos=internal.lastIndex
  return true
})

// Render an allowlist of tokens as Vue nodes. No HTML, external images or remote links.
const tags:Record<string,string>={
  paragraph_open:'p',heading_open:'h3',bullet_list_open:'ul',ordered_list_open:'ol',
  list_item_open:'li',blockquote_open:'blockquote',strong_open:'strong',em_open:'em'
}
type Token=ReturnType<typeof md.parse>[number]
function render(tokens:Token[]){
  const root:VNode[]=[]
  const stack=[root]
  for(const t of tokens){
    const parent=stack[stack.length-1]
    if(t.hidden)continue
    if(t.type==='inline')parent.push(...render(t.children||[]))
    else if(t.type==='internal')parent.push(h(RuleText,{text:t.content}))
    else if(t.type==='text'&&t.content)parent.push(h('span',t.content))
    else if(t.type.endsWith('break'))parent.push(h('br'))
    else if(t.nesting>0&&tags[t.type]){
      const children:VNode[]=[]
      parent.push(h(tags[t.type],t.type==='ordered_list_open'?{start:t.attrGet('start')||1}:null,children))
      stack.push(children)
    }else if(t.nesting<0&&stack.length>1)stack.pop()
  }
  return root
}
const Content=()=>render(md.parse(props.text,{}))
</script>

<template><div class="formatted"><Content/></div></template>
<style scoped>
.formatted{margin:14px 0;overflow-wrap:anywhere}
.formatted :deep(p),.formatted :deep(h3){margin:8px 0}
.formatted :deep(blockquote){border-left:3px solid var(--gold);padding-left:12px;color:var(--muted);margin:10px 0}
.formatted :deep(ul),.formatted :deep(ol){padding-left:24px}
</style>
