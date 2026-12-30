import React,{useState,useRef,useEffect} from 'react'
import {fields,validate,supports,signalStates} from './contract.js'
import css from './style.css'
import {Assistant} from './assistant.jsx'
const nuclearRegions=method=>method==='FP-Compact-1'||method==='FP-Section-1'||method==='FP-Mosaic-1'||method==='FP-Scales-1'
export function Mark({size=20}){
  return <svg aria-hidden="true" width={size} height={size} viewBox="0 0 24 24" fill="none"
    stroke="currentColor" strokeWidth="2" strokeLinecap="round">
    <circle cx="10.5" cy="10.5" r="6.6"/><path d="m15.6 15.6 5 5"/><path strokeWidth="3" d="M8.5 10.5h4"/>
  </svg>
}
function AssayIcon({wb}){
  return <svg className="il-assay" aria-hidden="true" width="90" height="56" viewBox="0 0 96 62">
    <rect width="96" height="62" rx="12" fill="#e6f3ff"/>
    {wb?<>{[10,31,52,73].map((x,i)=><g key={i}>
      <rect x={x} y={18+i%2} width="14" height="5" rx="2.4" fill="#1665bb" opacity={[.61,.86,.42,.95][i]}/>
      <rect x={x-1} y="39" width="15" height="5" rx="2.4" fill="#448bce" opacity=".85"/>
    </g>)}<rect x="48" y="13" width="22" height="15" rx="2" stroke="#1076da" strokeWidth="1.7" fill="none"/></>:
    <>{[[21,18,10],[35,44,12],[54,18,12],[68,42,10],[82,13,6],[10,43,5]].map(([x,y,r],i)=>
      <g key={i} transform={'translate('+x+' '+y+') rotate('+(i*33)+')'}>
        <ellipse rx={r*1.13} ry={r*.77} fill="#91d7ff" stroke="#4eb5f7" strokeWidth="1.1"/>
        <ellipse rx={r*.48} ry={r*.32} fill="#176cbd"/><circle cx={r*.65} r="1.65" fill="#fff"/>
      </g>)}</>}
  </svg>
}
function LinkArt(){
  return <svg className="il-linkart" aria-hidden="true" width="224" height="82" viewBox="0 0 224 82">
    <rect x="12" y="12" width="76" height="59" fill="#e0efff" rx="12"/>
    <rect x="12" y="8" width="76" height="59" fill="#fff" stroke="#accff1" rx="12"/>
    <path d="M12 24h76" stroke="#c5def6"/>
    {[22,30,38].map(x=><circle key={x} cx={x} cy="16" r="2.25" fill="#7fbaed"/>)}
    {[23,38,53,68].map((x,i)=><rect key={i} x={x} y={43+i%2} width="11" height="5" rx="2.5"
      fill="#1665bb" opacity={[.61,.84,.3,.96][i]}/>)}
    <rect x="50" y="37" width="17" height="16" stroke="#1585ea" rx="2" fill="none" strokeWidth="1.5"/>
    <path d="M89 39h50" stroke="#7cafe6" strokeDasharray="4 4" strokeWidth="2"/>
    <circle cx="114" cy="39" r="9" fill="#d7ebff" stroke="#fff" strokeWidth="3"/>
    <path d="M111 39h6m-2-2 2 2-2 2" stroke="#0965bf" fill="none" strokeLinecap="round" strokeLinejoin="round"/>
    <rect x="140" y="10" width="68" height="60" fill="#d5eaff" rx="14"/>
    <rect x="140" y="7" width="68" height="60" fill="#1675cf" rx="14"/>
    <g fill="none" strokeWidth="4" strokeLinecap="round"><circle cx="171" cy="34" r="13" stroke="white"/>
      <path d="m181 44 8 8" stroke="#fff"/><path d="M167 34h8" stroke="#b1ebff" strokeWidth="6"/></g>
  </svg>
}
function Connect({rpc,retry,busy,error}){
  return <section className="il-start">
    <LinkArt/>
    <h2>连接本机 Fiji</h2>
    <ol>
      <li>在 Fiji 依次打开 <b>Plugins → FijiPilot → FijiPilot Assistant</b>。</li>
      <li>点助手右上角的 <b>连接 DSH</b>，本页会自动连接。</li>
    </ol>
    {error&&!error.startsWith('尚未连接')&&<p role="alert" className="il-alert">{error}</p>}
    <button className="il-primary" type="button" disabled={busy} onClick={retry}>{busy?'正在检查…':'检查连接'}</button>
    <details className="il-install"><summary>在 Fiji 里找不到助手？</summary><Assistant rpc={rpc}/></details>
  </section>
}
function BandChart({values,ratio}){
  if(!values?.length)return null
  const numbers=values.map(v=>v==null||String(v).trim()===''||!Number.isFinite(+v)?null:+v)
  const peak=Math.max(0,...numbers.map(v=>v??0))
  const format=v=>v===null?'—':Math.abs(v)>=1e8?Number(v).toExponential(2):
    v.toLocaleString('zh-CN',{maximumFractionDigits:ratio?4:2})
  return <div className="il-plot"><div className="il-line">
    <strong>{ratio?'目标与内参比值':'净灰度'}</strong><small>{ratio?'空值需复核':'背景扣除后 · 未归一化'}</small></div>
    <div className="il-chart" tabIndex="0" role="group" aria-label={ratio?'各泳道比值':'每条带净灰度'}>
      {numbers.map((v,i)=><div key={i} className={v===null||v<=0?'il-bar il-checkbar':'il-bar'}
        title={(ratio?'泳道 ':'T')+(i+1)+'  '+(v===null?'未定义':values[i])}>
        <span>{format(v)}</span><i><b style={{height:v!==null&&v>0?(v/peak*100)+'%':'2px'}}/></i>
        <small>{ratio?'#':'T'}{i+1}</small>
      </div>)}
    </div>
  </div>
}

