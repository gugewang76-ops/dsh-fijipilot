import {build} from 'esbuild'
import {mkdir,readFile} from 'node:fs/promises'
const {version}=JSON.parse(await readFile(new URL('../package.json',import.meta.url),'utf8'))
await mkdir('lib',{recursive:true})
await build({entryPoints:['src/client.jsx'],bundle:true,charset:'utf8',platform:'browser',target:'es2022',loader:{'.css':'text'},define:{__PILOT_BUILD_LABEL__: JSON.stringify('FijiPilot '+version),'process.env.NODE_ENV':'"production"'},minify:true,outfile:'lib/client.js',format:'cjs',external:['react'],
  banner:{js:'window.__ModuleLoader__.load({id:"dsh-fijipilot",factory:require=>{var module={exports:{}};var exports=module.exports;'},
  footer:{js:'return module.exports},meta:()=>({})});'}})
