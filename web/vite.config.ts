import { defineConfig } from 'vite'
import {mkdirSync,copyFileSync} from 'node:fs'
import vue from '@vitejs/plugin-vue'
// Serve trained data locally with the filenames expected by the OCR worker.
mkdirSync('public/ocr',{recursive:true})
for(const lang of ['rus','eng']){
  const file=lang+'.traineddata.gz'
  copyFileSync('node_modules/@tesseract.js-data/'+lang+'/4.0.0_best_int/'+file,'public/ocr/'+file)
}
export default defineConfig({
  plugins:[vue()],
  server:{ proxy:{ '/api':'http://127.0.0.1:8080' } }
})
