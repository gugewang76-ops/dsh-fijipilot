import React,{useState,useRef,useEffect} from 'react'
import {fields,validate,supports} from './contract.js'
import css from './style.css'
import {Assistant} from './assistant.jsx'
export function Mark({size=20}){
  return <svg aria-hidden="true" width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round"><circle cx="12" cy="12" r="8"/><path d="M12 1v5m0 12v5M1 12h5m12 0h5"/><circle cx="14" cy="10" r=".8"/><circle cx="10" cy="14" r="1.25"/></svg>
}
function AssayIcon({wb}){
  return <svg className="il-assay" aria-hidden="true" width="96" height="62" viewBox="0 0 96 62">
    <rect width="96" height="62" rx="10" fill={wb?'#293654':'#0d414a'}/>
    {wb?<>{[12,32,52,72].map((x,i)=><g key={i}>
      <rect x={x} y={17+i%2} width="13" height="5" rx="2.4" fill="#ebeeff" opacity={[.55,.8,1,.53][i]}/>
      <rect x={x-1} y="39" width="15" height="5" rx="2.4" fill="#c2ceff" opacity=".85"/>
    </g>)}<rect x="48" y="12" width="21" height="15" stroke="#62efc7" fill="none"/></>:
    <>{[[22,18,11],[35,44,13],[54,18,13],[68,42,10],[85,13,6],[8,43,5]].map(([x,y,r],i)=>
      <g key={i} transform={'translate('+x+' '+y+') rotate('+(i*33)+')'}>
      <ellipse rx={r*1.13} ry={r*.77} fill="#137977" stroke="#49e4c5" strokeWidth=".9"/>
      <ellipse rx={r*.48} ry={r*.28} fill="#b0bbff"/><circle cx={r*.65} r="1.4" fill="#fff7bd"/>
      </g>)}</>}
  </svg>
}
const captions={channel:'通道序号',low:'下限',high:'上限',minArea:'最小颗粒面积',physical:'采用标尺面积',watershed:'分水岭分离',excludeEdge:'排除边缘',lanes:'泳道数',rows:'条带排数',boxW:'框宽 · px',boxH:'框高 · px',dark:'暗带亮底',gap:'背景间距 · px'}
const methods={otsu:'Otsu',triangle:'Triangle',li:'Li'}
const stats={pairChannel:'同区通道 B',pairLowA:'A 阳性下限',pairLowB:'B 阳性下限',pairMeanB:'ROI 中 B 均值',pairBothPercent:'双阳性像素占比',pairPearson:'Pearson r',pairTM1:'Manders tM1',pairTM2:'Manders tM2',pairMinPercent:'对象阳性占比下限',pairCountA:'A 阳性对象',pairCountB:'B 阳性对象',pairCountBoth:'双阳性对象',nucleusChannel:'核通道',bodyChannel:'胞质通道',learnedSplits:'建议拆分',learnedMerges:'建议合并',seedNuclei:'核候选',seedWeakOnly:'弱信号核候选',cellCount:'整细胞数',cellPercent:'细胞覆盖率',cellMean:'细胞区均值',cellArea:'细胞覆盖面积',channel:'定量通道 C',structureChannel:'前景结构通道 C',z:'层面 Z',t:'时间点 T',backgroundMethod:'背景方式',removedSmall:'面积过滤数',removedEdge:'排除边缘数',roiPixels:'ROI 像素',roiArea:'ROI 面积',mean:'区域平均强度',rawSum:'区域积分',backgroundMean:'背景均值',correctedMean:'校正平均强度',ctcf:'校正积分',low:'实际下限',high:'实际上限',thresholdPixels:'阈值像素',thresholdArea:'阈值面积',thresholdPercent:'阈值面积率',positivePixels:'保留像素',positiveArea:'筛选后面积',positivePercent:'筛选后面积率',positiveMean:'阳性区均值',count:'颗粒数',lanes:'泳道数',rows:'条带排数',ratios:'各泳道比值',areaUnit:'面积单位'}
function short(v){
  if(!v?.trim()||!Number.isFinite(+v))return v||'—'
  const n=Number(v)
  return n!==0&&Math.abs(n)<.0001?n.toExponential(3):String(+n.toFixed(4))
}
function NumberList({pairs}){
  if(!pairs.length)return null
  return <dl>{pairs.map(([key,v])=><div key={key}><dt>{stats[key]||key}</dt>
    <dd title={v}>{key==='backgroundMethod'?v==='none'?'未扣除':'手绘背景':short(v)}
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
function LocalTools({data,run,disabled}){
  if(!supports(data.version,3))return null
  const imageIF=data.params.mode==='IF'&&!!data.imageId
  const current={'FP-Tissue-2':'稀疏组织 · 仅非商业','FP-Culture-1':'培养细胞','FP-Broad-1':'宽胞质','FP-Seed-1':'常规核引导','FP-Irregular-1':'旧版组织 · 仅非商业'}[data.cellMethod]
  const pixels=data.visionPixels?.toLocaleString('zh-CN')
  const selected={'FP-BrightNet-1':'通用亮区','FP-Nuclear-1':'实图核区','FP-Cell-1':'整细胞','FP-AutoC-1':'自动 · 整细胞','FP-AutoN-1':'自动 · 核区','FP-WeakC-1':'弱信号 · 胞质','FP-GuardC-1':'弱边复核 · 胞质'}[data.visionModel]
  return <fieldset className={'il-wide il-local'+(imageIF&&!data.cellInstances?' il-three':'')} disabled={disabled}>
    {supports(data.version,6)&&<section>
      <div className="il-line"><h3>个人模型</h3><span className="il-note">{data.experimentActive?'已选实验':'未选实验'}</span></div>
      {data.cellInstances&&<p>核 C{data.summary?.nucleusChannel} · 胞质 C{data.summary?.bodyChannel} · 测量 C{data.params.channel}，整细胞 {data.summary?.count??'—'} 个，疑点 {data.countReview??'—'} 处</p>}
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
        {data.cellSecondary!==undefined&&<small>弱标记补查初始 {data.cellSecondary} 处 · 可能包括背景或碎片，仅供逐个核对。</small>}
        {data.cellAutomatic!==undefined&&data.cellChosen!==undefined&&data.cellReshaped!==undefined&&<small>当前编号中，自动计入 {data.cellAutomatic} 个，人工纳入或改画 {data.cellChosen} 个，人工分合后 {data.cellReshaped} 个。</small>}
        {!data.pointDraft&&<>
          <small>漏检候选尚未计入。在 Fiji 对照核、胞质和叠加图，可确认、排除、重画或手动补入。</small>
          {data.pointAvailable&&<small>点选辅助{data.pointHandled>0?' · 已确认 '+data.pointHandled+' 次':''}。在「逐个复核」选疑点，点「疑点试画」比较两种轮廓，也可自己点目标、点邻居排除。点缩略图核对面积与灰度后再决定。</small>}
        </>}
      </>}
      {imageIF&&data.pointDraft&&<div role="status" className="il-alert">Fiji 中的{data.draftKind==='split'?'双点试分':'点选轮廓'}尚未确认，切换分析已暂停。计数和强度保留上次结果。</div>}
      {imageIF&&data.surveyBlocks>0&&<small>已查看 {data.surveyReviewed} / {data.surveyBlocks} 块，单独核定 {data.checkedObjects} 个对象。主表保留全部编号。</small>}
      {imageIF&&data.countAvailable&&!data.pointDraft&&<small>在 Fiji 用「逐块查漏」核对没有提示的区域。点进轮廓，再点「核定」可另存人工核定子集。一个轮廓包住两个细胞时，可各点一个中心，用「双点试分」预览分界。</small>}
      {imageIF?<small>手工分合 {data.instanceEditCount??0} 次{data.reviewExperience?' · 经验仅用于复核排序':data.instanceExperience?' · 已应用分合经验':''}。请在 Fiji 复核并决定是否学习。</small>:<small>在 Fiji 选择实验。WB 请打开整膜扫描，调整后确认学习。</small>}
      <div className="il-controls"><button disabled={data.visionBusy||data.pointDraft} onClick={()=>run({action:'showPersonal'})}>{imageIF?'核引导与个人模型 ↗':'WB 个人模型 ↗'}</button>
        {imageIF&&data.pairAvailable&&supports(data.version,9)&&<button disabled={data.pointDraft} onClick={()=>run({action:'showPair'})}>同区双通道 ↗</button>}
        {imageIF&&data.countAvailable&&supports(data.version,9)&&<button disabled={data.visionBusy} onClick={()=>run({action:'showCountReview'})}>{data.pointDraft?'返回复核草稿 ↗':'逐个复核 ↗'}</button>}
        {!imageIF&&data.params.mode==='WB'&&supports(data.version,9)&&<button onClick={()=>run({action:'showMembrane'})}>{data.blotOpen?'返回整膜窗口 ↗':'整膜扫描与查漏 ↗'}</button>}
        {imageIF&&supports(data.version,7)&&<button disabled={data.visionBusy||data.pointDraft} onClick={()=>run({action:'showBoundaries'})}>打开分合建议 ↗</button>}
      </div>
      {!imageIF&&data.params.mode==='WB'&&supports(data.version,9)&&<small>这里显示常规预览。可在整膜窗口用「弱峰线索」定位漏带，核对泳道后再点「整排查漏」。橘红框提示整框信号存疑。请改框、确认或跳过。提示本身不会加入定量。</small>}
      {imageIF&&supports(data.version,8)&&<small>{data.irregularFallback?'已回退原核引导。':data.irregularCells?'不规则胞质 · 弱核或无核 '+(data.summary?.seedWithoutCore??'—')+' 个。':''}分合建议优先 {data.priorityCount??'—'} 处 · 备查 {data.deferredCount??'—'} 处 · 保留 {data.boundaryKeeps??'—'} 处。在 Fiji 查找边界，优先级只表示复核顺序。先看原图，点「看备选」再决定是否修正。勾选「显示备查」可核对其他位置。跳过不学习。</small>}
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
  const s=data?.summary||{}
  const core=['count','positivePercent','thresholdPercent','positiveArea','mean','positiveMean','roiArea','areaUnit','lanes','rows','channel','structureChannel','z','t']
  const main=core.filter(k=>Object.hasOwn(s,k)&&(!Object.hasOwn(s,'count')||!['channel','z','t'].includes(k)||k==='channel'&&Object.hasOwn(s,'structureChannel'))).map(k=>[k,s[k]])
  if(data.cellInstances){
    main.splice(0,main.length,['cellCount',s.count],['cellPercent',s.positivePercent],['cellMean',s.positiveMean],['cellArea',s.positiveArea],['areaUnit',s.areaUnit],['channel',s.channel])
  }
  const pair=Object.entries(s).filter(([k])=>k.startsWith('pair'))
  const extras=Object.entries(s).filter(([k])=>!k.startsWith('pair')&&!(data.cellInstances&&['count','positivePercent','positiveMean','positiveArea','thresholdPercent','thresholdArea','thresholdPixels','low','high','removedSmall','removedEdge'].includes(k))&&!['mode','dark','ratios',...Object.keys(methods)].includes(k)&&!main.some(([x])=>x===k))
  const roi=data.roiCount?'ROI × '+data.roiCount:'整图'
  return <section className={'il-box il-results'+(data.cellInstances||data.surveyActive?' il-wide':'')}>
    <div className="il-line"><h3>测量预览</h3>{data.imageId!==0&&<span className="il-note">{roi}</span>}</div>
    {data.phase&&<p>{data.phase}</p>}
    {data.warnings.map((w,i)=><div key={i} className="il-alert">{w}</div>)}
    <NumberList pairs={main}/>
    {data.cellInstances&&<small>覆盖率是整细胞轮廓占分析区域的比例。请核查漏检和误分，不能据此推断阳性细胞比例。</small>}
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
      <small>{dirty?'先更新预览或撤销草稿，再读取手动调整。':'在 Fiji 调整选区或阈值后读取修改。记录、批量复核与模板细节在 Fiji 查看。'}</small>
    </fieldset>
  </section>
}
function Guide({wb}){
  const items=wb?[
    ['核对泳道','一排用于条带定量，两排用于配对。请按样本表核对弱带、粘连带、缺失泳道和内参顺序。'],
    ['调整位置','设好尺寸后，在 Fiji 点「编辑该框」，移动后点「采纳并重算」。留意背景框与其他条带是否重叠。'],
    ['试跑并保存','核对净灰度与比值，试跑其他图片。在 Fiji 确认批量处理、导出或存为模板。']]:
    [['核对通道','用一张代表图建立预览，确认目标通道和标尺。先在 Fiji 画出分析区域。'],
    ['选择判定规则','比较 Otsu、Triangle 和 Li，选择逐图计算或固定阈值。调整颗粒筛选时，同时检查阈值面积和筛选后面积。'],
    ['试跑并保存','确认换图时如何获得 ROI，再试跑其他视野。在 Fiji 查看轮廓并保存方法。']]
  return <section className="il-box il-guide"><h3>{wb?'条带':'荧光'}分析要点</h3>
    {items.map(([a,b],i)=><div key={i}><b>0{i+1}</b><p><strong>{a}</strong>{b}</p></div>)}</section>
}
export function Panel({memory,rpc,compose}){
  const [data,set]=useState(null),[busy,loading]=useState(false),[draft,setDraft]=useState({}),[err,fail]=useState(''),[offline,disconnect]=useState(false)
  const [mode,choose]=useState(memory.mode||'IF'),[pick,select]=useState(0),[confirm,ask]=useState(null)
  const [text,input]=useState(memory.prompt||'')
  const ctrl=useRef(null),generation=useRef(0),local=useRef(null),polling=useRef(false)
  const dirty=Object.keys(draft).length>0, connected=data&&!offline
  // A closed target must not silently change to another image on the next poll.
  const chosen=pick?(data?.images.find(f=>f.id===pick)?.id||0):(data?.images[0]?.id||0)
  const viewing=!!(connected&&data.imageId&&data.imageId===pick&&data.params.mode===mode)
  const switching=connected&&!!data.imageId&&!viewing
  const restore=()=>{choose(data.params.mode);select(data.imageId);memory.mode=data.params.mode}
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
        choose(ans.params.mode);select(ans.imageId);memory.mode=ans.params.mode
      }
    }catch(e){
      if(!c.signal.aborted&&epoch===generation.current&&!(silent&&local.current.paused)){
        fail(String(e?.message||'像析连接失败。')); if(read)disconnect(true)
      }
    }finally{
      if(epoch===generation.current){ctrl.current=null;if(!silent)loading(false)}
    }
  }
  local.current={run,paused:dirty||busy||confirm||err}
  useEffect(()=>{
    run({action:'status'})
    const id=setInterval(()=>{
      if(!document.hidden&&!local.current.paused)local.current.run({action:'status'},null,true)
    },4500)
    return ()=>{clearInterval(id);ctrl.current?.abort();ctrl.current=null;generation.current++}
  },[])
  const send=async()=>{
    try{await compose(text.trim());memory.prompt='';input('')}
    catch{fail('会话草稿未创建，请稍后重试。')}
  }
  const bind=q=>run(q,data?.imageId?'切换会替换当前预览。请先在 Fiji 保存要保留的修改。继续？':null)
  return <div className="il-shell" lang="zh-CN"><style>{css}</style><main>
    <header><div className="il-brand"><i><Mark size={28}/></i><div><h2>像析</h2><span>FijiPilot  /  0.9</span></div></div>
      <div className="il-controls">
        <span className={'il-state '+(connected?'il-on':'')}>{connected?'Fiji 已连接':busy?'连接中…':'等待连接'}</span>
        <button disabled={busy||!!confirm} onClick={()=>run({action:'status'})}>刷新</button>
        {connected&&<button disabled={busy||!!confirm} onClick={()=>run({action:'focus'})}>显示 Fiji 助手 ↗</button>}
      </div>
    </header>
    {err&&<div className="il-alert" role="alert">{err}</div>}
    {confirm&&<div role="alertdialog" aria-label="确认操作" className="il-confirm"><strong>{confirm.question}</strong>
      <div className="il-controls"><button onClick={()=>ask(null)}>返回</button><button className="il-primary" onClick={()=>{ask(null);run(confirm.q,null,false,true)}}>继续</button></div></div>}
    <fieldset disabled={busy||!!confirm}>
    {(!connected||!supports(data.version,9))&&<Assistant rpc={rpc} compact={!!connected}/>}
    {!connected&&<section className="il-intro">
      <div><b>01</b><strong>在 Fiji 打开助手</strong><p>Plugins → FijiPilot → FijiPilot Assistant</p></div>
      <div><b>02</b><strong>启用 DSH 连接</strong><p>同机打开「助手」选项卡并点「启用 DSH 连接」。</p></div>
      <div><b>03</b><strong>刷新并选图</strong><p>先打开真实图像，或在下方载入合成示例。</p></div>
    </section>}
    <div className="il-modes">
      {['IF','WB'].map(m=><button key={m} aria-pressed={mode===m} onClick={()=>{choose(m);memory.mode=m}}>
        <AssayIcon wb={m==='WB'}/><span><strong>{m==='IF'?'IF 免疫荧光':'WB 条带定量'}</strong>
        <small>{m==='IF'?'ROI 强度、面积与颗粒计数':'背景校正、泳道与配对比值'}</small></span>
      </button>)}
    </div>
    <section className="il-launch il-box">
      <label>Fiji 中的图像<select aria-label="Fiji 中的图像" value={chosen} disabled={!connected||!data?.images.length} onChange={e=>select(+e.target.value)}>
        {(!chosen||!connected)&&<option value="0" disabled>{!connected?'尚未连接':viewing?'当前预览 · 原图未列出':pick?'原图已关闭或未列出，请重新选择':'请先在 Fiji 打开图像'}</option>}
        {connected&&data.images.map(f=><option key={f.id} value={f.id}>{f.title} · #{f.id}</option>)}
      </select></label>
      <button className="il-primary" disabled={!connected||!chosen||data.cellInstances||data.pointDraft||data.surveyActive} onClick={()=>bind({action:'bind',mode,imageId:chosen})}>建立 {mode} 预览</button>
      <button disabled={!connected||data?.cellInstances||data?.pointDraft||data?.surveyActive} onClick={()=>bind({action:'demo',mode})}>打开 {mode} 合成示例</button>
    </section>
    {connected&&data.surveyActive&&!data.cellInstances&&<p className="il-alert">已开始逐块查漏或核定对象。请在 Fiji 继续复核、调整参数或切换图像。</p>}
      {connected&&data.cellInstances&&<p className="il-alert">核引导预览已锁定。请在 Fiji 复核或导出，换图时用「用当前图」重新绑定。</p>}
    {switching&&<div role="status" className="il-alert il-line">
      <span>Fiji 仍在预览 {data.params.mode} · {data.title} #{data.imageId}。{dirty?'旧预览有参数草稿。':''}{!data.cellInstances&&'建立新预览后才能编辑所选图像。'}</span>
      <button onClick={restore}>返回当前预览</button>
    </div>}
    <div className="il-grid">
      {viewing?<>{!data.cellInstances&&!data.pointDraft&&!data.surveyActive&&<Editor {...{data,draft,setDraft,run,busy}}/>}<Output data={data}/>
        <LocalTools data={data} run={run} disabled={busy||dirty}/></>:<Guide wb={wb}/>}
      <section className={'il-box il-chat '+(viewing?'il-wide':'')}>
        <h3>交给 DSH 助手</h3>
        <p>需在 DSH 继续讨论可创建草稿，点击发送后才提交。也可以留在 Fiji 直接询问模型，在工作图检查建议后再采纳。</p>
        <textarea disabled={switching} aria-label="对话草稿" rows="3" value={text} placeholder={viewing&&data.cellInstances?'例如：如何复核细胞轮廓？如何区别覆盖率与阳性率？':wb?'例如：读取当前 WB 状态，检查泳道数量和背景警告。':'例如：将当前 IF 改为逐张 Otsu，过滤小于 3 像素² 的颗粒。'} onChange={e=>{input(e.target.value);memory.prompt=e.target.value}}/>
        <div className="il-line"><small>原图保留在 Fiji。模型请求可能产生费用。</small><button disabled={switching||!text.trim()} onClick={send}>创建对话草稿 ↗</button></div>
      </section>
    </div>
    </fieldset>
    {viewing&&supports(data.version,5)&&data.params.mode==='WB'&&<small>在 Fiji 的 WB 分析页点「整膜扫描」，从已打开的原图选择目标行并核对背景后导出。</small>}
    <footer>像析 · FijiPilot 0.9.0 · {busy?'正在与 Fiji 通信…':'面板预览仅供复核。批量处理、模板与导出请在 Fiji 确认。'}</footer>
  </main></div>
}
