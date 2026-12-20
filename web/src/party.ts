export const abilities = {str:'Сила',dex:'Ловкость',con:'Телосложение',int:'Интеллект',wis:'Мудрость',cha:'Харизма'}
export const details = {skills:'Навыки и спасброски',features:'Атаки и особенности',spells:'Заклинания и ячейки',gear:'Снаряжение и деньги',notes:'Предыстория и заметки'}
export function hero() {
  return {id:crypto.randomUUID() as string,name:'',player:'',role:'',ancestry:'',background:'',
    level:1,hp:10,maxHp:10,temp:0,ac:10,bonus:0,passive:10,speed:30,
    str:10,dex:10,con:10,int:10,wis:10,cha:10,skills:'',features:'',spells:'',gear:'',notes:''}
}
export type Hero=ReturnType<typeof hero>
export type Stats=Pick<Hero,'id'|'name'|'hp'|'maxHp'|'temp'|'ac'>
export type Turn={id:string,initiative:number,condition:string,bonus?:number,source?:string}&Partial<Omit<Stats,'id'>>
export type Battle={session:string,round:number,current:string,rows:Turn[]}
export type Party={version:number,heroes:Hero[],battle:Battle|null}
export const copy=<T>(data:T):T=>JSON.parse(JSON.stringify(data))
export const signed=(value:number)=>value>=0?'+'+value:String(value)
export const roll=(bonus:number)=>1+Math.floor(Math.random()*20)+bonus
export const ordered=(rows:Turn[])=>[...rows].sort((a,b)=>b.initiative-a.initiative)

export function stats(party:Party,row:Turn):Stats {
  return party.heroes.find(h=>h.id===row.id) ?? row as Stats
}

export function advance(battle:Battle,delta:number) {
  const rows=battle.rows
  const index=rows.findIndex(r=>r.id===battle.current)+delta
  if(index<0 && battle.round===1) return
  if(index<0) battle.round--
  if(index===rows.length) battle.round++
  battle.current=rows[(index+rows.length)%rows.length].id
}

export function changeHealth(unit:Stats,delta:number) {
  const absorbed=Math.min(unit.temp,Math.max(0,-delta))
  unit.temp-=absorbed
  unit.hp=Math.min(unit.maxHp,Math.max(0,unit.hp+delta+absorbed))
}
