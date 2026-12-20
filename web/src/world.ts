import type {InjectionKey} from 'vue'
import type {Insert} from './rules'

export const worldKey:InjectionKey<(options?:{id?:string,version?:number,insert?:Insert})=>void>=Symbol('world')
export type Template={id:string,name:string,scene:boolean,pages:number}
export const kinds={PC:'Персонаж',NPC:'NPC',PLACE:'Локация'}
export type Entity={id:string,version:number,name:string,description:string,kind:keyof typeof kinds,links:{target:string,label:string}[]}
