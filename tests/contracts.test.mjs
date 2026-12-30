import {test} from 'node:test'
import assert from 'node:assert/strict'
import {createServer} from 'node:http'
import {mkdtemp,mkdir,writeFile} from 'node:fs/promises'
import {tmpdir} from 'node:os'
import {join} from 'node:path'
import {pairing,call} from '../src/bridge.js'
import {validate,actions,supports} from '../src/contract.js'
import {apply,tool} from '../index.js'
const token='d'.repeat(64)
test('pairing allows strictly one loopback destination only',()=>{
  const payload=host=>'endpoint='+host+'\ntoken='+token
  assert.deepEqual(pairing(payload('http\\://127.0.0.1\\:39000')),{port:39000,token})
  for(const host of ['https://127.0.0.1:3333','http://127.0.0.1:99999','http://localhost:9999','http://127.0.0.1:9000/xx','http://192.168.1.2:9000','http://127.0.0.1:3000\nendpoint=http://127.0.0.1:3001']){
    assert.equal(pairing(payload(host)),null)
  }
})
test('strict action and value validation',()=>{
  for(const action of actions) {
    let obj={action}
    if(!['status','focus'].includes(action)){
      assert.ok(validate(obj));obj.revision=12
      if(['bind','demo'].includes(action))obj.mode='IF'
      if(action==='bind')obj.imageId=-3
    }
    assert.equal(validate(obj),'')
  }
  for(const x of [{url:'http://example.com'},{action:'run'},{low:1,high:0},{low:NaN},{minArea:-1},{dark:'false'},{rows:3},{lanes:2.1},{channel:0},{threshold:'guess'}])
    assert.ok(validate({action:'preview',revision:2,...x}))
})
test('DSH advertises one tool, one skill, matching RPC',async()=>{
  let factory,reg,host
  apply({tools:{register:t=>assert.equal(t,tool)},skills:{registerProvider:x=>factory=x},inject(_,f){f({provide:(key,value)=>host=value,typert:{register:v=>reg=v}})}})
  const skill=factory(), c=(await skill.list()).candidates[0]
  assert.equal(c.name,'fijipilot')
  assert.match((await skill.get(c)).content,/revision/)
  assert.equal(reg.invocations[0].service,host.typertRemote.serviceKey)
  assert.equal(JSON.parse(await host.run('{"action":"bad"}')).ok,false)
})
test('full host request, latest state, sanitized tools, redirects and cancellation',async t=>{
  const base=await mkdtemp(join(tmpdir(),'il-pair-'))
  const key=process.platform==='win32'?'USERPROFILE':'HOME'
  const original=process.env[key];process.env[key]=base
  t.after(()=>{if(original===undefined)delete process.env[key];else process.env[key]=original})
  await mkdir(join(base,'.imagelens'))
  assert.equal((await call({action:'status'})).ok,false)
  let codes=[],redirect=false,n=0,extra={}
  const local=createServer(async(req,res)=>{
    n++;let body='';for await(const c of req)body+=c
    codes.push([req.method,req.url,req.headers.authorization,body])
    if(redirect){res.writeHead(302,{Location:'/other'});return res.end()}
    if(body.includes('revision=2')){res.writeHead(400);return res.end('{"ok":false,"error":"版本不符"}')}
    res.end(JSON.stringify({ok:true,revision:3,images:[{id:-7,title:'secret.tif'}],title:'secret.tif',imageId:-7,summary:{count:'3'},phase:token,params:{mode:'IF',channel:2},token,...extra}))
  })
  await new Promise(r=>local.listen(0,'127.0.0.1',r))
  t.after(()=>local.close())
  await writeFile(join(base,'.imagelens','bridge.properties'),'endpoint=http://127.0.0.1:'+local.address().port+'\ntoken='+token)
  const s=await call({action:'status'})
  assert.equal(s.title,'secret.tif');assert.ok(!JSON.stringify(s).includes(token))
  assert.deepEqual(codes[0],['GET','/v1/status','Bearer '+token,''])
  const a=await tool.execute({action:'preview',revision:3,minArea:4})
  assert.deepEqual(codes[1],['POST','/v1/action','Bearer '+token,'action=preview&revision=3&minArea=4'])
  assert.ok(!a.includes('secret.tif')&&!a.includes(token)&&a.includes('count'))
  assert.equal((await call({action:'preview',revision:2})).error,'版本不符')
  assert.ok(!('visionReady' in s))
  extra={version:'0.3.0',visionReady:true,visionBusy:false,visionPixels:480,learningRounds:3,flowSteps:4,flowRecording:true,
    summary:{count:3,mask:'SECRET-BITMAP'},bitmap:'SECRET-BITMAP',visionData:'SECRET-BITMAP',flowScript:'SECRET-SCRIPT'}
  for(const action of ['vision','showVision','showFlow']){
    const answer=await tool.execute({action,revision:3})
    assert.doesNotMatch(answer,/SECRET|bitmap|flowScript|mask|visionData/)
    const update=JSON.parse(answer)
    for(const k of ['visionReady','visionBusy','visionPixels','learningRounds','flowSteps','flowRecording'])assert.equal(update[k],extra[k])
    assert.equal(codes.at(-1)[3],'action='+action+'&revision=3')
  }
  const invalid=await tool.execute({action:'vision',revision:3,accept:true})
  assert.equal(JSON.parse(invalid).ok,false)
  Object.assign(extra,{visionReady:'yes',visionBusy:null,visionPixels:-1,learningRounds:1.5,flowSteps:[],flowRecording:1})
  const malformed=await call({action:'status'})
  for(const k of ['visionReady','visionBusy','visionPixels','learningRounds','flowSteps','flowRecording'])assert.ok(!(k in malformed))
  Object.assign(extra,{version:'0.2.0',visionReady:true,flowSteps:2})
  const old=await call({action:'status'})
  assert.ok(!('visionReady' in old)&&!('flowSteps' in old))
  for(const [version,mode,m,t,available] of [
      ['0.4.0','IF','FP-Nuclear-1',true,true],
      ['0.4.0','IF','FP-BrightNet-1',false,true],
      ['0.4.0','IF','private/model',1,false],
      ['0.4.0','WB','FP-Nuclear-1',true,false],
      ['0.3.0','IF','FP-Nuclear-1',true,false]]){
    Object.assign(extra,{version,visionModel:m,params:{mode,splitTouching:t}})
    const info=await call({action:'status'})
    assert.equal(info.visionModel,available?m:undefined)
    assert.equal(info.params.splitTouching,available?t:undefined)
  }
  Object.assign(extra,{version:'0.5.0',visionModel:'FP-AutoC-1',visionReview:12,countReview:3,params:{mode:'IF',dense:true,splitTouching:true}})
  const qc=await call({action:'status'})
  assert.equal(qc.visionModel,'FP-AutoC-1')
  assert.equal(qc.params.dense,true)
  assert.equal(qc.visionReview,12)
  assert.equal(qc.countReview,3)
  Object.assign(extra,{version:'0.6.0',visionModel:'FP-WeakC-1',experimentActive:true,experimentName:'private-name',cellInstances:true,instanceEditCount:2,instanceExperience:false,summary:{seedWeakOnly:'7',instanceVersion:'private-tag'}})
  const fresh=await call({action:'status'})
  assert.equal(fresh.cellInstances,true)
  assert.equal(fresh.experimentActive,true)
  assert.equal(fresh.instanceEditCount,2)
  assert.equal(fresh.visionModel,'FP-WeakC-1')
  assert.equal(fresh.summary.seedWeakOnly,'7')
  assert.ok(!JSON.stringify(fresh).includes('private-'))
  assert.equal(validate({action:'showPersonal',revision:1}),'')
  assert.ok(validate({action:'showPersonal',revision:1,learn:true}))
  assert.equal(validate({action:'showBoundaries',revision:1}),'')
  assert.ok(validate({action:'showBoundaries'}))
  assert.ok(validate({action:'showBoundaries',revision:1,accept:true}))
  Object.assign(extra,{version:'0.8.0',priorityCount:3,deferredCount:5,irregularCells:true,visionModel:'FP-GuardC-1',boundaryCount:4,boundaryKeeps:1,boundaryDetails:'private-hints',summary:{selectedMethod:'整细胞 · 弱边复核',seedWithoutCore:'4'}})
  const active=await call({action:'status'})
  assert.equal(active.priorityCount,3)
  assert.equal(active.deferredCount,5)
  assert.equal(active.irregularCells,true)
  assert.equal(active.summary.seedWithoutCore,'4')
  assert.equal(active.boundaryCount,4)
  assert.equal(active.boundaryKeeps,1)
  assert.equal(active.summary.selectedMethod,'整细胞 · 弱边复核')
  assert.equal(active.visionModel,'FP-GuardC-1')
  assert.ok(!JSON.stringify(active).includes('private-'))
  Object.assign(extra,{version:'0.9.0',surveyBlocks:6,surveyReviewed:1,checkedObjects:2,surveyActive:true,pairAvailable:true,countAvailable:true,blotOpen:false,cellMethod:'FP-Tissue-2',cellCaution:34,
    cellOmitted:18,cellGlare:true,cellHandled:19,cellRankLearned:false,pointDraft:true,draftKind:'split',pointAvailable:true,pointHandled:2,cellAutomatic:4,cellChosen:2,cellReshaped:3,pointMarkers:["private-marker"],deferredCount:22,countReview:241,reviewExperience:true,
    summary:{count:'9',positivePercent:12.5,positiveArea:63,thresholdArea:110,pairChannel:2,pairPearson:'-0.81',pairCountA:'private-class',mean:'private-title',selectedMethod:'实图核区',areaUnit:'custom-private'},
    phase:'private-sample',title:'a'.repeat(130)+token,warnings:['private-name 建议复核']})
  const live=await call({action:'status'})
  for(const key of ['surveyBlocks','surveyReviewed','checkedObjects','surveyActive','countAvailable','blotOpen','cellMethod','cellCaution','cellOmitted','cellGlare','cellHandled','cellRankLearned','pointDraft','draftKind','pointAvailable','pointHandled','cellAutomatic','cellChosen','cellReshaped','deferredCount','countReview'])assert.equal(live[key],extra[key])
  assert.ok(!live.title.includes(token.slice(0,12)))
  const model=JSON.parse(await tool.execute({action:'status'}))
  assert.equal(model.reviewExperience,true)
  assert.equal(model.pointDraft,true)
  assert.equal(model.pointHandled,2)
  assert.ok(!('pointMarkers' in live||'pointMarkers' in model))
  assert.equal(model.summary.count,'9')
  assert.equal(model.summary.cellPercent,'12.5')
  assert.equal(model.summary.cellArea,'63')
  assert.ok(!('positivePercent' in model.summary||'thresholdArea' in model.summary||'minArea' in model.params))
  assert.ok(live.pairAvailable&&live.summary.pairChannel==='2'&&live.summary.pairPearson==='-0.81')
  assert.ok(!('pairCountA' in live.summary||'pairPearson' in model.summary))
  assert.equal(validate({action:'showPair',revision:5}),'')
  assert.ok(validate({action:'showPair',revision:5,channel:2}))
  assert.equal(model.warningCount,1)
  assert.doesNotMatch(JSON.stringify(model),/secret|private|phase|warnings|title|experimentName/)
  for(const kind of ['box','comparison','trial','brush','private-draft']){
    extra.draftKind=kind
    const detail=await call({action:'status'})
    const reduced=JSON.parse(await tool.execute({action:'status'}))
    assert.equal(detail.draftKind,kind==='private-draft'?undefined:kind)
    assert.equal(reduced.draftKind,kind==='private-draft'?undefined:'outline')
  }
  const previous=extra.summary
  extra.summary={...previous,signalState:'all_zero',signalMin:0,signalMax:'0',zeroObjects:'9',ceilingObjects:'0',pairZeroObjectsB:'4',pairMinimumB:'private-level',pairSignalStateB:'varied'}
  const previewQC=await call({action:'status'})
  assert.equal(previewQC.summary.signalState,'all_zero')
  assert.equal(previewQC.summary.zeroObjects,'9')
  assert.equal(previewQC.summary.ceilingObjects,'0')
  assert.equal(previewQC.summary.pairZeroObjectsB,'4')
  assert.equal(previewQC.summary.pairSignalStateB,'varied')
  assert.equal(previewQC.summary.pairMinimumB,undefined)
  const agentQC=JSON.parse(await tool.execute({action:'status'}))
  assert.equal(agentQC.summary.signalState,'all_zero')
  for(const k of ['pairSignalStateB','signalMin','signalMax','zeroObjects','ceilingObjects','pairZeroObjectsB'])assert.equal(agentQC.summary[k],undefined)
  for(const state of ['private-level','constructor','__proto__',['all_zero'],500,null]){
    extra.summary={...previous,signalState:state,pairSignalStateB:state,ceilingObjects:['4']}
    const unsafe=await call({action:'status'})
    for(const key of ['signalState','pairSignalStateB','ceilingObjects'])assert.equal(unsafe.summary[key],undefined)
  }
  extra.summary=previous
  extra.draftKind='split'
  const beforeCompact={...extra}
  const nuclearCodes=['FP-Compact-1','FP-Section-1','FP-Mosaic-1','FP-Scales-1']
  for(const nuclearCode of nuclearCodes)for(const [radius,area] of [['0','nucleus'],['2','nucleusPlusRim'],['private-radius','nuclearRegionUnspecified']]){
    Object.assign(extra,{version:'0.9.1',cellMethod:nuclearCode,cellOmitted:7,cellCaution:6,
      summary:{...extra.summary,nuclearRimPx:radius,nucleusChannel:7,bodyChannel:7,seedRimConflicts:'21',mosaicFirstLook:'3',mosaicReviewFirst:radius==='0'?'5':radius==='2'?'8':['4'],imageEdgeCount:radius==='0'?'4':radius==='2'?'10':['4'],
        sourceCopy:'uint16_exact_at_creation',originalZ:'2',originalT:'1',originalChannels:'7',
        acceptedRimConflicts:'-11',reallocatedRimPixels:'private-diagnostic'}})
    const current=await call({action:'status'})
    assert.equal(current.summary.originalZ,'2')
    assert.equal(current.summary.seedRimConflicts,'21')
    assert.equal(current.summary.mosaicFirstLook,nuclearCode==='FP-Mosaic-1'?'3':undefined)
    assert.equal(current.summary.imageEdgeCount,radius==='0'?'4':undefined)
    assert.equal(current.summary.mosaicReviewFirst,nuclearCode==='FP-Mosaic-1'&&radius==='0'?'5':undefined)
    assert.ok(!('bodyChannel' in current.summary||'reallocatedRimPixels' in current.summary||'acceptedRimConflicts' in current.summary))
    const nuclear=JSON.parse(await tool.execute({action:'status'}))
    assert.equal(nuclear.version,'0.9.1')
    assert.equal(nuclear.cellMethod,nuclearCode)
    assert.equal(nuclear.params.measurementRegion,area)
    assert.equal(nuclear.params.nuclearRimPx,area==='nuclearRegionUnspecified'?undefined:+radius)
    assert.equal(nuclear.summary.regionArea,'63')
    assert.equal(nuclear.summary.regionPercent,'12.5')
    for(const key of ['imageEdgeCount','mosaicReviewFirst','mosaicFirstLook'])assert.equal(nuclear.summary[key],current.summary[key])
    assert.doesNotMatch(JSON.stringify(nuclear),/cellArea|cellPercent|positivePercent|private-|originalZ|bodyChannel/)
  }
  for(const mapping of ['linear_uint16','exact_uint16','private-guess']){
    const prev={...extra}
    Object.assign(extra,{params:{mode:'IF',channel:1,expectedBits:32},summary:{nuclearInput:mapping,
      intensitySource:'raw_float32',measuredRawMin:'private-bounds',nuclearRimPx:'0'}})
    const localReply=await call({action:'status'})
    const reduced=JSON.parse(await tool.execute({action:'status'}))
    assert.equal(localReply.params.expectedBits,32)
    assert.equal(localReply.summary.nuclearInput,mapping.startsWith('private-')?undefined:mapping)
    assert.equal(reduced.params.intensitySource,mapping.startsWith('private-')?undefined:'raw_float32')
    assert.doesNotMatch(JSON.stringify([localReply.summary,reduced]),/private-bounds|private-guess/)
    assert.ok(validate({action:'preview',revision:3,expectedBits:32}))
    delete extra.params
    Object.assign(extra,prev)
  }
  Object.assign(extra,beforeCompact)
  Object.assign(extra,{version:'0.9.1',cellMethod:'FP-proSPC-1',irregularCells:true,cellInstances:true})
  assert.equal((await call({action:'status'})).cellMethod,'FP-proSPC-1')
  const pairedCodes=['FP-proSPC-1','FP-Seed-1','FP-Culture-1','FP-Broad-1','FP-proSPC-2','FP-U2OS-1']
  const scales=['unit_uint16','linear_uint16','exact_uint16','private-guess',['unit_uint16'],undefined]
  for(const method of pairedCodes){
    const prev={...extra}
    for(const scale of scales){
      Object.assign(extra,{cellMethod:method,params:{mode:'IF',channel:3,expectedBits:32},summary:{
        intensitySource:'raw_float32',nuclearInput:'unit_uint16',bodyInput:scale,bodyRawMin:'private-bounds',
        nuclearRawMax:'private-bounds',bodyLevelsUnit:'detector_uint16'}})
      const shown=await call({action:'status'})
      const reduced=JSON.parse(await tool.execute({action:'status'}))
      const valid=typeof scale==='string'&&!scale.startsWith('private')
      assert.equal(shown.summary.nuclearInput,valid?'unit_uint16':undefined)
      assert.equal(shown.summary.bodyInput,valid?scale:undefined)
      assert.equal(reduced.params.intensitySource,valid?'raw_float32':undefined)
      assert.doesNotMatch(JSON.stringify([shown.summary,reduced]),/private-|bodyLevelsUnit/)
      if(method==='FP-U2OS-1'){
        assert.equal(shown.cellMethod,method)
        assert.equal(reduced.cellMethod,'FP-Culture-special')
      }
      assert.doesNotMatch(JSON.stringify(reduced),/U2OS|proSPC|unit_uint16|linear_uint16|exact_uint16|bodyInput|nuclearInput/)
    }
    delete extra.params
    Object.assign(extra,prev)
  }
  {
    const prev={...extra}
    const summary={membraneChannel:'1',membraneInput:'unit_uint16',intensitySource:'raw_float32',membraneDetectorScale:'2',
      membraneCountStatus:'provisional',nuclearInput:'unit_uint16',bodyChannel:'1',seedWeakOnly:'3',count:'8',positivePercent:'17.2',membraneRawMax:'private-bounds'}
    Object.assign(extra,{version:'0.9.1',cellMethod:'FP-Membrane-1',params:{mode:'IF',channel:2,expectedBits:32},
      cellCaution:4,cellOmitted:2,reviewFirstIncluded:3,reviewFirstOmitted:1,summary})
    const display=await call({action:'status'})
    assert.equal(display.summary.membraneChannel,'1')
    assert.equal(display.summary.membraneInput,'unit_uint16')
    assert.equal(display.summary.membraneDetectorScale,'2')
    assert.equal(display.reviewFirstIncluded,3)
    assert.equal(display.reviewFirstOmitted,1)
    assert.doesNotMatch(JSON.stringify(display.summary),/bodyChannel|nuclearInput|seedWeakOnly|private-/)
    const toolView=JSON.parse(await tool.execute({action:'status'}))
    assert.equal(toolView.cellMethod,'FP-Cell-rim')
    assert.equal(toolView.params.intensitySource,'raw_float32')
    assert.equal(toolView.summary.cellPercent,'17.2')
    assert.doesNotMatch(JSON.stringify(toolView),/bodyChannel|nuclearInput|membraneInput|membraneDetector|private-/)
    for(const state of ['unresolved','no_supported_proposal'])for(const missing of ['0','',undefined]){
      if(missing===undefined)delete summary.count
      else summary.count=missing
      summary.membraneCountStatus=state
      const empty=JSON.parse(await tool.execute({action:'status'}))
      assert.equal(empty.countUnresolved,true)
      assert.equal(empty.summary.count,undefined)
      assert.equal(empty.summary.cellPercent,undefined)
    }
    summary.count='1'
    const manual=await call({action:'status'})
    assert.equal(manual.countUnresolved,undefined)
    assert.equal(manual.summary.count,'1')
    for(const key of Object.keys(extra))delete extra[key]
    Object.assign(extra,prev)
  }
  const beforeMarker=n
  const preMarkerSummary={...extra}
  Object.assign(extra,{cellMethod:'FP-proSPC-2',cellCaution:7,cellOmitted:5,reviewFirstIncluded:3,reviewFirstOmitted:2})
  const localMarker=await call({action:'status'})
  assert.equal(localMarker.cellMethod,'FP-proSPC-2')
  assert.equal(localMarker.reviewFirstIncluded,3)
  assert.equal(localMarker.reviewFirstOmitted,2)
  const general=JSON.parse(await tool.execute({action:'status'}))
  assert.equal(general.cellMethod,'FP-Tissue-special')
  assert.equal(general.version,'0.9.1')
  assert.doesNotMatch(JSON.stringify(general),/proSPC|reviewFirst/i)
  extra.reviewFirstIncluded=8
  extra.reviewFirstOmitted=-1
  const forgedTotal=await call({action:'status'})
  assert.ok(!('reviewFirstIncluded' in forgedTotal||'reviewFirstOmitted' in forgedTotal))
  delete extra.reviewFirstIncluded
  delete extra.reviewFirstOmitted
  Object.assign(extra,preMarkerSummary)
  extra.cellMethod='FP-proSPC-2-raw'
  assert.equal((await call({action:'status'})).cellMethod,undefined)
  assert.equal(n-beforeMarker,4)
  extra.cellMethod='FP-proSPC-1'
  const pilot=JSON.parse(await tool.execute({action:'status'}))
  assert.equal(pilot.cellMethod,'FP-Tissue-special')
  assert.doesNotMatch(JSON.stringify(pilot),/prospc|private-/i)
  assert.equal(pilot.summary.cellPercent,'12.5')
  {
    const prev={...extra}
    const query={action:'status'},startCalls=n
    Object.assign(extra,{priorityCount:4,deferredCount:12,evidenceChecked:15,evidenceLimited:6,contactPixels:['private-boundary'],guardScore:.07})
    assert.equal((await call(query)).evidenceChecked,undefined)
    extra.cellMethod='FP-Culture-1'
    const pending=await call(query), summaryOnly=JSON.parse(await tool.execute(query))
    for(const info of [pending,summaryOnly]){
      assert.equal(info.evidenceChecked,15)
      assert.equal(info.evidenceLimited,6)
      assert.doesNotMatch(JSON.stringify(info),/contactPixels|private-boundary|guardScore/)
    }
    for(const [evidenceChecked,evidenceLimited] of [[0,0],[17,1],[NaN,0],[8,9],[2.2,2],[2,-1],[1,"1"],["x",1],[10,1.5]]){
      Object.assign(extra,{evidenceChecked,evidenceLimited})
      const check=await call(query)
      assert.ok(!('evidenceChecked' in check||'evidenceLimited' in check))
    }
    Object.assign(extra,{evidenceChecked:16,evidenceLimited:0})
    assert.equal((await call(query)).evidenceLimited,0)
    assert.equal(n-startCalls,1+2+9+1) // excluded tissue, two valid, nine malformed and one zero warning
    for(const key of Object.keys(extra))if(!(key in prev))delete extra[key]
    Object.assign(extra,prev)
  }
  Object.assign(extra,beforeCompact)
  Object.assign(extra,{surveyBlocks:2,surveyReviewed:4,checkedObjects:'sampleName',surveyActive:'yes',cellMethod:'private-model',cellHandled:-1,countAvailable:1,blotOpen:'yes',cellGlare:1,cellOmitted:0.1,cellRankLearned:'true',deferredCount:25,pointDraft:'true',draftKind:'private-kind',pointAvailable:1,pointHandled:0.5,cellChosen:-1,cellAutomatic:null,cellReshaped:'4'})
  const noLeak=await call({action:'status'})
  for(const k of ['surveyBlocks','surveyReviewed','checkedObjects','surveyActive','cellMethod','cellHandled','countAvailable','blotOpen','cellGlare','cellOmitted','cellRankLearned','deferredCount','pointDraft','draftKind','pointAvailable','pointHandled','cellChosen','cellAutomatic','cellReshaped'])assert.ok(!(k in noLeak))
  Object.assign(extra,{params:{mode:'WB'},cellInstances:true,blotOpen:true,countAvailable:true,cellMethod:'FP-Culture-1'})
  const wb=await call({action:'status'})
  assert.equal(wb.blotOpen,true)
  {
    const start=n
    const review={pending:9,confirmed:2,skipped:1,excluded:1,flagged:7,samePlane:true,saved:false,exporting:false}
    Object.assign(extra,{peakReview:true,peakProgress:{...review,roi:'private-y',sample:'private-code',integrals:[303]}})
    const query={action:'status'}
    const ok=await call(query)
    assert.equal(ok.peakReview,true)
    assert.deepEqual(ok.peakProgress,review)
    assert.deepEqual(JSON.parse(await tool.execute(query)),{ok:true,revision:3,blotOpen:true,peakReview:true})
    const malformed=[{pending:-1},{pending:'9'},{pending:125},{excluded:140},{flagged:355},{confirmed:2.1},
      {samePlane:'yes'},{saved:true},{exporting:true},{pending:0,confirmed:0,skipped:0}]
    for(const problem of malformed){
      extra.peakProgress={...review,...problem}
      const reply=await call(query)
      assert.equal(reply.peakReview,true)
      assert.equal(reply.peakProgress,undefined)
    }
    extra.peakProgress={...review,pending:0,confirmed:10,skipped:2,saved:true,flagged:0}
    assert.equal((await call(query)).peakProgress.saved,true)
    extra.blotOpen=false
    assert.equal((await call(query)).peakReview,undefined)
    extra.blotOpen=true
    delete extra.peakProgress;delete extra.peakReview
    assert.equal(n-start,14)
    extra.wbPlaceholder=true
    const provisional=JSON.parse(await tool.execute(query))
    assert.equal(provisional.wbPlaceholder,true)
    assert.deepEqual(provisional.summary,{})
    delete extra.wbPlaceholder
  }
  assert.ok(!('pairAvailable' in wb||'pairChannel' in wb.summary||'countAvailable' in wb||'cellMethod' in wb||'cellInstances' in wb))
  {
    // Local-only preview. The model never receives these per-band integrals.
    const prior=n
    extra={version:'0.9.2',simpleView:true,params:{mode:'WB',lanes:3,rows:1},wbNet:['612.3','','-1.7E-4']}
    const visible=await call({action:'status'})
    assert.equal(visible.simpleView,true)
    assert.deepEqual(visible.wbNet,extra.wbNet)
    const model=JSON.parse(await tool.execute({action:'status'}))
    assert.ok(!('wbNet' in model||'simpleView' in model||JSON.stringify(model).includes('612.3')))
    for(const v of [['1'],['1','2','NaN'],['1','2','private'],['1','2',{}],['1','2','1e800']]){
      extra.wbNet=v
      assert.equal((await call({action:'status'})).wbNet,undefined)
    }
    extra.wbNet=['1','2','3']
    extra.wbPlaceholder=true
    assert.equal((await call({action:'status'})).wbNet,undefined)
    extra.wbPlaceholder=false;extra.params.rows=2
    assert.equal((await call({action:'status'})).wbNet,undefined)
    assert.equal(n-prior,9)
  }
  redirect=true
  assert.equal((await call({action:'status'})).ok,false)
  await assert.rejects(call({action:'status'},AbortSignal.abort()))
  assert.equal(n,9+21+pairedCodes.length*scales.length*2+nuclearCodes.length*3*2+2*3+2*5+2+2+6+13+14+1+4+(2+2*3+1)) // includes four checks on local vs. tool marker names and queue totals
})
test('0.3 supports only versioned local candidate requests and opening tabs',()=>{
  for(const v of ['0.3.0','0.10.1','1.0.0'])assert.equal(supports(v,3),true)
  for(const v of ['0.2.0','0.1.0',null,'test'])assert.equal(supports(v,3),false)
  for(const action of ['vision','showVision','showFlow']){
    assert.ok(tool.parameters.properties.action.enum.includes(action))
    assert.ok(validate({action}))
    assert.ok(validate({action,revision:5,mode:'IF'}))
    assert.ok(validate({action,revision:5,confirm:true}))
    assert.equal(validate({action,revision:5}),'')
  }
  for(const action of ['learn','train','accept','applyVision','saveVision','runFlow','recordFlow','batch','export'])
    assert.ok(validate({action,revision:5}))
})

test('0.4 guidance preserves local-only model selection and touching-nucleus controls',()=>{
  assert.ok(supports('0.4.0',4))
  for(const version of ['0.3.0','0.3.9',null,undefined,''])assert.ok(!supports(version,4))
  assert.match(tool.description,/select the model in Fiji/)
  for(const key of ['model','visionModel','nuclei','splitNuclei','touchingNuclei','splitTouching','accept']){
    for(const action of ['preview','vision','showVision'])assert.ok(validate({action,revision:4,[key]:true}))
  }
  assert.equal(validate({action:'preview',revision:4,watershed:true}),'')
  assert.equal(validate({action:'showVision',revision:4}),'')
})
