import {createWorker} from 'tesseract.js'
import workerPath from 'tesseract.js/dist/worker.min.js?url'
import corePath from 'tesseract.js-core/tesseract-core-lstm.wasm.js?url'

export function start(){
  return createWorker(['rus','eng'],1,{
    workerPath:new URL(workerPath,location.href).href,
    corePath:new URL(corePath,location.href).href,
    langPath:location.origin+'/ocr',workerBlobURL:false
  })
}
