import {readFile,lstat} from 'node:fs/promises'
import {join} from 'node:path'
import {homedir} from 'node:os'
import {request} from 'node:http'
import {validate,fields,summaryKeys,supports} from './contract.js'

const missing='尚未连接。请在同一台电脑上启动 Fiji 的像析并启用 DSH 连接。'
export function pairing(raw) {
  const values={}
  for(const line of raw.split(/\r?\n/)){
    const m=/^(endpoint|token)\s*=\s*(.*)$/.exec(line.trim())
    if(!m) continue
    if(Object.hasOwn(values,m[1])) return null
    values[m[1]]=m[2].replace(/\\:/g,':')
  }
  const m=/^http:\/\/127\.0\.0\.1:(\d{1,5})$/.exec(values.endpoint)
  if(!m||+m[1]<1024||+m[1]>65535||!/^[a-f0-9]{64}$/.test(values.token))return null
  return {port:+m[1],token:values.token}
}

export async function load(){
  const path=join(homedir(),'.imagelens','bridge.properties')
  try{
    const st=await lstat(path)
    if(st.isFile()&&st.size<4096) return pairing(await readFile(path,'utf8'))
  }catch{}
  return null
}
const text=(v,n=256)=>typeof v==='string'?v.slice(0,n).replace(/[\u0000-\u001f]/g,' '):typeof v==='number'||typeof v==='boolean'?String(v):''
const id=v=>Number.isSafeInteger(v)?v:0
const knownStats=new Set([...summaryKeys,'mode','dark','areaUnit','backgroundMethod','ratios'])
function clean(obj,token){
  // Display and tool output never contain raw replies, paths from settings, or access credentials.
  if(obj?.ok!==true) return {ok:false,error:text(typeof obj?.error==='string'?obj.error.replaceAll(token,'***'):'')||'Fiji 未处理请求。请刷新状态后检查。'}
  if(!Array.isArray(obj.images)||!Number.isSafeInteger(obj.revision)||obj.revision<0) throw Error()
  // Strip sensitive text before truncating display fields, including a token spanning a limit.
  if(JSON.stringify(obj).includes(token))obj=JSON.parse(JSON.stringify(obj).replaceAll(token,'***'))
  const out={ok:true,version:text(obj.version,32),images:obj.images.slice(0,600).map(f=>({id:id(f.id),title:text(f.title,145)})),
    imageId:id(obj.imageId),title:text(obj.title,145),revision:id(obj.revision),phase:text(obj.phase,260),
    params:Object.fromEntries(['mode',...Object.keys(fields)].filter(k=>['string','number','boolean'].includes(typeof obj.params?.[k])).map(k=>[k,typeof obj.params[k]==='string'?text(obj.params[k],18):obj.params[k]])),
    summary:Object.fromEntries(Object.entries(obj.summary||{}).filter(([k])=>knownStats.has(k)).map(([k,v])=>[text(k,64),text(v,k==="ratios"?8000:500)])),
    warnings:Array.isArray(obj.warnings)?obj.warnings.slice(0,50).map(w=>text(w)):[],roiCount:id(obj.roiCount),recording:obj.recording===true}
  // Read-only 0.4 IF settings. Do not add them to the action field table.
  if(supports(out.version,4)&&out.params.mode==='IF'){
    if(['FP-BrightNet-1','FP-Nuclear-1'].includes(obj.visionModel))out.visionModel=obj.visionModel
    if(typeof obj.params?.splitTouching==='boolean')out.params.splitTouching=obj.params.splitTouching
  }
  if(supports(out.version,5)&&out.params.mode==='IF'){
    if(['FP-Cell-1','FP-AutoN-1','FP-AutoC-1'].includes(obj.visionModel))out.visionModel=obj.visionModel
    if(typeof obj.params?.dense==='boolean')out.params.dense=obj.params.dense
    for(const k of ['visionReview','countReview']){
      if(Number.isSafeInteger(obj[k])&&obj[k]>=0&&obj[k]<=(supports(out.version,9)&&k==='countReview'?110000:100))out[k]=obj[k]
    }
    const chosen=obj.summary?.selectedMethod
    if(['通用亮区','实图核区','整细胞','Otsu','整细胞 + Otsu','实图核区 + Otsu'].includes(chosen))out.summary.selectedMethod=chosen
  }
  if(supports(out.version,9)){
    if(typeof obj.blotOpen==='boolean')out.blotOpen=obj.blotOpen
    if(out.params.mode==='IF'){
      if(typeof obj.reviewExperience==='boolean')out.reviewExperience=obj.reviewExperience
      if(typeof obj.pairAvailable==='boolean')out.pairAvailable=obj.pairAvailable
      for(const key of ['pairChannel','pairLowA','pairLowB','pairMeanB','pairBothPercent','pairPearson','pairTM1','pairTM2','pairMinPercent','pairCountA','pairCountB','pairCountBoth']){
        const v=obj.summary?.[key]
        if(v!==undefined&&String(v).length<=40&&/^-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?$/.test(v)&&Number.isFinite(+v))out.summary[key]=String(v)
      }
      if(typeof obj.countAvailable==='boolean')out.countAvailable=obj.countAvailable
      if(obj.countAvailable===true){
        const {surveyActive,surveyBlocks,surveyReviewed,checkedObjects}=obj
        if(typeof surveyActive==='boolean')out.surveyActive=surveyActive
        if([surveyBlocks,surveyReviewed,checkedObjects].every(n=>Number.isSafeInteger(n)&&n>=0&&n<=100000)&&surveyBlocks>0&&surveyReviewed<=surveyBlocks){
          Object.assign(out,{surveyBlocks,surveyReviewed,checkedObjects})
        }
      }
      if(obj.countAvailable===true&&typeof obj.pointDraft==='boolean'){
        out.pointDraft=obj.pointDraft
        if(obj.pointDraft&&['split','outline'].includes(obj.draftKind))out.draftKind=obj.draftKind
      }
      if(obj.cellInstances===true){
        if(['FP-Seed-1','FP-Irregular-1','FP-Tissue-2','FP-Culture-1','FP-Broad-1'].includes(obj.cellMethod))out.cellMethod=obj.cellMethod
        for(const k of ['cellCaution','cellOmitted','cellHandled','cellSecondary','pointHandled','cellChosen','cellAutomatic','cellReshaped']){
          if(Number.isSafeInteger(obj[k])&&obj[k]>=0&&obj[k]<=16777216)out[k]=obj[k]
        }
        for(const k of ['cellGlare','cellRankLearned','pointAvailable','cellBroadOption'])if(typeof obj[k]==='boolean')out[k]=obj[k]
      }
    }
  }
  if(supports(out.version,8)&&out.params.mode==='IF'){
    if(typeof obj.irregularFallback==='boolean')out.irregularFallback=obj.irregularFallback
    if(typeof obj.irregularCells==='boolean')out.irregularCells=obj.irregularCells
    if(obj.irregularCells===true&&/^\d{1,7}$/.test(obj.summary?.seedWithoutCore))out.summary.seedWithoutCore=String(obj.summary.seedWithoutCore)
    for(const key of ['priorityCount','deferredCount']){
      if(Number.isSafeInteger(obj[key])&&obj[key]>=0&&obj[key]<=(supports(out.version,9)?24:12))out[key]=obj[key]
    }
  }
  if(supports(out.version,7)&&out.params.mode==='IF'){
    for(const key of ['boundaryCount','boundaryKeeps']){
      if(Number.isSafeInteger(obj[key])&&obj[key]>=0)out[key]=obj[key]
    }
    if(obj.visionModel==='FP-GuardC-1')out.visionModel=obj.visionModel
    if(['整细胞 · 弱边复核','整细胞 + Otsu · 弱边复核','Otsu · 弱边复核'].includes(obj.summary?.selectedMethod))out.summary.selectedMethod=obj.summary.selectedMethod
  }
  if(supports(out.version,6)){
    if(typeof obj.experimentActive==='boolean')out.experimentActive=obj.experimentActive
    if(out.params.mode==='IF'){
      if(obj.visionModel==='FP-WeakC-1')out.visionModel=obj.visionModel
      for(const key of ['cellInstances','instanceExperience'])if(typeof obj[key]==='boolean')out[key]=obj[key]
      if(Number.isSafeInteger(obj.instanceEditCount)&&obj.instanceEditCount>=0)out.instanceEditCount=obj.instanceEditCount
      for(const key of ['nucleusChannel','bodyChannel','learnedSplits','learnedMerges','seedNuclei','seedWeakOnly']){
        if(/^\d{1,7}$/.test(obj.summary?.[key]))out.summary[key]=String(obj.summary[key])
      }
      if(['整细胞 · 弱边','整细胞 + Otsu · 弱边','Otsu · 弱边'].includes(obj.summary?.selectedMethod))out.summary.selectedMethod=obj.summary.selectedMethod
    }
  }
  // Do not expose segmentation data or correction features.
  // Missing values stay missing for earlier bridges and partial responses.
  if(supports(out.version,3)){
    for(const key of ['visionReady','visionBusy','flowRecording'])if(typeof obj[key]==='boolean')out[key]=obj[key]
    for(const key of ['visionPixels','learningRounds','flowSteps']){
      if(Number.isSafeInteger(obj[key])&&obj[key]>=0)out[key]=obj[key]
    }
  }
  return JSON.parse(JSON.stringify(out).replaceAll(token,'***'))
}
const fail=error=>({ok:false,error})
export async function call(input,signal){
  const problem=validate(input)
  if(problem)return fail(problem)
  signal?.throwIfAborted()
  const pair=await load()
  if(!pair)return fail(missing)
  const reading=input.action==='status'
  const body=reading?'':new URLSearchParams(input).toString()
  const headers={Authorization:'Bearer '+pair.token,Accept:'application/json',Connection:'close'}
  if(body)Object.assign(headers,{'Content-Type':'application/x-www-form-urlencoded; charset=utf-8','Content-Length':Buffer.byteLength(body)})
  const timeout=AbortSignal.timeout(reading?5500:45000)
  const stop=signal?AbortSignal.any([signal,timeout]):timeout
  try {
    // Direct loopback only. No proxy, no redirects, no arbitrary command or URI.
    const value=await new Promise((resolve,reject)=>{
      const req=request({host:'127.0.0.1',port:pair.port,path:reading?'/v1/status':'/v1/action',
        headers,agent:false,method:reading?'GET':'POST',signal:stop},res=>{
        const code=res.statusCode
        if(code===401||code===403){res.resume();return resolve(fail('连接已过期，请在 Fiji 中重新启用 DSH 连接。'))}
        if(code>=300&&code<400){res.resume();return resolve(fail('已拦截重定向，请检查本机 Fiji 连接。'))}
        let bytes=0,parts=[]
        res.on('error',reject)
        res.on('data',buf=>{
          bytes+=buf.length
          if(bytes>512*1024){res.destroy();reject(Error());return}
          parts.push(buf)
        })
        res.on('end',()=>{
          try{
            const data=clean(JSON.parse(Buffer.concat(parts).toString('utf8')),pair.token)
            resolve(code>=400&&data.ok?fail('Fiji 返回了错误状态，请刷新。'):data)
          }catch{resolve(fail('响应格式不兼容，请核对 Fiji 与 DSH 插件版本。'))}
        })
      })
      req.on('error',reject)
      req.end(body)
    })
    signal?.throwIfAborted()
    return value
  }catch{
    signal?.throwIfAborted()
    if(timeout.aborted)return fail(reading?'读取超时，请检查 Fiji 是否忙碌。':'指令超时，可能已经执行。先刷新结果，再决定是否重试。')
    return fail(reading?missing:'Fiji 连接中断，操作状态未知。请刷新核对。')
  }
}
