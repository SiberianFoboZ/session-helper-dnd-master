import {expect,type APIRequestContext} from '@playwright/test'
import {randomUUID} from 'node:crypto'

export async function readCode(email:string) {
  const url='http://127.0.0.1:'+(process.env.MAILPIT_PORT||18025)+'/api/v1/messages'
  let code=''
  await expect.poll(async()=>{
    const {messages}=await (await fetch(url)).json()
    const mail=messages.find((m:any)=>m.To.some((to:any)=>to.Address===email))
    code=mail?.Snippet.match(/\b[0-9]{6}\b/)?.[0]||''
    return !!code
  }).toBe(true)
  return code
}

export async function signIn(request:APIRequestContext){
  const email=randomUUID()+'@example.test'
  const response=await request.post('/api/v1/auth/code',{data:{email,login:'master'}})
  expect(response.status(),await response.text()).toBe(200)
  const code=await readCode(email)
  expect((await request.post('/api/v1/auth/verify',{data:{code}})).status()).toBe(200)
}
