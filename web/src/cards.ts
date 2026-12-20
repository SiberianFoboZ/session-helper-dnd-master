import type { InjectionKey } from 'vue'
import type { Rule,RuleRef,Insert } from './rules'

export const kinds={MONSTER:'Монстр',ITEM:'Предмет',SPELL:'Заклинание',ABILITY:'Способность'}
export type Kind=keyof typeof kinds
export const stats={str:'СИЛ',dex:'ЛОВ',con:'ТЕЛ',int:'ИНТ',wis:'МДР',cha:'ХАР'}
export const statKeys=Object.keys(stats) as (keyof typeof stats)[]
export const cr=['0','1/8','1/4','1/2',...Array.from({length:30},(_,i)=>String(i+1))]
export function modifier(value:number|'') {
  if(!value) return '—'
  const n=Math.floor((value-10)/2)
  return n>=0?'+'+n:String(n)
}
export const groupNames={actions:'Действия',traits:'Черты',bonusActions:'Бонусные действия',reactions:'Реакции',legendaryActions:'Легендарные действия',effects:'Эффекты'}
export type Group=keyof typeof groupNames
export const groups:Record<Kind,Group[]>={MONSTER:['actions','traits','bonusActions','reactions','legendaryActions'],ITEM:['effects'],SPELL:[],ABILITY:[]}
export const labels={
  size:'Размер',creatureType:'Вид существа',speed:'Скорость',alignment:'Мировоззрение',hitDice:'Формула хитов',
  saves:'Спасброски',skills:'Навыки',resistances:'Сопротивления',immunities:'Иммунитеты',vulnerabilities:'Уязвимости',
  senses:'Чувства',languages:'Языки',source:'Источник',category:'Категория',rarity:'Редкость',price:'Стоимость',
  school:'Школа',castingTime:'Время накладывания',range:'Дистанция',components:'Компоненты',duration:'Длительность',
  activation:'Активация',limits:'Ограничения',recovery:'Восстановление'
}
type Field=keyof typeof labels
export const required:Record<Kind,Field[]>={
  MONSTER:['size','creatureType','speed'],ITEM:['category','rarity'],
  SPELL:['school','castingTime','range','components','duration'],ABILITY:['activation']
}
export const optional:Record<Kind,Field[]>={
  MONSTER:['alignment','hitDice','saves','skills','resistances','immunities','vulnerabilities','senses','languages','source'],
  ITEM:['price'],SPELL:[],ABILITY:['limits','recovery','source']
}
export const choices:Partial<Record<Field,string[]>>={
  size:['Крошечный','Маленький','Средний','Большой','Огромный','Громадный'],
  rarity:['Обычный','Необычный','Редкий','Очень редкий','Легендарный','Артефакт'],
  category:['Оружие','Доспехи','Зелье','Кольцо','Свиток','Жезл','Чудесный предмет']
}
export type Pair={name:string,text:string}
export type Custom={label:string,type:'TEXT'|'NUMBER'|'BOOLEAN',value:string|number|boolean}
type Monster={cr:string,ac:number|'',hp:number|'',stats:Record<keyof typeof stats,number|''>}
type Item={weightLb?:number|'',properties?:string,attunement:boolean,attunementRequirement?:string,charges?:{max:number,recovery:string}}
type Spell={level:number,concentration:boolean,ritual:boolean}
type Details=Partial<Record<Field,string>> & Partial<Record<Group,Pair[]>> & Partial<Item & Spell & Monster>
export type CardForm={pdfDraft?:boolean,name:string,type:Kind,tags:string[],description:string,details:Details,customFields:Custom[],origin?:RuleRef}
export type CardRef={id:string,revision:number}
export type Card=CardForm & CardRef & {archived?:boolean,version?:number}
export type CardRow=Omit<Card,'details'|'customFields'>
export type LibraryOptions={card?:CardRef,insert?:Insert,source?:Rule,choose?:(card:Card)=>void,snapshot?:Card}
export const libraryKey:InjectionKey<(options?:LibraryOptions)=>void>=Symbol('cards')
export const snapshotKey:InjectionKey<(ref:CardRef)=>Card|undefined>=Symbol('snapshot')
export function blank(type:Kind):CardForm {
  const details:Details={
    MONSTER:{cr:'1',ac:10,hp:1,stats:{str:10,dex:10,con:10,int:10,wis:10,cha:10}},
    ITEM:{attunement:false},SPELL:{level:0,concentration:false,ritual:false},ABILITY:{}
  }[type]
  for(const key of groups[type]) details[key]=[]
  return {type,name:'',description:'',tags:[],details,customFields:[]}
}
export function cardLink(card:Card) {
  const label=card.name.replace(/[\[\]\n\r]/g,' ').trim() || kinds[card.type]
  return '['+label+'](card:'+card.id+'/'+card.revision+')'
}

