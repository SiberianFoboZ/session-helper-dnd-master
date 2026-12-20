import {getDocument,GlobalWorkerOptions,OPS,ImageKind,type PDFPageProxy} from 'pdfjs-dist'
import worker from 'pdfjs-dist/build/pdf.worker.min.mjs?url'
import type {Sheet} from './book'

GlobalWorkerOptions.workerSrc=worker
export type Art={page:number,data:string,include:boolean,title:string,chapter:number}

async function illustrations(page:PDFPageProxy,images:Art[]){
  const ops=await page.getOperatorList()
  const seen=new Set<string>()
  for(const [i,op] of ops.fnArray.entries()){
    if(op!==OPS.paintImageXObject&&op!==OPS.paintInlineImageXObject)continue
    const arg=ops.argsArray[i][0]
    if(typeof arg==='string'&&seen.has(arg))continue
    if(typeof arg==='string')seen.add(arg)
    const obj=typeof arg==='string'?
      await new Promise<any>(resolve=>(arg.startsWith('g_')?page.commonObjs:page.objs).get(arg,resolve)):arg
    if(!obj||obj.width*obj.height<60000||obj.width*obj.height>20000000)continue
    const canvas=document.createElement('canvas')
    const scale=Math.min(1,1800/Math.max(obj.width,obj.height))
    canvas.width=Math.max(1,obj.width*scale)
    canvas.height=Math.max(1,obj.height*scale)
    const ctx=canvas.getContext('2d')!
    ctx.fillStyle='white'
    ctx.fillRect(0,0,canvas.width,canvas.height)
    if(obj.bitmap)ctx.drawImage(obj.bitmap,0,0,canvas.width,canvas.height)
    else if(obj.data&&(obj.kind===ImageKind.RGB_24BPP||obj.kind===ImageKind.RGBA_32BPP)){
      const pixels=new ImageData(obj.width,obj.height)
      if(obj.kind===ImageKind.RGBA_32BPP)pixels.data.set(obj.data)
      else for(let j=0,k=0;j<pixels.data.length;j+=4){
        pixels.data[j]=obj.data[k++];pixels.data[j+1]=obj.data[k++];pixels.data[j+2]=obj.data[k++];pixels.data[j+3]=255
      }
      const bitmap=await createImageBitmap(pixels)
      ctx.drawImage(bitmap,0,0,canvas.width,canvas.height)
      bitmap.close()
    }else continue
    const data=canvas.toDataURL('image/jpeg',.85).split(',')[1]
    if(!data||images.some(a=>a.data===data))continue
    if(images.length>=150||images.reduce((n,a)=>n+a.data.length,data.length)>48000000)
      throw Error('Слишком много иллюстраций. Разделите PDF или отключите извлечение картинок.')
    images.push({page:page.pageNumber,data,title:'Иллюстрация · с. '+page.pageNumber,chapter:0,include:false})
  }
}

export async function readBook(file:File,progress:(n:number,total:number)=>void,ocr=false,images?:Art[]){
  let reader:Awaited<ReturnType<typeof import('./ocr').start>>|undefined
  if(file.size>100*1024*1024)throw Error('PDF превышает 100 МиБ')
  const loading=getDocument({data:await file.arrayBuffer(),useSystemFonts:true,useWorkerFetch:false})
  try{
    const doc=await loading.promise
    if(doc.numPages>1500)throw Error('В книге больше 1 500 страниц')
    const marks=new Map<number,string>()
    const outline=await doc.getOutline().catch(()=>null)
    const roots=outline?.length===1&&outline[0].items.length?outline[0].items:outline
    for(const entry of roots||[]){
      try{
        const dest=typeof entry.dest==='string'?await doc.getDestination(entry.dest):entry.dest
        if(!dest?.length)continue
        const page=typeof dest[0]==='number'?dest[0]:await doc.getPageIndex(dest[0])
        if(!marks.has(page+1)&&entry.title.trim())marks.set(page+1,entry.title.trim())
      }catch{/* Ignore a broken bookmark without dropping the page. */}
    }
    const sheets:Sheet[]=[]
    let size=0
    for(let n=1;n<=doc.numPages;n++){
      const page=await doc.getPage(n)
      const content=await page.getTextContent()
      const lines:string[]=[]
      let line='',right=0,y=0
      function flush(){
        const text=line.replace(/\s+/g,' ').trim()
        if(text)lines.push(text)
        line=''
      }
      for(const item of content.items){
        if(!('str' in item))continue
        const x=item.transform[4],baseline=item.transform[5]
        if(line&&(Math.abs(baseline-y)>Math.max(2,item.height*.42)||x<right-12))flush()
        if(line&&x>right+Math.max(.8,item.height*.12))line+=' '
        line+=item.str
        y=baseline
        right=x+item.width
        if(item.hasEOL)flush()
      }
      flush()
      let text=lines.join('\n').replace(/\u0000/g,'').replace(/\u00ad/g,'')
      progress(n,doc.numPages)
      if(ocr&&text.trim().length<12){
        reader??=await (await import('./ocr')).start()
        const base=page.getViewport({scale:1})
        const viewport=page.getViewport({scale:Math.min(3,2400/Math.max(base.width,base.height))})
        const canvas=document.createElement('canvas')
        canvas.width=viewport.width
        canvas.height=viewport.height
        await page.render({canvas,viewport}).promise
        text=(await reader.recognize(canvas)).data.text.trim()||text
      }
      if(images)await illustrations(page,images)
      size+=text.length
      if(size>3000000)throw Error('В книге больше 3 млн символов. Разделите её на части.')
      sheets.push({number:n,text,bookmark:marks.get(n)})
      page.cleanup()
    }
    if(!size)throw Error('В PDF нет текстового слоя. Включите OCR и заново выберите файл.')
    return sheets
  }catch(e){
    if((e as Error).name==='PasswordException')throw Error('Для импорта нужна копия без пароля')
    throw e
  }finally{await reader?.terminate();await loading.destroy()}
}
