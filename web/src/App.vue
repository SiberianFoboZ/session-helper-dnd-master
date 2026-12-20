<script setup lang="ts">
import { computed, onMounted, provide, ref } from 'vue'
import { LogOut } from 'lucide-vue-next'
defineProps<{login:string,local:boolean}>()
defineEmits(['logout'])
import Models from './Models.vue'
import BookSearch from './BookSearch.vue'
import BookImport from './BookImport.vue'
const pdf=ref<InstanceType<typeof BookImport>>()
import Transfer from './Transfer.vue'
import Quests from './Quests.vue'
import PartyPanel from './PartyPanel.vue'
const party=ref<InstanceType<typeof PartyPanel>>()
import { Users } from 'lucide-vue-next'
const quests=ref<InstanceType<typeof Quests>>()
import World from './World.vue'
import {worldKey,type Template} from './world'
import Rules from './Rules.vue'
import Cards from './Cards.vue'
import {libraryKey} from './cards'
import { browserKey } from './rules'
import { Dices, Plus, BookOpen, History, ArrowRight, ScrollText, Compass, ChevronRight, LibraryBig, X, Search } from 'lucide-vue-next'
import { get, write, type Campaign, type Session } from './api'
import Workspace from './Workspace.vue'
import Timeline from './Timeline.vue'

const campaigns = ref<Campaign[]>([])
const rules=ref<InstanceType<typeof Rules>>()
const cards=ref<InstanceType<typeof Cards>>()
provide(libraryKey,opts=>cards.value?.open(opts))
provide(browserKey,(rule,insert,viewOnly)=>rules.value?.open(rule,insert,viewOnly))
const games = ref<Session[]>([])
const campaign = ref('')
const world=ref<InstanceType<typeof World>>()
provide(worldKey,opts=>world.value?.open(opts))
const basis=ref('')
const templates=ref<Template[]>([])
const sources=computed(()=>games.value.filter(s=>s.campaignId===campaign.value))
const selected = ref('')
const history = ref(false)
const loading = ref(true)
const modal = ref<'campaign'|'session'>('campaign')
const dialog = ref<HTMLDialogElement>()
const title = ref('')
const busy = ref(false)
const error = ref('')
const query = ref('')
const active = computed(()=>games.value.find(s=>s.status==='ACTIVE'))
const current = computed(()=>campaigns.value.find(c=>c.id===campaign.value))
const visible = computed(()=>games.value.filter(s=>
  s.status!=='FINISHED' && s.campaignId===campaign.value
  && s.title.toLowerCase().includes(query.value.toLowerCase())))
const labels = {ACTIVE:'Идёт игра',FINISHED:'Завершена',DRAFT:'Черновик'}

