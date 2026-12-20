import {blank,parseMonster,parseSpell,statKeys,type Kind,type CardForm} from './cards'
export type Sheet={number:number,text:string,bookmark?:string}
export type Chapter={title:string,text:string,page:number,include:boolean,translation?:string}
export type Candidate={name:string,type:Kind,description:string,chapter:number,include:boolean}
const chapter=/^(?:глава|часть|приключение|приложение|chapter|part|appendix|act|акт)\s+(?:[0-9]+|[ivxlcdm]+|[а-яa-z]|первая|вторая|третья|четвёртая|пятая)(?:[.:\s—–-]|$)/iu
export function chapters(sheets:Sheet[],title:string,mode:'auto'|'pages'|'headings'='auto'){
  const rows:Chapter[]=[]
  const bookmarks=mode==='auto'&&sheets.some(s=>s.bookmark)
  let current:Chapter|undefined
  function begin(title:string,page:number){
    current={title:title.trim().slice(0,120),page,text:'',include:true}
    rows.push(current)
  }
  for(const sheet of sheets){
    if(mode==='pages')begin('Страница '+sheet.number,sheet.number)
    else if(bookmarks&&sheet.bookmark)begin(sheet.bookmark,sheet.number)
    for(const raw of sheet.text.split('\n')){
      const line=raw.trim()
      if(!line)continue
      if(mode!=='pages'&&!bookmarks&&chapter.test(line)&&line.length<=120&&!/\.{3,}\s*\d+$/.test(line)){
        begin(line,sheet.number)
      }
      if(!current)begin(rows.length?('Страница '+sheet.number):title,sheet.number)
      current!.text+=line+'\n'
    }
  }
  return rows.filter(c=>c.text.trim()).map(c=>({...c,text:c.text.trim()}))
}
const explicit=/^(монстр|существо|monster|creature|предмет|магический предмет|item|magic item|spell|заклинание)\s*[:—–-]\s*(.+)$/i
const creature=/^(tiny|small|medium|large|huge|gargantuan|крошечн\p{L}+|маленьк\p{L}+|средн\p{L}+|больш\p{L}+|огромн\p{L}+|громадн\p{L}+)\s+/iu
const rarity=/^(?:[^,]{2,60}),\s*(?:common|uncommon|rare|very rare|legendary|artifact|обычн|необычн|редк|очень редк|легендарн|артефакт)/i
const magic=/(?:[1-9](?:st|nd|rd|th|-?й)?[ -]*(?:level|уров)|\bcantrip|заговор)/i
export function candidates(list:Chapter[]){
  const found:Candidate[]=[]
  const seen=new Set<string>()
  list.forEach((c,i)=>{
    if(!c.include)return
    const lines=c.text.split('\n').map(x=>x.trim()).filter(Boolean)
    const blocks:{name:string,type:Kind,line:number}[]=[]
    for(let n=0;n<lines.length;n++){
      const line=lines[n],tag=line.match(explicit)
      const next=lines[n+1]||''
      if(line.length>140||chapter.test(line))continue
      let type:Kind|undefined
      if(tag)type=/monster|монстр|существо|creature/i.test(tag[1])?'MONSTER':/spell|заклинание/i.test(tag[1])?'SPELL':'ITEM'
      else if(line.length<=100&&!/[.:!?]$/.test(line)&&!explicit.test(lines[n-1]||'')){
        if(creature.test(next)&&/Armor Class|Класс (?:защиты|доспеха)/i.test(lines.slice(n+2,n+5).join(' ')))type='MONSTER'
        else if(rarity.test(next))type='ITEM'
        else if(magic.test(next)&&/Casting Time|Время (?:накладывания|наложения|сотворения)/i.test(lines.slice(n+2,n+5).join(' ')))type='SPELL'
      }
      if(type)blocks.push({type,name:(tag?.[2]||line).trim().slice(0,120),line:n})
    }
    blocks.forEach((block,k)=>{
      const key=block.type+':'+normalize(block.name)
      if(seen.has(key))return
      seen.add(key)
      const description=lines.slice(block.line+1,blocks[k+1]?.line).join('\n').split(/\n(?=(?:сцена |scene |(?:npc|нип|локация|место|location|place|quest|квест|задание)\s*[:—–-]))/i)[0].slice(0,8000)
      found.push({type:block.type,name:block.name,description,chapter:i,include:true})
    })
  })
  return found
}
export const normalize=(s:string)=>s.trim().toLowerCase().replaceAll('ё','е').replace(/\s+/g,' ')
export function extract(type:Kind,name:string,body:string):CardForm{
  const card=blank(type)
  card.name=name.trim()
  card.description=body.trim()||name.trim()
  const d=card.details
  const lines=body.split('\n').map(l=>l.trim())
  const value=(pattern:string)=>lines.map(s=>s.match(new RegExp('^(?:'+pattern+')[ :]+(.+)$','i'))?.[1]).find(Boolean)||''
  if(type==='MONSTER'){
    const text=lines.map((line,i)=>{
      if(i===0&&creature.test(line))return '_'+line+'_'
      return line.replace(/^(Armor Class|Класс защиты|Hit Points|Хиты|Speed|Скорость|Challenge|Опасность)\s*:?\s+/i,'**$1** ')
    }).join('\n')
    parseMonster(d,text)
    d.size||=value('Размер|Size')
    d.creatureType||=value('Тип|Type|Вид')
    d.ac||=parseInt(value('Класс доспеха|КД|AC'))||''
    d.hp||=parseInt(value('HP|ОЗ'))||''
    d.cr||=value('CR|ПО').split(' ')[0]
    const labels=['str|сил','dex|лов','con|тел','int|инт','wis|мдр','cha|хар']
    const scores=lines.find(l=>/^(?:\d+\s*(?:\([+−-]?\d+\))?\s+){5}\d+/.test(l))
      ?.replace(/\([^)]*\)/g,'').trim().split(/\s+/)
    statKeys.forEach((key,i)=>{
      const match=body.match(new RegExp('(?:^|\\s)(?:'+labels[i]+')[ :]+(\\d+)','i'))
      d.stats![key]=Number(match?.[1]||scores?.[i]||d.stats![key])||''
    })
    let action=false
    for(const line of lines){
      if(/^(действия|actions):?$/i.test(line)){action=true;continue}
      if(!action)continue
      const m=line.match(/^([^.:]{1,120})[.:]\s+(.+)$/)
      if(m)d.actions!.push({name:m[1],text:m[2]})
    }
  }else if(type==='SPELL')parseSpell(d,body)
  else if(type==='ITEM'){
    const header=rarity.test(lines[0])?lines[0].split(','):[]
    d.category=header[0]||value('Category|Категория|Тип')
    d.rarity=header[1]?.split('(')[0].trim()||value('Rarity|Редкость')
    d.attunement=/requires attunement|требует настройки|требуется настройка/i.test(body)
  }
  return card
}

export function splitPages(text:string){
  const pages:string[]=[]
  while(text.length>30000){
    let end=text.lastIndexOf('\n',29999)
    if(end<15000)end=text.lastIndexOf(' ',29999)
    if(end<15000)end=29999
    if(/[\uD800-\uDBFF]/.test(text[end-1]))end--
    const link=text.lastIndexOf('[',end)
    if(link>0&&end-link<520&&text.indexOf(')',link)>=end)end=link
    if(text.slice(0,end).trim())pages.push(text.slice(0,end).trim())
    text=text.slice(end).trimStart()
  }
  if(text.trim())pages.push(text.trim())
  return pages
}