export function canAdapt(rule:Rule) {
  if(rule.kind==='SPELL')return !!rule.meta.level && /Casting Time|Время накладывания/i.test(rule.body)
  if(rule.kind==='ITEM') return !rule.body.startsWith('* [')
  if(rule.kind!=='MONSTER') return false
  const first=rule.body.split(/^#{3,6} /m,1)[0]
  return /Класс защиты|Armor Class/i.test(first)
}

export function parseMonster(d:Details,body:string) {
  body=body.split(/^#{4,6} /m,1)[0].replace(/[ \t]+(?=\*\*(?:Языки|Опасность)\*\*)/gi,'\n')
  const lines=body.replaceAll('**','')
  const field=(label:string)=>lines.match(new RegExp('^(?:'+label+')[ \\t:]+(.+)$','im'))?.[1].trim()||''
  const head=body.match(/^_\s*([^ ,_]+)\s+([^,_\n]+)(?:,\s*([^_\n]+))?_/)
  d.size=head?.[1]||''
  d.creatureType=head?.[2]||''
  d.alignment=head?.[3]||''
  const hp=field('Хиты|Hit Points')
  const ac=field('Класс Защиты|Armor Class')
  d.hp=hp.match(/^\d+/)?parseInt(hp):''
  d.ac=ac.match(/^\d+/)?parseInt(ac):''
  d.hitDice=hp.match(/\((.*?)\)/)?.[1]||''
  d.speed=field('Скорость|Speed')
  d.cr=field('Опасность|Вызов|Challenge').match(/^[0-9/]+/)?.[0]||''
  if(!cr.includes(d.cr)) d.cr=''
  d.saves=field('Спасброски|Saving Throws')
  d.skills=field('Навыки|Навыкы|Skills')
  d.senses=field('Чувства|Senses')
  d.languages=field('Языки|Languages')
  d.resistances=field('Сопротивление урону|Сопротивление повреждениям|Damage Resistances')
  d.immunities=[field('Иммунитет к урону|Damage Immunities'),field('Иммунитет к состояниям|Condition Immunities')].filter(Boolean).join('; ')
  d.vulnerabilities=field('Уязвимость к урону|Damage Vulnerabilities')
  const row=body.split('\n').find(s=>/^\|\s*\d+/.test(s))
  const values=row?.split('|').slice(1,7).map(v=>parseInt(v))
  statKeys.forEach((key,i)=>d.stats![key]=values?.[i]||'')
  let section:Group='traits'
  let last:Pair|undefined
  let started=false
  for(const raw of body.split('\n')) {
    const line=raw.trim()
    if(/^\*\*(Challenge|Опасность|Вызов)\*\*/i.test(line)){started=true;continue}
    const heading=line.replace(/[#*_]/g,'').trim().toLowerCase()
    const group=({actions:'actions','действия':'actions',reactions:'reactions','реакции':'reactions',
      'legendary actions':'legendaryActions','легендарные действия':'legendaryActions',
      'bonus actions':'bonusActions','бонусные действия':'bonusActions'} as Record<string,Group>)[heading]
    if(Object.hasOwn(groupNames,group)){section=group;last=undefined;started=true;continue}
    if(!started||!line) continue
    const match=line.match(/^_?\s*\*\*(.+?)\*\*\s*_?\.?\s+(.+)$/)
    if(match) {
      last={name:match[1].replace(/\.$/,''),text:match[2]}
      d[section]!.push(last)
    } else if(last) last.text+='\n'+line
  }
}

export function parseSpell(d:Details,body:string,meta:Record<string,string>={}){
  const lines=body.replace(/[*_]/g,'').split('\n').map(l=>l.trim())
  const field=(names:string)=>lines.map(l=>l.match(new RegExp('^(?:'+names+')[ :]+(.+)$','i'))?.[1]).find(Boolean)?.trim()||''
  const header=lines[0]||''
  const level=meta.level||field('Level|Уровень')||header.match(/([0-9])\s*(?:st|nd|rd|th|-?й)?[ -]*(?:level|уров)/i)?.[1]
  d.level=level?parseInt(level):/cantrip|заговор/i.test(header)?0:undefined
  d.school=field('School|Школа')||header.match(/(?:level|уровень|заговор)[ ,]+([^(\n]+)/i)?.[1]?.trim()
    ||header.match(/^(.+?)\s+cantrip/i)?.[1]||meta.school||''
  d.castingTime=field('Casting Time|Время накладывания|Время сотворения|Время наложения')
  d.range=field('Range|Дистанция|Дальность')
  d.components=field('Components|Компоненты')
  d.duration=field('Duration|Длительность|Продолжительность')
  d.concentration=/concentration|концентрац/i.test(d.duration)
  d.ritual=/ritual|ритуал/i.test(header)
}

export function fromRule(rule:Rule) {
  const card=blank(rule.kind as Kind)
  card.origin={id:rule.id,revision:rule.revision,locale:rule.locale}
  card.name=rule.title
  const body=rule.body
  const d=card.details
  if(card.type==='SPELL'){
    parseSpell(d,body,rule.meta)
    card.description=body.split(/\n\s*\n/).slice(2).join('\n\n').trim()||body
  }
  else if(card.type==='MONSTER') parseMonster(d,body)
  else if(card.type==='ITEM') {
    const first=body.split('\n')[0].replaceAll('_','').trim()
    const header=first.match(/^(.+?),\s*((?:common|uncommon|rare|very rare|legendary|artifact|rarity|varies)\b.*)$/i)
    d.category=header?.[1]||rule.meta.type||''
    d.rarity=header?.[2].replace(/\s*\(requires attunement.*$/i,'').trim()||''
    d.attunement=/requires attunement/i.test(first)
    if(d.attunement) d.attunementRequirement=first.match(/requires attunement[^)]*/i)?.[0]||''
    const max=body.match(/has (\d+) charges/i)
    const recovery=body.match(/[^.\n]*regains [^.\n]*charges[^.\n]*\./i)
    if(max && recovery) d.charges={max:Number(max[1]),recovery:recovery[0].trim()}
    card.description=header?body.slice(body.indexOf('\n')+1).trim():body
  }
  return card
}
