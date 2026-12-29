import test from 'node:test'
import assert from 'node:assert/strict'
import {createServer} from 'node:http'
import {randomUUID,randomBytes} from 'node:crypto'
import {mkdir,mkdtemp,writeFile} from 'node:fs/promises'
import {join} from 'node:path'
import {tmpdir} from 'node:os'
import {proposal,advise,consume,attach} from '../src/advice.js'

const params={mode:'IF',threshold:'otsu',low:700,high:65535,minArea:3,physical:false,expectedBits:16}
const job={id:randomUUID(),question:'过滤掉面积小于 120 像素² 的颗粒',params,
  title:'SECRET-TITLE',source:'/private/SECRET-FILE',visionPixels:24,visionMask:'SECRET-MASK',flowSteps:10,summary:{low:700,count:72,source:'SECRET-FILE',visionPixels:24,mask:'SECRET-BITMAP'},warnings:['SECRET-FILE 可能漏检']}
const patch={answer:'预览保留面积至少 120 像素² 的颗粒。',action:'preview',minArea:120}
function fake(answers,fn){
 return {agentDefaultModel:{currentSelection:()=>({model:'test',provider:'fake'})},llm:{
   async prepareCall(route){assert.equal(route.model,'test');return {config:{},
     async *stream(params){
       fn(params)
       yield {type:'block-end',block:{type:'text',text:answers}}
       yield {type:'finish',reason:{kind:'stop'}}
     }
   }}
 }}
}
test('DSH 模型仅获得单次输入和有限测量字段',async()=>{
 let payload
 assert.deepEqual(await advise(fake(JSON.stringify(patch),v=>payload=v),job,new AbortController().signal),patch)
 assert.equal(payload.messages.length,1)
 assert.equal(payload.tools,undefined)
 assert.doesNotMatch(JSON.stringify(payload),/SECRET|visionPixels|flowSteps|private\//)
 assert.equal(JSON.parse(payload.messages[0].content[0].text).summary.count,72)
 const missing=await advise(undefined,job,new AbortController().signal)
 assert.equal(missing.action,'none')
 assert.match(missing.answer,/默认模型/)
})
test('IF 自动前景只提供实际结构通道，定量通道独立，建议不能改任一通道',async()=>{
 async function read(structureChannel,mode='IF'){
    let payload
    const fixture={...job,params:{...params,mode,channel:2},summary:{channel:'2',structureChannel}}
    await advise(fake(JSON.stringify(patch),v=>payload=v),fixture,new AbortController().signal)
    assert.match(payload.system,/不要将结构通道当成定量通道/)
    return JSON.parse(payload.messages[0].content[0].text).summary
 }
 assert.deepEqual(await read('1'),{channel:2,structureChannel:1})
 assert.deepEqual(await read(2),{channel:2,structureChannel:2})
 for(const value of ['file.tif',null,0,-1,1.2,1025,undefined,false,{},[]])
   assert.deepEqual(await read(value),{channel:2})
 assert.deepEqual(await read(1,'WB'),{channel:2})
 for(const key of ['channel','structureChannel'])
    assert.equal(proposal(JSON.stringify({...patch,[key]:3}),params).action,'none')
})
test('动作仅限本模式白名单，未知命令、越界和跨模式修改 fail closed',()=>{
 for(const v of [{action:'vision'},{action:'showVision'},{action:'showFlow'},{action:'learn'},{action:'shell'},{action:'detect'},{action:'preview',channel:2},{action:'preview',lanes:8},
                {action:'preview',low:3},{action:'preview',threshold:'fixed',low:99999},{action:'preview',threshold:'bad'},
                {action:'preview',minArea:-2},{action:'suggest',file:'d:/1.tif'},{action:'preview',minArea:3,token:'secret'}]){
    const result=proposal(JSON.stringify({answer:'更改',...v}),params)
    assert.equal(result.action,'none',JSON.stringify(v));assert.equal(Object.keys(result).length,2)
 }
 for(const act of ['undo','foreground','suggest']){
    assert.equal(proposal(JSON.stringify({answer:'请核对',action:act}),params).action,act)
 }
 for(const t of ['li','triangle','review','otsu']){
   assert.equal(proposal(JSON.stringify({answer:'核对',action:'preview',threshold:t}),params).threshold,t)
 }
 assert.equal(proposal(JSON.stringify({answer:'重新识别条带',action:'detect'}),{mode:'WB'}).action,'detect')
 assert.equal(proposal('not JSON',params).action,'none')
 assert.equal(proposal('{"answer":"<html>foo","action":"undo"}',params).action,'none')
})
test('后台只认领同机已确认 UUID，结果只返回建议，不走预览执行口',async t=>{
 const home=await mkdtemp(join(tmpdir(),'fijipilot-'))
 const dirKey=process.platform==='win32'?'USERPROFILE':'HOME'
 const old=process.env[dirKey];process.env[dirKey]=home
 t.after(()=>{if(old===undefined)delete process.env[dirKey];else process.env[dirKey]=old})
 const dir=join(home,'.imagelens')
 await mkdir(dir)
 const seen=new Set(), ctrl=new AbortController()
 let calls=0,steps=[],result
 const token=randomBytes(32).toString('hex')
 const model=fake(JSON.stringify(patch),()=>{calls++})
 const srv=createServer(async(req,res)=>{
     let payload='';for await(const c of req)payload+=c
     assert.equal(req.headers.authorization,'Bearer '+token)
     const body=Object.fromEntries(new URLSearchParams(payload))
     steps.push(req.url)
     if(req.url==='/v1/advice/claim'){
       assert.equal(body.client,'fijipilot');return res.end(JSON.stringify({ok:true,job}))
     }
     result=body;res.end('{"ok":true}')
 })
 await new Promise(done=>srv.listen(0,'127.0.0.1',done))
 t.after(()=>srv.close())
 await writeFile(join(dir,'bridge.properties'),'endpoint=http://127.0.0.1:'+srv.address().port+'\ntoken='+token)
 const use=()=>consume(()=>model,seen,ctrl.signal)
 await use();assert.equal(calls,0)
 await writeFile(join(dir,'advice.pending'),'bad marker');await use();assert.equal(steps.length,0)
 await writeFile(join(dir,'advice.pending'),job.id+'\n');await use();await use()
 assert.equal(calls,1)
 assert.deepEqual(steps,['/v1/advice/claim','/v1/advice/result'])
 assert.deepEqual(result,{id:job.id,...patch,minArea:'120'})
})
test('插件关闭时停止后台任务',()=>{
 let cleanup,detached=false
 attach({inject:(_,f)=>{const off=f({});off();detached=true},effect:init=>{cleanup=init()}})
 cleanup()
 assert.ok(detached)
})

test('核区操作仅说明 Fiji 路径，不授权新模型动作',async()=>{
  let payload
  const response={answer:'请在 Fiji 的视觉分割页选择实图核区。',action:'none'}
  const input={...job,visionModel:'FP-Nuclear-1',params:{...params,splitTouching:true},question:'如何选择实图核区并分开粘连核？'}
  assert.deepEqual(await advise(fake(JSON.stringify(response),r=>payload=r),input,new AbortController().signal),response)
  assert.match(payload.system,/实图核区/)
  assert.doesNotMatch(JSON.stringify(payload.messages),/splitTouching|visionModel|FP-Nuclear/)
  assert.match(payload.system,/粘连核/)
  for(const key of ['model','nuclei','touchingNuclei','splitTouching','visionModel'])
    assert.equal(proposal(JSON.stringify({...patch,[key]:true}),params).action,'none')
})

test('整细胞模式只解释覆盖率且不提供修改动作',async()=>{
  for(const current of [true,false]){
    let body
    const j={...job,params:{...job.params,cellInstances:current},
      summary:{...job.summary,instanceSeparation:current?'':'cells',positivePercent:'19.82',positiveArea:143,
        positivePixels:105,positiveMean:'7',thresholdArea:156,pairChannel:3,pairMeanB:2,seedNuclei:5}}
    const res=await advise(fake(JSON.stringify(patch),v=>body=JSON.parse(v.messages[0].content[0].text)),j,new AbortController().signal)
    assert.equal(res.action,'none')
    assert.equal(body.params.cellInstances,true)
    assert.deepEqual(body.summary,{count:72,cellPercent:19.82,cellArea:143,cellPixels:105,cellMean:7})
    assert.doesNotMatch(JSON.stringify(body),/SECRET|minArea|threshold|positive|pairMeanB|seedNuclei/)
  }
})

test('亮膜未定不代入 0，保留人工补入后的测量',async()=>{
  for(const count of ['0','','2']){
    let body
    const j={...job,summary:{...job.summary,instanceSeparation:'cells',membraneCountStatus:'unresolved',count,
      positivePercent:'0',positiveArea:'0',positiveMean:'0',positivePixels:'0'}}
    const res=await advise(fake(JSON.stringify(patch),v=>body=JSON.parse(v.messages[0].content[0].text)),j,new AbortController().signal)
    assert.equal(res.action,'none')
    assert.equal(body.params.countUnresolved,count==='2'?undefined:true)
    assert.equal(body.summary.count,count==='2'?2:undefined)
    assert.equal(body.summary.cellMean,count==='2'?0:undefined)
    assert.doesNotMatch(JSON.stringify(body),/membraneCountStatus|SECRET/)
  }
})

test('小核及外扩仅提供核区指标，拒绝模型参数修改',async()=>{
  for(const [radius,area] of [[0,'nucleus'],['2','nucleusPlusRim'],['SECRET!','nuclearRegionUnspecified']]){
    let body
    const j={...job,params:{...job.params,cellInstances:true},summary:{...job.summary,
      instanceSeparation:'nuclear_regions',seedAlgorithm:'FP-Compact-1',nuclearRimPx:radius,
      positivePercent:'19.82',positiveArea:143,positivePixels:105,positiveMean:'7',thresholdArea:156,
      pairChannel:3,pairMeanB:2,seedNuclei:5,experimentName:'SECRET-ID',seedRimConflicts:5,originalZ:21}}
    const res=await advise(fake(JSON.stringify(patch),v=>body=JSON.parse(v.messages[0].content[0].text)),j,new AbortController().signal)
    assert.equal(res.action,'none')
    assert.equal(body.params.measurementRegion,area)
    assert.equal(body.params.nuclearRimPx,area==='nuclearRegionUnspecified'?undefined:+radius)
    assert.deepEqual(body.summary,{count:72,regionPercent:19.82,regionArea:143,regionPixels:105,regionMean:7})
    assert.doesNotMatch(JSON.stringify(body),/SECRET|threshold|positive|pairMeanB|seedNuclei|cellArea|cellMean|originalZ|seedRim/)
  }
})

test('IF 原值状态只传已知类别，恒定读数不建议自动改阈值',async()=>{
  for(const state of ['all_zero','constant','single_pixel','varied','private-level','constructor',['all_zero']]){
    let data
    const event={...job,summary:{...job.summary,signalState:state,pairSignalStateB:'all_zero',zeroObjects:7,signalMax:1327}}
    const q=await advise(fake(JSON.stringify(patch),a=>data=JSON.parse(a.messages[0].content[0].text)),event,new AbortController().signal)
    const valid=['all_zero','constant','single_pixel','varied'].includes(state)
    assert.equal(data.summary.signalState,valid?state:undefined)
    assert.equal(data.summary.pairSignalStateB,undefined)
    assert.equal(data.summary.zeroObjects,undefined)
    assert.equal(data.summary.signalMax,undefined)
    if(valid&&state!=='varied'){
      assert.equal(q.action,'none')
      assert.equal(q.minArea,undefined)
      assert.match(q.answer,/原始读数/)
    }else assert.deepEqual(q,patch)
  }
})