async function reload() {
  const [c,g] = await Promise.all([get<{items:Campaign[]}>('campaigns'),get<{items:Session[]}>('sessions')])
  campaigns.value=c.items
  games.value=g.items
  if (!current.value) campaign.value=c.items[0]?.id || ''
}
async function imported(id:string){
  await init()
  location.hash=id
}
function navigate() {
  const route = location.hash.slice(1)
  const session = games.value.find(s=>s.id===route)
  history.value=route==='history' || session?.status==='FINISHED'
  selected.value=session?.id || ''
  campaign.value=session?.campaignId || campaigns.value.find(c=>c.id===route)?.id || campaign.value
  query.value=''
}
async function openHistory(id:string) {
  // A game may have finished in another tab since the session list was fetched.
  if (!games.value.some(g=>g.id===id && g.status==='FINISHED')) {
    try {await reload()}
    catch {error.value='Не удалось загрузить журнал. Обновите список.';return}
  }
  location.hash=id
}
async function init() {
  loading.value=true
  error.value=''
  try { await reload(); navigate() }
  catch { error.value='Сервер пока недоступен. Проверьте запуск Docker.' }
  finally { loading.value=false }
}
onMounted(()=>{
  window.addEventListener('hashchange',()=>{
    const id=location.hash.slice(1)
    if(id && id!=='history' && !games.value.some(g=>g.id===id) && !campaigns.value.some(c=>c.id===id)){
      // A link may lead to a game created in another tab.
      void init()
    } else navigate()
  })
  init()
})
function show(kind:'campaign'|'session') {
  title.value=''
  error.value=''
  basis.value=''
  templates.value=[]
  if(kind==='session'){
    const id=campaign.value
    get<{items:Template[]}>('campaigns/'+id+'/templates').then(data=>{
      if(campaign.value===id)templates.value=data.items
    }).catch(()=>error.value='Не удалось загрузить шаблоны')
  }
  modal.value=kind
  dialog.value?.showModal()
}
async function create() {
  if (busy.value || !title.value.trim()) return
  busy.value=true
  error.value=''
  try {
    const res = modal.value==='campaign'
      ? await write('campaigns',{name:title.value.trim()})
      : basis.value ? await write('campaigns/'+campaign.value+'/drafts',{
          title:title.value.trim(),[basis.value.startsWith('s:')?'sessionId':'templateId']:basis.value.slice(2)
        })
      : await write('sessions',{campaignId:campaign.value,title:title.value.trim()})
    dialog.value?.close()
    await reload()
    location.hash=res.id
  } catch(e) {error.value=(e as Error).message}
  finally { busy.value=false }
}
</script>

