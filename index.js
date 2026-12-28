import {readFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
import {descriptors,serviceKey} from './src/wire.js'
import {call} from './src/bridge.js'
import {attach} from './src/advice.js'
import {schema,fields,summaryKeys,cellMeasurements} from './src/contract.js'
import {companion} from './src/companion.js'
export const name='fijipilot'
export const inject=['tools','skills']
const provider='dsh-fijipilot'
const folder=new URL('./skills/fijipilot/',import.meta.url)
const file=new URL('SKILL.md',folder)
const [meta,content]=readFileSync(file,'utf8').replaceAll('\r','').split('---\n').slice(1)
const skill={name,provider,source:'bundled',description:meta.split('description: ')[1].trim(),
  invocation:{userInvocable:true,modelInvocable:true},resourceBase:{kind:'directory',path:fileURLToPath(folder).replaceAll('\\','/')}}
// Keep local UI messages and free text out of the model context. They may contain
// sample identifiers, image names, work paths or details about an experiment.
function modelStatus(reply){
  if(!reply.ok)return {ok:false,error:'操作未完成。请在本机像析面板查看连接、图像或参数提示，刷新状态后再决定是否操作。'}
  const {title,images,phase,warnings,summary,params,version,...data}=reply
  const safe={}
  for(const [k,v] of Object.entries(summary)){
    if(summaryKeys.includes(k)||['seedNuclei','seedWeakOnly','seedWithoutCore','learnedSplits','learnedMerges','nucleusChannel','bodyChannel'].includes(k)){
      if(/^[+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?$/.test(v)&&Number.isFinite(+v)&&v.length<=40)safe[k]=v
    }else if(k==='selectedMethod'||k==='areaUnit'&&['px²','µm²','μm²'].includes(v)||k==='ratios'&&/^[0-9 /eE.+—-]{1,1800}$/.test(v))safe[k]=v
  }
  const config=Object.fromEntries(Object.entries(params).filter(([k,v])=>
    typeof v==='boolean'||Number.isFinite(v)||(k==='mode'?['IF','WB'].includes(v):fields[k]?.enum?.includes(v))))
  if(data.cellInstances)cellMeasurements(safe,config)
  return {...data,version:/^\d+\.\d+\.\d+$/.test(version)?version:'',images:images.map(({id})=>({id})),
    params:config,summary:safe,warningCount:warnings.length}
}
export const tool={name:'fijipilot_fiji',
  description:'Connect to an explicitly enabled local FijiPilot Fiji bridge for quantitative WB or IF previews. Read fijipilot skill first. Begin with status then act on the requested image and latest revision. With FijiPilot 0.3+, request a local vision candidate or open the vision or workflow tab. For FijiPilot 0.4+ nuclear segmentation, open showVision and guide the user to select the model in Fiji. On 0.6+, showPersonal opens the guided cell and local experiment library panel. On 0.7+ IF, showBoundaries only opens the split/merge review tab. On 0.9+, showCountReview opens IF review when countAvailable. showPair opens IF dual-channel measurement. showMembrane opens the separate WB window and initiates a local scan on first open. It never sends that window’s results. When cellInstances is true, cellPercent is provisional segmented coverage, never positivity. Only read or open review pages. No remote model selection, acceptance, training, workflow execution, scripts, batch writes or export. A preview still needs human verification.',
  parameters:schema,timeoutMs:53000,output:{schema:{type:'string'},render:(_args,value)=>[{type:'text',text:value}]},
  execute:async (args,{signal}={})=>{
    const res=await call(args,signal)
    return JSON.stringify(modelStatus(res))
  }}
export function apply(ctx){
  ctx.skills.registerProvider(()=>({name:provider,
    async list(){return {complete:true,candidates:[{...skill,rank:600,locator:fileURLToPath(file)}]}},
    async get(candidate){if(candidate.name===name)return {...skill,content}}
  }))
  ctx.tools.register(tool)
  if(ctx.effect)attach(ctx)
  ctx.inject(['typert'],host=>{
    const service={async run(payload,signal){
      try{
        const req=JSON.parse(payload)
        return JSON.stringify(await (req?.action==='companionChunk'?companion(req,signal):call(req,signal)))
      }
      catch{signal?.throwIfAborted();return JSON.stringify({ok:false,error:'像析请求未完成，请刷新。'})}
    }}
    service.typertRemote=Object.freeze({service,serviceKey,namespace:serviceKey})
    host.provide(serviceKey,service)
    host.typert.register({package:provider,face:'host',schemas:[],invocations:descriptors,model:{services:[],events:[],objects:[]}})
  })
}
