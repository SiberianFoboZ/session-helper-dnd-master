<script setup lang="ts">
import {ref,onMounted} from 'vue'
import {Dices,Mail,ArrowRight} from 'lucide-vue-next'
import App from './App.vue'

type Account={id:string,email:string,login:string}
const account=ref<Account>()
const local=ref(false)
const email=ref('')
const login=ref('')
const code=ref('')
const sent=ref(false)
const busy=ref(false)
const ready=ref(false)
const error=ref('')
const channel=new BroadcastChannel('session-helper:'+location.port)
function leave(){
  for(const key of Object.keys(sessionStorage))
    if(/^(draft|note|pending):/.test(key))sessionStorage.removeItem(key)
  history.replaceState(null,'',location.pathname)
  location.reload()
}
channel.onmessage=event=>event.data==='logout'?leave():location.reload()

async function auth(action:string,data?:object){
  const response=await fetch('/api/v1/auth/'+action,data?{
    method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(data)
  }:{cache:'no-store'})
  const result=await response.json().catch(()=>({}))
  if(!response.ok) throw Error(result.message||'Не удалось выполнить запрос. Повторите позже.')
  return result
}
async function check(){
  try{
    const {account:user,local:isLocal}=await auth('me')
    local.value=!!isLocal
    if(ready.value && account.value?.id!==user?.id){location.reload();return}
    account.value=user
    ready.value=true
  }catch{if(!ready.value)error.value='Не удалось подключиться к журналу.'}
}
onMounted(()=>{
  void check()
  window.addEventListener('pageshow',event=>{if(event.persisted)void check()})
  document.addEventListener('visibilitychange',()=>{if(!document.hidden&&ready.value&&!busy.value)void check()})
})
async function submit(){
  if(busy.value)return
  busy.value=true
  error.value=''
  try{
    if(sent.value){
      account.value=await auth('verify',{code:code.value})
      channel.postMessage('login')
    }else{
      await auth('code',{login:login.value,email:email.value})
      sent.value=true
    }
  }catch(e){error.value=(e as Error).message}
  finally{busy.value=false}
}
async function logout(){
  if(busy.value)return
  if(Object.keys(sessionStorage).some(key=>/^(draft|note):/.test(key)) &&
    !confirm('Есть несохранённые черновики или заметки. Выйти и удалить их с этого устройства?'))return
  busy.value=true
  try{
    await auth('logout',{})
    channel.postMessage('logout')
    leave()
  }catch{window.alert('Не удалось выйти. Проверьте соединение и повторите.')}
  finally{busy.value=false}
}
</script>

<template>
  <App v-if="account" :login="account.login" :local="local" @logout="logout"/>
  <div v-else class="gate">
    <section class="paper">
      <div class="logo"><Dices/> За ширмой</div>
      <template v-if="ready">
        <h1>{{sent?'Проверьте почту':'Вход в журнал'}}</h1>
        <form @submit.prevent="submit">
          <template v-if="!sent">
            <p>В первый раз мы создадим аккаунт после подтверждения почты.</p>
            <label>Электронная почта<input v-model.trim="email" type="email" autocomplete="email" maxlength="254" required placeholder="master@example.com"></label>
            <label>Логин<input v-model.trim="login" autocomplete="username" required minlength="2" maxlength="48" placeholder="Имя мастера"></label>
            <small>От 2 до 48 букв, цифр или символов _ . - без пробелов.</small>
          </template>
          <template v-else>
            <p>Отправили письмо на <strong>{{email}}</strong>. Введите код в этом браузере в течение 10 минут.</p>
            <label>Код из письма<input v-model.trim="code" inputmode="numeric" pattern="[0-9]{6}" required maxlength="6" autocomplete="one-time-code" placeholder="000000"></label>
          </template>
          <p v-if="error" role="alert" class="alert">{{error}}</p>
          <button :disabled="busy"><Mail v-if="!sent"/>{{busy?'Подождите…':sent?'Войти':'Получить код'}}<ArrowRight v-if="sent"/></button>
          <button v-if="sent" type="button" class="link" :disabled="busy" @click="sent=false;code='';error=''">Изменить данные или запросить новый код</button>
        </form>
      </template>
      <button v-else-if="error" class="secondary" @click="check">{{error}} Повторить</button>
      <p v-else>Открываем журнал…</p>
    </section>
  </div>
</template>

<style scoped>
.gate{min-height:100dvh;display:grid;place-items:center;padding:18px;background:#eeead9 url('./valley.svg') bottom center / cover no-repeat}
.gate section{width:min(440px,100%);padding:clamp(20px,5vw,42px);box-shadow:0 16px 56px #142f2a24}
.logo{display:flex;align-items:center;gap:10px;font:bold 21px var(--serif);color:var(--green)}
.logo svg{color:#b78036}
h1{font-size:31px;margin:24px 0 10px}
form{display:grid;gap:16px}
p{margin:0;color:var(--muted)}
input{margin-top:5px}
input[inputmode]{font-size:22px;letter-spacing:.3em}
</style>