<template>
  <aside>
    <a class="brand" href="#"><Dices :size="34"/>За ширмой</a>
    <nav>
      <a :href="'#'+campaign" :class="{chosen:!history}"><BookOpen/>Мои сессии</a>
      <a href="#history" :class="{chosen:history}"><History/>История</a>
    </nav>
    <button class="browse" @click="rules?.open()"><LibraryBig/>Справочник SRD</button>
    <button class="browse" @click="cards?.open()"><ScrollText/>Мои карточки</button>
    <div class="row side-title"><span class="eyebrow">Кампании</span>
      <button class="icon" aria-label="Новая кампания" @click="show('campaign')"><Plus/></button>
    </div>
    <nav class="campaign-list">
      <a v-for="c in campaigns" :key="c.id" :href="'#'+c.id" :class="{current:campaign===c.id&&!history}">
        <Compass/>{{c.name}}
      </a>
      <small v-if="!campaigns.length">Здесь появятся ваши кампании</small>
    </nav>
    <a v-if="active && selected!==active.id" class="resume" :href="'#'+active.id">
      <small>● Идёт игра</small>{{active.title}}<span>Продолжить <ArrowRight/></span>
    </a>
    <Models/>
    <small v-if="local" class="browse">Локально · {{login}}</small>
    <button v-else class="browse" @click="$emit('logout')"><LogOut/>Выйти · {{login}}</button>
  </aside>
  <Quests v-if="campaign" ref="quests" :key="'quests-'+campaign+selected" :campaign="campaign" :session="games.find(g=>g.id===selected)"/>
  <World v-if="campaign" :key="campaign" ref="world" :campaign="campaign" :name="current?.name"/>
  <BookImport ref="pdf" @imported="imported"/>
  <Rules ref="rules" :session="selected"/>
  <Cards ref="cards" :session="selected"/>
  <main>
    <div class="row crumbs"><LibraryBig/> Библиотека <ChevronRight/>
      <a :href="history?'#history':'#'+campaign">{{history?'История':current?.name || 'Мои сессии'}}</a>
      <button v-if="!selected&&!history&&!loading" class="secondary" @click="pdf?.open()">Импорт PDF</button>
      <BookSearch v-if="!selected&&!history&&!loading"/>
      <Transfer v-if="!selected&&!history&&!loading" :campaign="current" @imported="imported"/>
      <button v-if="current&&(!history||selected)" class="secondary world-button" @click="world?.open()"><Compass/>Мир кампании</button>
      <button v-if="current&&(!history||selected)" class="secondary" @click="quests?.open()"><ScrollText/>Сюжетные линии</button>
      <button v-if="current&&!history" class="secondary" @click="party?.open()"><Users/>Персонажи</button>
    </div>
    <PartyPanel v-if="current&&!history" ref="party" :key="campaign+selected" :campaign="campaign"
      :session="selected && active?.id===selected ? selected : undefined"/>
    <p v-if="loading">Открываем журнал…</p>
    <div v-else-if="error && !dialog?.open" class="alert">{{error}} <button @click="init">Повторить</button></div>
    <Workspace v-else-if="selected" :key="selected" :id="selected" @changed="reload" @finished="history=true"
      :can-start-battle="!!party?.canStart" @battle="party?.launch($event)"/>
    <Timeline v-else-if="history" :games="games" :campaigns="campaigns" @open="openHistory"/>
    <template v-else>
      <section class="hero">
        <div class="eyebrow">Dungeons &amp; Dragons · 5e</div>
        <h1>{{current?.name || 'Журнал мастера'}}</h1>
        <p v-if="!current">Соберите план приключения и ведите записи<br>во время игры.</p>
        <button @click="show(current?'session':'campaign')"><Plus/>{{current?'Новая сессия':'Создать кампанию'}}</button>
      </section>
      <div class="row heading">
        <h2>Мои сессии</h2>
        <label class="search" v-if="query || visible.length">
          <Search/><input type="search" placeholder="Поиск по названию" v-model="query">
        </label>
      </div>
      <div class="empty" v-if="!visible.length">
        <ScrollText :size="38"/>
        <h3>{{query?'Ничего не найдено':'Здесь пока нет сессий'}}</h3>
        <p>{{query?'Попробуйте другой запрос.':current?'Создайте сессию, чтобы подготовить план игры.':'Начните с кампании — она объединит ваши игры.'}}</p>
      </div>
      <a class="session-card" :href="'#'+s.id" v-for="s in visible" :key="s.id">
        <div class="book"><BookOpen/></div>
        <div class="grow"><h3>{{s.title}}</h3>
          <small>{{new Date(s.updatedAt).toLocaleDateString('ru-RU',{day:'numeric',month:'long',year:'numeric'})}}</small>
        </div>
        <span class="badge" :class="{live:s.status==='ACTIVE'}">{{labels[s.status]}}</span><ChevronRight/>
      </a>
    </template>
  </main>
  <dialog ref="dialog" @close="error=''">
    <form @submit.prevent="create">
      <div class="row"><h2>{{modal==='campaign'?'Новая кампания':'Новая сессия'}}</h2>
        <button type="button" class="icon" aria-label="Закрыть" @click="dialog?.close()"><X/></button></div>
      <label>Название<input autofocus required maxlength="120" v-model="title" :placeholder="modal==='campaign'?'Солёный ветер':'Сигнал в тумане'"></label>
      <label v-if="modal==='session'">Основа сессии
        <select v-model="basis">
          <option value="">Пустой план</option>
          <optgroup label="Шаблоны" v-if="templates.length">
            <option v-for="t in templates" :key="t.id" :value="'t:'+t.id">{{t.name}} · {{t.scene?'сцена':'план'}}</option>
          </optgroup>
          <optgroup label="Сессии кампании" v-if="sources.length">
            <option v-for="s in sources" :key="s.id" :value="'s:'+s.id">{{s.title}} · {{labels[s.status]}}</option>
          </optgroup>
        </select>
        <small v-if="basis">Перенесутся план и закрепления. Журнал и прогресс начнутся с нуля.</small>
      </label>
      <p v-if="error" class="alert">{{error}}</p>
      <button :disabled="!title.trim()||busy">Создать <ArrowRight/></button>
    </form>
  </dialog>
</template>

<style scoped>
.crumbs{flex-wrap:wrap}
.world-button{margin-left:auto;font-size:14px}
</style>
