export type Stage={title:string,condition:string,done:boolean}
export type Quest={thread:string,title:string,note:string,stages:Stage[]}
export type Revision={id:string,version:number,sessionId?:string,sessionTitle?:string,at:string,quest:Quest}
export function progress(q:Quest){
  const next=q.stages.find(s=>!s.done)
  return next?q.stages.filter(s=>s.done).length+'/'+q.stages.length+' · '+next.title:'Завершён'
}
export type Recap={id:string,title:string,summary:string,done:string[],skipped:string[],remaining:string[],notes:string[],quests:Revision[]}
