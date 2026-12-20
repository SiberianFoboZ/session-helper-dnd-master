// Node.js 20+. Собирает навигацию по локальным Markdown, без сетевых запросов.
import { readFileSync, readdirSync, writeFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { join } from 'node:path'
import assert from 'node:assert/strict'

const root = fileURLToPath(new URL('.', import.meta.url))
const docs = join(root, 'upstream', 'docs')
const groups = [
  ['spellcasting/spells/', 'Заклинания'],
  ['gamemaster_rules/magic_items/', 'Магические предметы'],
  ['gamemaster_rules/monsters/', 'Отдельные карточки существ'],
  ['gamemaster_rules/', 'Мастер и сборные бестиарии'],
  ['spellcasting/', 'Магия и списки заклинаний'],
  ['rules/', 'Правила и характеристики'],
  ['combat/', 'Бой'],
  ['character/', 'Персонажи и классовые способности'],
  ['adventuring/', 'Приключения и снаряжение']
]
const rows = []
for (const entry of readdirSync(docs, {recursive:true})) {
  const path = entry.replaceAll('\\', '/')
  if (!path.endsWith('.md') || path === 'about-project.md') continue
  const text = readFileSync(join(docs, path), 'utf8')
  const group = groups.find(([prefix]) => path.startsWith(prefix))
  const title = text.match(/^#{1,6}[ \t]+(.+)/m)?.[1].trim()
  assert(group && title, path)
  const ru = text.match(/[а-яё]/gi)?.length ?? 0
  const en = text.match(/[a-z]/gi)?.length ?? 0
  const lang = !ru ? 'EN' : ru > 4 * en ? 'RU' : 'MIX'
  rows.push({path, title, lang, group})
}
const out = ['# Указатель SRD 5.1', '', '[Источник и авторы](README.md) · [Задача перевода](../../docs/srd.md#ru-01)', '',
  'Язык определён приблизительно по буквам во всём файле. EN — нет кириллицы, RU — кириллицы более чем вчетверо больше, чем латиницы, MIX — остальные. Метки помогают распределить вычитку. В сборниках показан первый заголовок.', '',
  '| Раздел | RU | MIX | EN | Всего |', '|---|---:|---:|---:|---:|']
function summary(name, items) {
  const counts = ['RU','MIX','EN'].map(l => items.filter(r => r.lang === l).length)
  out.push('| ' + [name,...counts,items.length].join(' | ') + ' |')
}
for (const group of groups) summary(group[1],rows.filter(r => r.group === group))
summary('Всего',rows)
for (const group of groups) {
  out.push('', '## ' + group[1], '')
  for (const r of rows.filter(r => r.group === group).sort((a,b) => a.path < b.path ? -1 : 1)) {
    const name = r.title.replace(/[\[\]]/g, '')
    out.push('- ' + r.lang + ' [' + name + '](upstream/docs/' + r.path + ') · ' + r.path.split('/').at(-1).slice(0,-3))
  }
}
const target = join(root,'INDEX.md')
const result = out.join('\n') + '\n'
if (process.argv.includes('--check')) {
  assert(readFileSync(target,'utf8').replaceAll('\r\n','\n') === result, 'Обновите INDEX.md')
} else writeFileSync(target,result)
console.log(rows.length + ' documents')