function Overview({data,run,busy,dirty,change}){
  const wb=data.params.mode==='WB',s=data.summary||{},cell=data.cellInstances
  const paired=wb&&+s.rows===2,nuclear=cell&&nuclearRegions(data.cellMethod)
  const hasSource=data.images.some(it=>it.id===data.imageId)
  const row=wb?[
    ['泳道',s.lanes],['条带排数',s.rows],['信号',data.params.dark?'暗带':'亮带']]:
    [[nuclear?'核区':cell?'细胞':'颗粒',s.count],[cell?'覆盖率':'阳性面积率',s.positivePercent,'%'],[cell?'区内均值':'平均强度',cell?s.positiveMean:s.mean]]
  const n=data.warnings.length
  return <section className="il-overview">
    <div className="il-source">
      <AssayIcon wb={wb}/>
      <div><small>{wb?'WB 条带':'IF 荧光'} · {data.recording?'正在记录':'测量预览'}</small>
        <h3 title={data.title}>{data.title||'当前图像'}</h3></div>
      {!cell&&!data.pointDraft&&!data.surveyActive&&<button type="button" disabled={dirty} onClick={change}>换图</button>}
    </div>
    {!hasSource&&<p className="il-alert">原图已关闭或不在列表中。当前显示绑定时的快照。</p>}
    {data.wbPlaceholder?<div className="il-alert" role="status">未找到可靠的横带，暂不显示定量。在 Fiji 直接拖框补带，或点「框一排」重试。</div>:
      data.countUnresolved?<p className="il-alert">未得到可靠轮廓，计数待核对。</p>:<>
        <dl className="il-numbers">{row.map(([label,value,unit],i)=><div key={label}>
          <dt>{label}</dt><dd title={String(value??'')}>{value==null||value===''?'—':
            (wb&&i===2?value:short(value)+(unit||''))}</dd></div>)}</dl>
        {wb&&<BandChart ratio={paired} values={paired?s.ratios?.split(/\s*\/\s*/):data.wbNet}/>}
      </>}
    {n>0&&<details className="il-notes"><summary>需复核 {n} 项<span>{data.warnings[0]}</span></summary>
      <ul>{data.warnings.map((item,i)=><li key={i}>{item}</li>)}</ul></details>}
    {cell&&<small>覆盖率取自分割轮廓。请在 Fiji 复核弱信号和相邻区域，不能据此推断阳性细胞比例。</small>}
    {!cell&&<div className="il-finish">
      <p>{data.simpleView?(wb?'在图上拖框，确认背景后导出。':'拖出测量区，滑动阈值查看结果。'):'回到 Fiji 核对选区并导出。'}</p>
      <button type="button" className="il-primary" onClick={()=>run({action:'focus'})}>
        {data.simpleView?(wb?'到 Fiji 调框':'到 Fiji 调阈值'):'返回 Fiji'} ↗</button>
    </div>}
    {cell&&<ReviewActions data={data} run={run} disabled={busy||dirty}/>}
  </section>
}
const captions={channel:'通道序号',low:'下限',high:'上限',minArea:'最小颗粒面积',physical:'采用标尺面积',watershed:'分水岭分离',excludeEdge:'排除边缘',lanes:'泳道数',rows:'条带排数',boxW:'框宽 · px',boxH:'框高 · px',dark:'暗带亮底',gap:'背景间距 · px'}
const methods={otsu:'Otsu',triangle:'Triangle',li:'Li'}
const stats={signalState:'测量区像素',signalMin:'原始最小值',signalMax:'原始最大值',zeroPixels:'零值像素数',ceilingPixels:'达上限像素数',flatObjects:'非零恒定对象数',zeroObjects:'全零对象数',ceilingObjects:'含上限值对象数',pairSignalStateB:'B 像素状态',pairZeroPixelsB:'B 零值像素数',pairMinimumB:'B 最小值',pairPeakB:'B 最大值',pairClippedB:'B 达上限像素数',pairZeroObjectsB:'B 全零对象数',pairFlatObjectsB:'B 非零恒定对象数',pairCeilingObjectsB:'B 含上限值对象数',pairChannel:'同区通道 B',pairLowA:'A 阳性下限',pairLowB:'B 阳性下限',pairMeanB:'ROI 中 B 均值',pairBothPercent:'双阳性像素占比',pairPearson:'Pearson r',pairTM1:'Manders tM1',pairTM2:'Manders tM2',pairMinPercent:'对象阳性占比下限',pairCountA:'A 阳性对象',pairCountB:'B 阳性对象',pairCountBoth:'双阳性对象',membraneChannel:'膜通道',nucleusChannel:'核通道',bodyChannel:'胞质通道',learnedSplits:'建议拆分',learnedMerges:'建议合并',seedNuclei:'核候选',seedWeakOnly:'弱信号核候选',sectionCount:'切片核候选数',nuclearCount:'小核候选数',regionCount:'核周估计区数',regionArea:'区域覆盖面积',regionPercent:'区域覆盖率',regionMean:'区内平均强度',nuclearRimPx:'含核外扩 px',cellCount:'整细胞数',cellPercent:'细胞覆盖率',cellMean:'细胞区均值',cellArea:'细胞覆盖面积',channel:'定量通道 C',structureChannel:'前景结构通道 C',z:'层面 Z',t:'时间点 T',backgroundMethod:'背景方式',removedSmall:'面积过滤数',removedEdge:'排除边缘数',roiPixels:'ROI 像素',roiArea:'ROI 面积',mean:'区域平均强度',rawSum:'区域积分',backgroundMean:'背景均值',correctedMean:'校正平均强度',ctcf:'校正积分',low:'实际下限',high:'实际上限',thresholdPixels:'阈值像素',thresholdArea:'阈值面积',thresholdPercent:'阈值面积率',positivePixels:'保留像素',positiveArea:'筛选后面积',positivePercent:'筛选后面积率',positiveMean:'阳性区均值',count:'颗粒数',lanes:'泳道数',rows:'条带排数',ratios:'各泳道比值',areaUnit:'面积单位'}
function short(v){
  if(!v?.trim()||!Number.isFinite(+v))return v||'—'
  const n=Number(v)
  return n!==0&&Math.abs(n)<.0001?n.toExponential(3):String(+n.toFixed(4))
}
function NumberList({pairs}){
  if(!pairs.length)return null
  return <dl>{pairs.map(([key,v])=><div key={key}><dt>{stats[key]||key}</dt>
    <dd title={v}>{key==='signalState'||key==='pairSignalStateB'?signalStates[v]||'—':key==='backgroundMethod'?v==='none'?'未扣除':'手绘背景':short(v)}
    {key.endsWith('Percent')&&v&&!isNaN(Number(v))?'%':''}</dd>
  </div>)}</dl>
}
function LaneChart({text}){
  if(!text)return null
  const lanes=text.split(/\s*\/\s*/)
  const scale=Math.max(.0001,...lanes.map(v=>+v||0))
  return <div className="il-lanes"><strong>各泳道比值</strong>
    {lanes.map((v,i)=><div className="il-lane" key={i} title={v}>
      <span>#{i+1}</span>
      <i><b style={{width:Math.max(0,(+v||0)/scale*100)+'%'}}/></i>
      <strong>{short(v)}</strong>
    </div>)}
  </div>
}
const draftNames={brush:'局部修边草稿',split:'双点试分',outline:'点选轮廓',comparison:'对照轮廓',box:'粗框试画',trial:'疑点试画'}
function ReviewActions({data,run,disabled}){
  if(!supports(data.version,9))return null
  const wb=data.params.mode==='WB'
  if(!wb&&!data.cellInstances)return null
  const draft=data.pointDraft
  const nuclei=nuclearRegions(data.cellMethod)
  const paired=nuclei&&data.summary?.nuclearRimPx==='0'
  const label=draft?(draftNames[data.draftKind]||'轮廓草稿')+'尚未确认':
    wb?(data.blotOpen?'整膜复核窗口已打开':'整膜需要查漏带或逐道核对？'):
    data.countUnresolved?'亮膜定位暂未得出计数':(nuclei?'核区域':'整细胞')+'复核'
  return <section aria-label="在 Fiji 继续" className={'il-reviewbar il-line'+(draft?' il-pending':'')}>
    <div>
      <strong>{label}</strong>
      <small>{draft?'当前计数和强度保持不变。请回到 Fiji 修改、采纳或放弃。':
        wb?disabled?'请先更新或放弃参数草稿。':'整膜扫描单独核定，不覆盖当前预览。':
        data.countUnresolved?'请回到 Fiji 确认原始通道、明暗方向和断膜。暂不能判为空视野。':
        '本图锁定 · 已计入待核 '+(data.cellCaution??'—')+' 个 · 可能漏检 '+(data.cellOmitted??'—')+' 处'+(paired?data.cellMethod==='FP-Mosaic-1'?' · 可核对中心分歧':' · 可对照两种核分割':'')+'。换图请在 Fiji 用「用当前图」。'}</small>
    </div>
    <div className="il-controls">
      {wb?<button className="il-primary" disabled={disabled} onClick={()=>run({action:'showMembrane'})}>{data.blotOpen?'返回整膜窗口 ↗':'整膜扫描与查漏 ↗'}</button>:<>
        {data.countAvailable&&<button className="il-primary" disabled={disabled||data.visionBusy} onClick={()=>run({action:'showCountReview'})}>{draft?'返回复核草稿 ↗':'逐个复核 ↗'}</button>}
        <button disabled={disabled||data.visionBusy||draft} onClick={()=>run({action:'showBoundaries'})}>打开分合建议 ↗</button>
      </>}
    </div>
  </section>
}
function LocalTools({data,run,disabled}){
  if(!supports(data.version,3))return null
  const imageIF=data.params.mode==='IF'&&!!data.imageId
  const rim=data.cellMethod==='FP-Membrane-1'
  const current={'FP-Membrane-1':'亮膜整细胞 · 试用','FP-U2OS-1':'U2OS 双通道 · 试用','FP-Scales-1':'多尺度组织核 · 试用','FP-proSPC-2':'肺组织 proSPC 2 · 非商业试用','FP-proSPC-1':'肺组织 proSPC · 非商业试用','FP-Compact-1':'密集小核 · 试用','FP-Section-1':'切片亮核 · 试用','FP-Mosaic-1':'DAPI 组织核 · 试用','FP-Tissue-2':'稀疏组织 · 仅非商业','FP-Culture-1':'培养细胞','FP-Broad-1':'宽胞质','FP-Seed-1':'常规核引导','FP-Irregular-1':'旧版组织 · 仅非商业'}[data.cellMethod]
  const pixels=data.visionPixels?.toLocaleString('zh-CN')
  const selected={'FP-BrightNet-1':'通用亮区','FP-Nuclear-1':'实图核区','FP-Cell-1':'整细胞','FP-AutoC-1':'自动 · 整细胞','FP-AutoN-1':'自动 · 核区','FP-WeakC-1':'弱信号 · 胞质','FP-GuardC-1':'弱边复核 · 胞质'}[data.visionModel]
  return <fieldset className={'il-wide il-local'+(imageIF&&!data.cellInstances?' il-three':'')} disabled={disabled}>
    {supports(data.version,6)&&<section>
      <div className="il-line"><h3>个人模型</h3><span className="il-note">{data.experimentActive?'已选实验':'未选实验'}</span></div>
      {data.cellInstances&&nuclearRegions(data.cellMethod)&&<p>核 C{data.summary?.nucleusChannel} · 测量 C{data.params.channel} · {data.summary?.nuclearRimPx==='0'?'仅核':'含核外扩 '+(data.summary?.nuclearRimPx??'—')+' px'} · {data.summary?.count??'—'} 个区域。请核对粘连和暗核。</p>}
      {data.cellInstances&&data.summary?.imageEdgeCount!=null&&<p>计入的轮廓中，触边 {data.summary.imageEdgeCount} 个，图内 {Number(data.summary.count)-Number(data.summary.imageEdgeCount)} 个。触边可能截断，可在 Fiji「计数复核 → 触边与查漏」筛选疑点。</p>}
      {data.cellInstances&&data.cellMethod==='FP-Mosaic-1'&&data.summary?.mosaicFirstLook!=null&&data.summary?.mosaicReviewFirst!=null&&Number(data.summary.mosaicFirstLook)+Number(data.summary.mosaicReviewFirst)>0&&<p>建议先查已计入的 {data.summary.mosaicReviewFirst} 处和未计入的 {data.summary.mosaicFirstLook} 处。其余位置仍可能漏核或误分。</p>}
      {rim&&<p>膜 C{data.summary?.membraneChannel??'—'} · 测量 C{data.params.channel} · {data.countUnresolved?'暂无可靠计数':'暂计 '+(data.summary?.count??'—')+' 个轮廓'}</p>}
      {data.cellInstances&&!rim&&!nuclearRegions(data.cellMethod)&&<p>核 C{data.summary?.nucleusChannel} · 胞质 C{data.summary?.bodyChannel} · 测量 C{data.params.channel}，整细胞 {data.summary?.count??'—'} 个，疑点 {data.countReview??'—'} 处</p>}
      {imageIF&&data.cellInstances&&supports(data.version,9)&&<>
        <div className="il-checkline">
          <strong>{current||'核引导'}</strong><span>{data.cellRankLearned?'按个人反馈排序':'按图像证据排序'}</span>
          <dl>
            <div><dt>已计入待核</dt><dd>{data.cellCaution??'—'}</dd></div>
            <div><dt>可能漏检</dt><dd>{data.cellOmitted??'—'}</dd></div>
            <div><dt>本图已处理</dt><dd>{data.cellHandled??'—'}</dd></div>
          </dl>
        </div>
        {data.cellBroadOption&&<div className="il-alert">本图也符合宽胞质特征。在「逐个复核」点「比较宽胞质」核对两种轮廓。</div>}
        {data.cellGlare&&<div className="il-alert">核通道有大片过曝，请在 Fiji 查看标记，核实是否适合计数。</div>}
        {rim&&<small>仅用于亮膜暗心图。{data.summary?.membraneDetectorScale==='2'?'定位副本按两倍采样，灰度和面积取自原图。':''}检查断膜、局部空隙和粘连。分合只标位置，需手工核定。</small>}
        {data.cellMethod==='FP-U2OS-1'&&<small>适用范围为与训练图相似的 Hoechst 与 EGFP-Galectin-3 配对图。请逐块查漏，尤其是边缘和核不明显的细胞。另可在 Fiji 和宽胞质法比较。</small>}
        {data.cellMethod==='FP-Scales-1'&&<small>单通道 DAPI 切片试用。请检查暗核和粘连。可以在 Fiji 比较两种组织核轮廓，计数需单独确认。</small>}
        {data.cellMethod==='FP-proSPC-2'&&<small>仅限配对 DAPI 与 proSPC 的稀疏肺组织。请逐块核对弱阳性、无明显核和不规则轮廓。漏检候选未计入。可在未提示区域点击目标试画，分合只提示位置。</small>}
      {['FP-proSPC-2','FP-U2OS-1','FP-Scales-1','FP-Membrane-1'].includes(data.cellMethod)&&data.reviewFirstIncluded!=null&&data.reviewFirstOmitted!=null&&(
        data.reviewFirstIncluded+data.reviewFirstOmitted>0
          ? <small>在 Fiji 点「下一优先项」先看{[data.reviewFirstIncluded>0&&('已计入的 '+data.reviewFirstIncluded+' 个'),data.reviewFirstOmitted>0&&('未计入的 '+data.reviewFirstOmitted+' 处')].filter(Boolean).join('和')}。其余疑点仍需检查。</small>
          : <small>当前没有优先项。{data.cellCaution+data.cellOmitted>0?'请在 Fiji 点「下个疑点」继续核对。':'请逐块检查原图，确认没有漏检。'}</small>
      )}
      {data.cellMethod==='FP-proSPC-1'&&<small>仅用于 DAPI 与 proSPC 配对的稀疏肺组织。请逐块核对弱信号和不规则轮廓。在 Fiji 可与「组织＋弱标记补查」比较。</small>}
        {data.cellSecondary!==undefined&&<small>弱标记补查初始 {data.cellSecondary} 处 · 可能包括背景或碎片，仅供逐个核对。</small>}
        {data.cellAutomatic!==undefined&&data.cellChosen!==undefined&&data.cellReshaped!==undefined&&<small>当前编号中，自动计入 {data.cellAutomatic} 个，人工纳入或改画 {data.cellChosen} 个，人工分合后 {data.cellReshaped} 个。</small>}
        {!data.pointDraft&&<>
          {nuclearRegions(data.cellMethod)
            ?<small>查漏候选尚未计入。可在 Fiji 对照核和测量图，逐个复核、排除或改画。{Number(data.summary?.seedRimConflicts)>0?'初始 '+data.summary.seedRimConflicts+' 处与外扩区相交，补入前请核对重新分配的范围。':''}</small>
            :rim?<small>漏检候选尚未计入。请对照膜与测量图，核定、排除、手绘或点选补入。</small>
            :<small>漏检候选尚未计入。在 Fiji 对照核、胞质和叠加图，可确认、排除、重画或手动补入。</small>}
          {data.pointAvailable&&<small>点选辅助{data.pointHandled>0?' · 已确认 '+data.pointHandled+' 次':''}。在「逐个复核」选疑点，点「疑点试画」比较两种轮廓，也可自己点目标、点邻居排除。点缩略图核对面积与灰度后再决定。</small>}
        </>}
      </>}
      {imageIF&&data.pointDraft&&(!data.cellInstances||!supports(data.version,9))&&<div role="status" className="il-alert">Fiji 中的{draftNames[data.draftKind]||'轮廓草稿'}尚未确认，计数和强度保留上次结果。</div>}
      {imageIF&&data.surveyBlocks>0&&<small>已查看 {data.surveyReviewed} / {data.surveyBlocks} 块，单独核定 {data.checkedObjects} 个对象。主表保留全部编号。</small>}
      {imageIF&&data.countAvailable&&!data.pointDraft&&<small>在 Fiji 用「逐块查漏」核对没有提示的区域。点进轮廓，再点「核定」可另存人工核定子集。一个轮廓包住两个{nuclearRegions(data.cellMethod)?'核':'细胞'}时，可各点一个中心，用「双点试分」预览分界。</small>}
      {imageIF?<small>手工分合 {data.instanceEditCount??0} 次{data.reviewExperience?' · 经验仅用于复核排序':data.instanceExperience?' · 已应用分合经验':''}。请在 Fiji 复核并决定是否学习。</small>:<small>在 Fiji 选择实验。WB 请打开整膜扫描，调整后确认学习。</small>}
      <div className="il-controls"><button disabled={data.visionBusy||data.pointDraft} onClick={()=>run({action:'showPersonal'})}>{imageIF?'核引导与个人模型 ↗':'WB 个人模型 ↗'}</button>
        {imageIF&&data.pairAvailable&&supports(data.version,9)&&<button disabled={data.pointDraft} onClick={()=>run({action:'showPair'})}>同区双通道 ↗</button>}
        {imageIF&&!data.cellInstances&&data.countAvailable&&supports(data.version,9)&&<button disabled={data.visionBusy} onClick={()=>run({action:'showCountReview'})}>{data.pointDraft?'返回复核草稿 ↗':'逐个复核 ↗'}</button>}
        {imageIF&&(!data.cellInstances||!supports(data.version,9))&&supports(data.version,7)&&<button disabled={data.visionBusy||data.pointDraft} onClick={()=>run({action:'showBoundaries'})}>打开分合建议 ↗</button>}
      </div>
      {!imageIF&&data.params.mode==='WB'&&supports(data.version,9)&&<small>在整膜窗口点「单带复查」，逐处核对补框、替换或忽略。也可用「弱峰线索」找漏带。「整排查漏」按上样表逐道核对。点「像素对照」看极值与背景。「泳道曲线」逐道选峰并另存峰表。逐道采纳、保留或微调后，点「学习本排」确认才写入本地实验。</small>}
      {imageIF&&supports(data.version,8)&&<small>{data.irregularFallback?'已回退原核引导。':data.irregularCells?'不规则胞质 · 弱核或无核 '+(data.summary?.seedWithoutCore??'—')+' 个。':''}分合建议优先 {data.priorityCount??'—'} 处 · 备查 {data.deferredCount??'—'} 处 · 保留 {data.boundaryKeeps??'—'} 处。在 Fiji 查找边界，优先级只表示复核顺序。{rim||data.cellMethod==='FP-proSPC-2'?'点「看模拟」只对照分法。需要修改时请手绘或点选。':'先看原图，点「看备选」再决定是否修正。'}勾选「显示备查」可核对其他位置。跳过不学习。{nuclearRegions(data.cellMethod)&&data.cellMethod!=='FP-Scales-1'&&data.summary?.nuclearRimPx==='0'?data.cellMethod==='FP-Mosaic-1'?'仅核时可选「核对中心分歧」。同一核模型改变中心设置后的分合只列备查。':'仅核时可选「对照两种核分割」。拆分分歧只列备查。':''}</small>}
      {imageIF&&data.evidenceChecked>0&&<small>待复核位置中，已评估 {data.evidenceChecked} 处的分合依据，{data.evidenceLimited} 处依据有限。可在 Fiji「复核清单与排序依据」筛选并对照局部信号。未提示的位置也需核实。</small>}
      {imageIF&&!supports(data.version,8)&&supports(data.version,7)&&<small>待看 {data.boundaryCount??'—'} 处 · 本图保留原状 {data.boundaryKeeps??'—'} 处。在 Fiji 查找建议，确认后才会修改。跳过不参与学习。</small>}
    </section>}
    {imageIF&&!data.cellInstances&&!data.surveyActive&&<section>
      <div className="il-line">
        <h3>视觉分割</h3>
        <span className="il-note">本机分割 · 已学习 {data.learningRounds??'—'} 轮</span>
      </div>
      {supports(data.version,4)&&<div className="il-line il-nuclear-state">
        <span>Fiji 所选模型 · {selected??'未报告'}</span>
        <span>粘连核 · {data.params.splitTouching===true?'开启':data.params.splitTouching===false?'关闭':'未报告'}</span>
      </div>}
      {supports(data.version,5)&&<div className="il-line il-nuclear-state">
        <span>分割疑点 {data.visionReview??'—'} 处 · 计数疑点 {data.countReview??'—'} 处</span>
        <span>密集核 · {data.params.dense===true?'开启':data.params.dense===false?'关闭':'未报告'}</span>
      </div>}
      {supports(data.version,5)&&data.summary?.selectedMethod&&<small>已采纳的方法 · {data.summary.selectedMethod}</small>}
      <p aria-live="polite">{data.visionBusy?<strong>正在生成 · 稍后在 Fiji 查看或刷新</strong>:data.visionReady?<strong>候选已生成 · {pixels??'—'} 像素</strong>:'暂无候选 · 发起后请稍候，面板会自动刷新'}</p>
      <small>{data.visionReady?'候选像素数仅供核对。请在 Fiji 修正并采纳，或清除候选后再生成。':'按 Fiji 当前设置生成候选。请在 Fiji 复核边界，手绘补入或排除后再采纳。'}</small>
      <div className="il-controls">
        <button disabled={data.visionBusy||data.visionReady} onClick={()=>run({action:'vision'})}>{data.visionBusy?'正在生成…':data.visionReady?'候选待处理':'生成视觉候选'}</button>
        <button disabled={data.visionBusy} onClick={()=>run({action:'showVision'})}>打开视觉分割 ↗</button>
      </div>
      {supports(data.version,4)&&<details className="il-nuclei">
        <summary>在 Fiji 选择「实图核区」</summary>
        <p>点「打开视觉分割」，在 Fiji 的「分割模型」中将默认的「通用亮区」切换到「实图核区」。该模型用于亮核荧光。核对结构通道，再点「整图识别」。</p>
        <p>检查边界后点「采纳为分析区」。相邻细胞核难分开时，在「分析」页勾选「粘连核」，会自动开启分水岭。请复核漏分和过度分割。</p>
        {supports(data.version,5)&&<p>也可按目标选择「自动 · 核区」或「自动 · 整细胞」。橙框提示分歧和边界疑点。用「下个疑点」定位，用典型目标和背景学习，换图验证。密集区可在「计数复核」中用线分开、多点合并。</p>}
        <small>DSH 无法切换分割模型或勾选「粘连核」。候选像素数与保留颗粒数不能直接解释为细胞数。</small>
      </details>}
    </section>}
    <section>
      <div className="il-line">
        <h3>工作流</h3>
        <span className={'il-state'+(data.flowRecording?' il-on':'')}>{data.flowRecording?'录制中':data.flowRecording===false?'未录制':'状态未知'} · {data.flowSteps??'—'} 步</span>
      </div>
      <p><small>在 Fiji 录制和复用步骤。打开页面不会执行工作流。</small></p>
      <div className="il-controls"><button disabled={data.pointDraft} onClick={()=>run({action:'showFlow'})}>打开工作流 ↗</button></div>
    </section>
  </fieldset>
}
function Output({data}){
  if(data.wbPlaceholder)return <section className="il-box il-results"><h3>等待核对 WB 布局</h3>
    <p>未检测到可靠的横带。请回到 Fiji 手动框选或框出一排重新识别。</p>
    <p className="il-alert">尚无定量结果。</p></section>
  const s=data?.summary||{}
  const core=['count','positivePercent','thresholdPercent','positiveArea','mean','positiveMean','roiArea','areaUnit','lanes','rows','channel','structureChannel','z','t']
  const main=core.filter(k=>Object.hasOwn(s,k)&&(!Object.hasOwn(s,'count')||!['channel','z','t'].includes(k)||k==='channel'&&Object.hasOwn(s,'structureChannel'))).map(k=>[k,s[k]])
  if(data.cellInstances&&nuclearRegions(data.cellMethod)){
    main.splice(0,main.length,[s.nuclearRimPx==='0'?(data.cellMethod==='FP-Compact-1'?'nuclearCount':'sectionCount'):'regionCount',s.count],['regionPercent',s.positivePercent],['regionMean',s.positiveMean],['regionArea',s.positiveArea],['areaUnit',s.areaUnit],['channel',s.channel])
  }else if(data.cellInstances){
    main.splice(0,main.length,['cellCount',s.count],['cellPercent',s.positivePercent],['cellMean',s.positiveMean],['cellArea',s.positiveArea],['areaUnit',s.areaUnit],['channel',s.channel])
  }
  const pair=Object.entries(s).filter(([k])=>k.startsWith('pair'))
  const locationScale=x=>x==='unit_uint16'?'按 0–1 映射':x==='linear_uint16'?'按单图最小、最大值映射':'等值整数'
  const extras=Object.entries(s).filter(([k])=>!k.startsWith('pair')&&!(data.cellInstances&&['count','positivePercent','positiveMean','positiveArea','positivePixels','thresholdPercent','thresholdArea','thresholdPixels','low','high','removedSmall','removedEdge'].includes(k))&&!['mode','dark','ratios','intensitySource','nuclearInput','bodyInput','membraneInput','membraneDetectorScale','membraneCountStatus','originalZ','originalT','originalChannels','seedRimConflicts','acceptedRimConflicts','reallocatedRimPixels','reallocatedRimNeighbours',...Object.keys(methods)].includes(k)&&!main.some(([x])=>x===k))
  const roi=data.roiCount?'ROI × '+data.roiCount:'整图'
  return <section className={'il-box il-results'+(data.cellInstances||data.surveyActive?' il-wide':'')}>
    <div className="il-line"><h3>测量预览</h3>{data.imageId!==0&&<span className="il-note">{roi}</span>}</div>
    {data.phase&&<p>{data.phase}</p>}
    {data.warnings.length>0&&<ul aria-label="测量注意事项" className="il-alert il-warnings">{data.warnings.map((w,i)=><li key={i}>{w}</li>)}</ul>}
    {data.countUnresolved?<p role="status" className="il-alert">自动定位没有得到可靠轮廓，计数未定。请在 Fiji 逐块复核，不能据此判断没有细胞。</p>:<NumberList pairs={main}/>}
    {s.signalState&&s.zeroObjects!=null&&Number(s.count)>0&&(Number(s.zeroObjects)>0||Number(s.ceilingObjects)>0)&&<small>原始测量像素 · {s.count} 个对象中，{s.zeroObjects} 个全零{s.ceilingObjects!=null&&s.ceilingObjects!==''?'，'+s.ceilingObjects+' 个含位深上限值':''}。全零仍有测量值，不能据此判定阴性。</small>}
    {s.intensitySource==='raw_float32'&&<small>荧光均值与积分使用原始 32 位读数，保留小数与负值。定位使用 16 位副本，{s.membraneInput?'膜通道'+locationScale(s.membraneInput):'核通道'+locationScale(s.nuclearInput)}{s.bodyInput&&<>，标记通道{locationScale(s.bodyInput)}</>}。请核对弱信号和轮廓。</small>}
    {s.originalZ&&s.originalT&&s.originalChannels&&<small>读数来自原值副本。原图 32 位，Z {s.originalZ} · T {s.originalT}，保留该平面的 {s.originalChannels} 个通道。</small>}
    {nuclearRegions(data.cellMethod)&&Number(s.acceptedRimConflicts)>0&&<small>手动补入相交区域 {s.acceptedRimConflicts} 个，重分 {s.reallocatedRimPixels??'—'} 个像素，涉及 {s.reallocatedRimNeighbours??'—'} 个自动对象。请复核新的读数。</small>}
    {data.cellInstances&&nuclearRegions(data.cellMethod)&&<small>{s.nuclearRimPx==='0'?'当前只计核区域，不能据此推断细胞总数或阳性比例。':'外扩时按最近的核分区，未检测细胞膜。不能直接作为整细胞面积或阳性比例。'}</small>}
    {data.cellInstances&&!nuclearRegions(data.cellMethod)&&<small>覆盖率是整细胞轮廓占分析区域的比例。请核查漏检和误分，不能据此推断阳性细胞比例。</small>}
    <LaneChart text={s.ratios}/>
    {pair.length>0&&<details open><summary>双通道 · C{s.channel} 与 C{s.pairChannel}</summary><NumberList pairs={pair}/>
      <small>双阳性面积按同一像素判断。双阳性对象按两路各自占比判断，像素可不重叠。未定义的值不显示。</small>
    </details>}
    {!!extras.length&&<details><summary>更多测量项 · {extras.length}</summary><NumberList pairs={extras}/></details>}
    {!main.length&&!extras.length&&<div className="il-empty">等待 Fiji 返回本次测量。<br/>手动编辑后请先读取当前选区。</div>}
    {!data.cellInstances&&s.thresholdPercent!=null&&<small>阈值面积率按原始阈值计算，筛选后面积率只统计保留对象。悬停数字可查看原值。</small>}
  </section>
}
function Editor({data,draft,setDraft,run,busy}){
  const p={...data.params,...draft}, wb=p.mode==='WB'
  const edit=(k,v)=>setDraft(prev=>({...prev,[k]:v}))
  const number=k=><label key={k}>{captions[k]}<input type="number" value={p[k]??''} min={fields[k].minimum} max={fields[k].maximum} step={fields[k].type==='integer'?1:'any'} onChange={e=>edit(k,e.currentTarget.value===''?'':Number(e.currentTarget.value))}/></label>
  const check=k=><label className="il-check" key={k}><input type="checkbox" checked={Boolean(p[k])} onChange={e=>edit(k,e.currentTarget.checked)}/>{captions[k]}</label>
  const candidates=Object.keys(methods).filter(k=>data.summary?.[k]&&Number.isFinite(+data.summary[k]))
  const modern=supports(data.version,2)
  const dirty=Object.keys(draft).length>0
  const needsRebind='channel' in draft||wb&&['lanes','rows','boxW','boxH','gap'].some(k=>k in draft)
  const previewConfirm=needsRebind?'切换通道或框尺寸可能重建选区。请先保存要保留的手动修改。继续？':
    data.params.splitTouching&&draft.watershed===false?'关闭分水岭也会关闭 Fiji 中的「粘连核」。继续？':null
  return <section className="il-box">
    <div className="il-line"><h3>{wb?'WB':'IF'} 参数</h3><span className="il-note">{dirty?'草稿待预览':'来自 Fiji'} · 修订 {data.revision}</span></div>
    <p className="il-strong">{data.title||'当前图像'} · #{data.imageId}</p>
    <fieldset disabled={busy}>
      <div className="il-fields">
        {wb?['channel','lanes','rows','boxW','boxH','gap'].map(number):<>
          {number('channel')}
          <label>阈值策略<select value={p.threshold||'otsu'} onChange={e=>edit('threshold',e.currentTarget.value)}>
            <option value="otsu">逐图 Otsu</option>{modern&&<><option value="triangle">逐图 Triangle</option><option value="li">逐图 Li</option></>}<option value="fixed">固定数值</option><option value="review">逐张确认</option>
          </select></label>
          {p.threshold==='fixed'&&['low','high'].map(number)}
          {number('minArea')}
          <label>面积单位<select value={p.physical?'cal':'px'} onChange={e=>edit('physical',e.currentTarget.value==='cal')}><option value="px">像素²</option><option value="cal">μm²（需标尺）</option></select></label>
        </>}
      </div>
      <div className="il-controls">{(wb?['dark']:['watershed','excludeEdge']).map(check)}</div>
      <div className="il-controls">
        <button className="il-primary" onClick={()=>run({action:'preview',...draft},previewConfirm)}>更新预览</button>
        {wb&&<button onClick={()=>run({action:'detect',...draft},'重新定位未锁定条带，已锁定的框保持原位。继续？')}>重新定位条带</button>}
        {dirty&&<button onClick={()=>setDraft({})}>撤销草稿</button>}
      </div>
      {modern&&<div className="il-controls">
        <button disabled={dirty} onClick={()=>run({action:'suggest'},wb?'将重新估计泳道布局并更新预览。请核对目标和内参对应关系。继续？':null)}>{wb?'建议泳道布局':'比较三种阈值'}</button>
        {!wb&&<button disabled={dirty} onClick={()=>run({action:'foreground'},'生成前景候选可能更改当前分析范围。请在 Fiji 检查分母和组织边界。继续？')}>建议前景区</button>}
        <button disabled={dirty} onClick={()=>run({action:'undo'})}>撤销本图编辑</button>
      </div>}
      {modern&&!wb&&!!candidates.length&&<>
        <small>同一选区的阈值下限。点击方法可在 Fiji 预览，后续图片将逐图计算。</small>
        <div className="il-controls">{candidates.map(k=>
          <button key={k} disabled={dirty} title={data.summary[k]} onClick={()=>run({action:'preview',threshold:k})}>
            {methods[k]} ≥ {short(data.summary[k])}
          </button>)}</div>
      </>}
      <div className="il-break"/>
      <div className="il-controls">
        <button disabled={dirty} onClick={()=>run({action:'capture'})}>读取 Fiji 手动调整</button>
        <button disabled={dirty} onClick={()=>run({action:'record'})}>{data.recording?'结束记录':'开始记录'}</button>
      </div>
      <small>{dirty?'先更新预览或撤销草稿，再读取手动调整。':'简洁页松手即重算。更多工具中的手动修改可在这里读取。'}</small>
    </fieldset>
  </section>
}
function Peaks({progress,focus,busy}){
  const p=progress
  if(!p)return <section className="il-box il-peaks"><h3>WB 泳道曲线</h3>
    <p>Fiji 正在逐道核定。进度暂不可用，请返回原窗口核对。</p>
    <button className="il-primary" disabled={busy} onClick={focus}>返回泳道曲线 ↗</button></section>
  const active=p.pending+p.confirmed+p.skipped,done=active-p.pending
  const label=p.exporting?'正在检查原像素并保存…':p.saved?'当前版本已从 Fiji 导出':p.pending?'请在 Fiji 逐道核定或跳过':p.confirmed?'可在 Fiji 导出峰表':'未核定任何峰，暂无读数'
  return <section className="il-box il-peaks" aria-label="WB 泳道曲线">
    <div className="il-line"><h3>WB 泳道曲线</h3><span>已处理 {done} / {active} 道</span></div>
    <progress aria-label="已处理泳道" value={done} max={active}/>
    <div className="il-peak-counts">{[['待核',p.pending],['已核定',p.confirmed],['跳过',p.skipped],['已排除',p.excluded]].map(([name,n])=>
      <div key={name}><small>{name}</small><strong>{n}</strong></div>)}</div>
    <p role="status">{label}。{p.flagged>0&&<>有 {p.flagged} 个已选峰提示复核。返回后可点「复核疑点」。</>}</p>
    {!p.samePlane&&<p className="il-alert">整膜窗口的原图或平面与当前助手预览未对应。请在 Fiji 确认图像、通道和层面。</p>}
    <button className="il-primary" disabled={busy||p.exporting} onClick={focus}>返回泳道曲线 ↗</button>
    <small>峰表与常规 WB 结果分开。关闭泳道曲线后恢复面板。跳过和排除均不填零。</small>
  </section>
}
function Guide({wb}){
  const items=wb?[
    ['核对泳道','一排用于条带定量，两排用于配对。请按样本表核对弱带、粘连带、缺失泳道和内参顺序。'],
    ['调整位置','在 Fiji 简洁页拖动框内或边角，空白处补带。点「Fiji 原图」可在原窗口修改，Esc 退出。'],
    ['试跑并保存','核对净灰度与比值，试跑其他图片。在 Fiji 确认批量处理、导出或存为模板。']]:
    [['核对通道','用一张代表图建立预览，确认目标通道和标尺。先在 Fiji 画出分析区域。'],
    ['选择判定规则','比较 Otsu、Triangle 和 Li，选择逐图计算或固定阈值。调整颗粒筛选时，同时检查阈值面积和筛选后面积。'],
    ['试跑并保存','确认换图时如何获得 ROI，再试跑其他视野。在 Fiji 查看轮廓并保存方法。']]
  return <section className="il-box il-guide"><h3>{wb?'条带':'荧光'}分析要点</h3>
    {items.map(([a,b],i)=><div key={i}><b>0{i+1}</b><p><strong>{a}</strong>{b}</p></div>)}</section>
}
export function Panel({memory,rpc,compose}){
  const [data,set]=useState(null),[busy,loading]=useState(false),[draft,setDraft]=useState({}),[err,fail]=useState(''),[offline,disconnect]=useState(false)
  const [mode,choose]=useState(memory.mode||'WB'),[pick,select]=useState(0),[confirm,ask]=useState(null)
  const [changing,setChanging]=useState(false)
  const [text,input]=useState(memory.prompt||'')
  const ctrl=useRef(null),generation=useRef(0),local=useRef(null),polling=useRef(false)
  const dirty=Object.keys(draft).length>0, connected=data&&!offline
  // A closed target must not silently change to another image on the next poll.
  const chosen=pick?(data?.images.find(f=>f.id===pick)?.id||0):(data?.images[0]?.id||0)
  const viewing=!!(connected&&data.imageId&&data.imageId===pick&&data.params.mode===mode)
  const switching=connected&&!!data.imageId&&!viewing
  const restore=()=>{setChanging(false);choose(data.params.mode);select(data.imageId);memory.mode=data.params.mode}
  const wb=mode==='WB'
  const run=async(q,question,silent=false,accepted=false)=>{
    if(ctrl.current){
      if(silent||!polling.current)return
      ctrl.current.abort();ctrl.current=null;generation.current++
    }
    if(!accepted&&((dirty&&['bind','demo','status'].includes(q.action))||question)){
      ask({q,question:question||'刷新会丢弃尚未预览的参数。继续？'})
      return
    }
    const read=q.action==='status'
    const action=read||q.action==='focus'?q:{...q,revision:data?.revision}
    const error=validate(action)
    if(error){fail(error);return}
    const c=new AbortController()
    ctrl.current=c;polling.current=silent
    const epoch=++generation.current
    if(!silent){loading(true);fail('')}
    try{
      const ans=await rpc(action,c.signal)
      if(c.signal.aborted||epoch!==generation.current||silent&&local.current.paused)return
      if(!ans.ok)throw Error(ans.error)
      // Showing a window cannot advance the base revision of a parameter draft.
      if(q.action==='focus'&&dirty)return
      set(ans);fail('');disconnect(false)
      if(!silent&&q.action!=='focus')setDraft({})
      if(!pick&&!ans.imageId&&ans.images.length)select(ans.images[0].id)
      if((!data||ans.imageId!==data.imageId||ans.params.mode!==data.params.mode||['bind','demo'].includes(q.action))&&ans.imageId&&ans.params.mode){
        choose(ans.params.mode);select(ans.imageId);memory.mode=ans.params.mode;setChanging(false)
      }
    }catch(e){
      if(!c.signal.aborted&&epoch===generation.current&&!(silent&&local.current.paused)){
        fail(String(e?.message||'像析连接失败。')); if(read)disconnect(true)
      }
    }finally{
      if(epoch===generation.current){ctrl.current=null;if(!silent)loading(false)}
    }
  }
  local.current={run,paused:dirty||busy||!!confirm||!!err&&!offline}
  useEffect(()=>{
    run({action:'status'})
    const refresh=()=>{
      if(!document.hidden&&!local.current.paused)local.current.run({action:'status'},null,true)
    }
    const id=setInterval(refresh,2600)
    document.addEventListener('visibilitychange',refresh)
    window.addEventListener('focus',refresh)
    return ()=>{
      clearInterval(id)
      document.removeEventListener('visibilitychange',refresh)
      window.removeEventListener('focus',refresh)
      ctrl.current?.abort();ctrl.current=null;generation.current++
    }
  },[])
  const send=async()=>{
    try{await compose(text.trim());memory.prompt='';input('')}
    catch{fail('会话草稿未创建，请稍后重试。')}
  }
  const bind=q=>run(q,data?.imageId?'切换会替换当前预览。请先在 Fiji 保存要保留的修改。继续？':null)
  const disabled=busy||!!confirm
  const picker=connected&&(!viewing||changing)
  const locked=!!(data?.cellInstances||data?.pointDraft||data?.surveyActive)
  const chat=<section className="il-chat">
    <textarea disabled={!!switching} aria-label="对话草稿" rows="2" value={text}
      placeholder={viewing&&data.cellInstances?'如何复核细胞轮廓？':wb?'帮我检查当前泳道数和背景警告。':'帮我检查当前阈值和颗粒筛选。'}
      onChange={e=>{input(e.target.value);memory.prompt=e.target.value}}/>
    <div className="il-line"><small>仅创建草稿。发送后可能产生模型费用。</small>
      <button disabled={!!switching||!text.trim()} onClick={send}>创建对话草稿 ↗</button></div>
  </section>
  return <div className="il-shell" lang="zh-CN"><style>{css}</style><main>
    <header><div className="il-brand" title={__PILOT_BUILD_LABEL__}><i><Mark size={26}/></i><h2>FijiPilot</h2><span>像析</span></div>
      <div className="il-controls">
        <span className={'il-state '+(connected?'il-on':'')}>{connected?'Fiji 已连接':busy?'连接中…':'等待连接'}</span>
        {connected&&<button type="button" disabled={disabled} onClick={()=>run({action:'status'})}>刷新</button>}
      </div>
    </header>
    {connected&&err&&<div className="il-alert il-line" role="alert"><span>{err}</span><button onClick={()=>fail('')}>知道了</button></div>}
    {confirm&&<div role="alertdialog" aria-label="确认操作" className="il-confirm">
      <strong>{confirm.question}</strong>
      <div className="il-controls"><button onClick={()=>ask(null)}>返回</button><button className="il-primary" onClick={()=>{ask(null);run(confirm.q,null,false,true)}}>继续</button></div>
    </div>}
    {!connected?<Connect rpc={rpc} retry={()=>run({action:'status'})} busy={disabled} error={err}/>:
      data.peakReview?<Peaks progress={data.peakProgress} focus={()=>run({action:'focus'})} busy={disabled}/>:
      <fieldset disabled={disabled}>
        {data.simpleView===undefined&&<details className="il-fold"><summary>更新 Fiji 助手以使用新界面</summary><Assistant rpc={rpc} compact/></details>}
        {picker?<section className="il-picker">
          <div className="il-line">
            <h3>{changing||switching?'切换图像或分析方式':'选择分析方式'}</h3>
            {(switching||changing)?<button onClick={restore}>返回当前预览</button>:
              <button className="il-text" onClick={()=>run({action:'focus'})}>显示 Fiji 助手 ↗</button>}
          </div>
          <div className="il-modes">
            {['WB','IF'].map(m=><button key={m} type="button" disabled={locked} aria-pressed={mode===m} onClick={()=>{choose(m);memory.mode=m}}>
              <AssayIcon wb={m==='WB'}/><span><strong>{m==='IF'?'IF 荧光':'WB 条带'}</strong>
              <small>{m==='IF'?'强度、面积和计数':'横带识别和净灰度'}</small></span>
            </button>)}
          </div>
          <div className="il-launch">
            <label>Fiji 中的图像<select aria-label="Fiji 中的图像" value={chosen} disabled={locked||!data.images.length} onChange={e=>select(+e.target.value)}>
              {!chosen&&<option value="0" disabled>{pick?'原图已关闭或未列出，请重新选择':'先在 Fiji 打开图片'}</option>}
              {data.images.map(f=><option key={f.id} value={f.id}>{f.title}{data.images.filter(it=>it.title===f.title).length>1?' · #'+f.id:''}</option>)}
            </select></label>
          </div>
          {switching&&<p role="status" className="il-alert">Fiji 仍在预览 {data.params.mode} · {data.title}。{dirty?'切换前请先保存参数草稿。':'建立新预览后切换。'}</p>}
          {locked?<p className="il-alert">已有核定记录或分割草稿，请在 Fiji 继续复核。</p>:
            <div className="il-actions">
              <button className="il-primary" disabled={!chosen} onClick={()=>bind({action:'bind',mode,imageId:chosen})}>建立 {mode} 预览</button>
              <button disabled={locked} onClick={()=>bind({action:'demo',mode})}>试用示例图</button>
            </div>}
        </section>:<>
          <Overview {...{data,run,busy,dirty}} change={()=>setChanging(true)}/>
          <details className="il-fold"><summary>查看测量明细</summary><Output data={data}/></details>
          <details className="il-fold"><summary>更多工具{dirty?' · 有未提交的参数':''}</summary>
            {wb&&<ReviewActions data={data} run={run} disabled={busy||dirty}/>}
            <div className="il-grid">
              {!locked&&<Editor {...{data,draft,setDraft,run,busy}}/>}
              <LocalTools data={data} run={run} disabled={busy||dirty}/>
            </div>
          </details>
        </>}
        <details className="il-fold"><summary>询问 DSH 助手{text.trim()?' · 草稿':''}</summary>{chat}</details>
        <details className="il-fold"><summary>使用说明</summary><Guide wb={wb}/><Assistant rpc={rpc} compact/></details>
      </fieldset>}
    <footer><span>{__PILOT_BUILD_LABEL__}</span>
      <span>{busy?'正在检查本机状态…':'科研辅助 · 请在 Fiji 核定并导出'}</span></footer>
  </main></div>
}
