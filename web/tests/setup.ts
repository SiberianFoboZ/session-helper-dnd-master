import {request,type FullConfig} from '@playwright/test'
import {unlink} from 'node:fs/promises'
import {signIn} from './mail'

export default async function setup(config:FullConfig){
  const {baseURL,storageState}=config.projects[0].use
  const api=await request.newContext({baseURL})
  try{
    await signIn(api)
    await api.storageState({path:storageState as string})
  }finally{await api.dispose()}
  return async()=>{await unlink(storageState as string)}
}
