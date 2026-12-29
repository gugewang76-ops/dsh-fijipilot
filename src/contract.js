export const actions=['status','focus','bind','demo','preview','detect','capture','record','suggest','foreground','undo','vision','showVision','showFlow','showPersonal','showBoundaries','showCountReview','showMembrane','showPair']
export const signalStates=Object.freeze({all_zero:'全零',single_pixel:'单像素',constant:'恒定非零',varied:'有变化'})
export const validSignalState=v=>typeof v==='string'&&Object.hasOwn(signalStates,v)
export const summaryKeys=('channel structureChannel z t roiPixels roiArea mean rawSum backgroundMean correctedMean ctcf low high thresholdPixels thresholdArea thresholdPercent positivePixels positiveArea positivePercent positiveMean count removedSmall removedEdge lanes rows otsu triangle li').split(' ')
export function supports(version,minor){
  const match=/^(\d+)\.(\d+)\./.exec(version)
  return !!match&&(+match[1]>0||+match[2]>=minor)
}
const integer=(minimum,maximum,description)=>({type:'integer',minimum,maximum,description})
const flag=description=>({type:'boolean',description})
export const fields={
  channel:integer(1,1024,'实际通道序号，从 1 开始'),
  threshold:{type:'string',enum:['otsu','fixed','review','triangle','li'],description:'IF 每张 Otsu、Triangle、Li、固定阈值或逐张确认'},
  low:{type:'number',description:'固定原始像素阈值下限'},high:{type:'number',description:'固定原始像素阈值上限'},
  minArea:{type:'number',minimum:0,description:'IF 最小颗粒面积'},
  physical:flag('IF 以校准面积筛选，否则使用像素面积'),watershed:flag('IF 普通分水岭分割，粘连核选项仅在 Fiji 调整'),
  excludeEdge:flag('IF 排除边缘对象'),
  lanes:integer(1,128,'WB 泳道数'),rows:integer(1,2,'WB 一排或两排（目标条带和内参）'),
  boxW:integer(2,50000,'WB 框宽 px'),boxH:integer(2,50000,'WB 框高 px'),
  dark:flag('WB 暗带亮底为 true'),gap:integer(0,10000,'WB 背景框间隔 px')
}
export const schema={type:'object',required:['action'],additionalProperties:false,
  properties:{action:{type:'string',enum:actions,description:'status 读状态，focus 显示助手，bind 选图，demo 打开合成图，preview 更新参数，detect 重新定位 WB，capture 读取 Fiji 手动操作，record 切换录制，suggest 在 Fiji 推荐泳道或对比阈值，foreground 为 IF 建议前景选区，undo 撤销本图最近一次编辑。0.3+ 的 vision 只在本机生成视觉候选，showVision 打开视觉分割页，showFlow 打开工作流页，均需 revision。0.9+ 的 showCountReview 仅打开已有 IF 实例复核，showPair 打开 IF 双通道页，showMembrane 打开或聚焦独立 WB 整膜窗口，首次打开会在本机扫描。均不自动采纳或导出。0.7+ 的 showBoundaries 仅打开 IF 分合建议页，需最新 revision。0.6+ 的 showPersonal 打开核引导与个人模型页。0.4+ 的 visionModel 和 params.splitTouching 为只读状态。用 showVision 引导用户在 Fiji 选择实图核区，粘连核请在 Fiji 分析页勾选。不能远程选模型、采纳、学习或执行工作流'},
    revision:integer(0,Number.MAX_SAFE_INTEGER,'写操作使用最新 status 返回的版本'),
    imageId:{type:'integer',description:'bind 用 images 中真实的 Fiji 图片 ID'},
    mode:{type:'string',enum:['WB','IF'],description:'用于 bind 或 demo'},...fields}}
export function validate(obj){
  if(!obj||typeof obj!=='object'||Array.isArray(obj)||!Object.hasOwn(obj,'action')||!actions.includes(obj.action))return '请指定受支持的像析操作。'
  const a=obj.action, bind=a==='bind'||a==='demo'
  const allowed=['action']
  if(!['status','focus'].includes(a)){
    allowed.push('revision')
    if(!Number.isSafeInteger(obj.revision)||obj.revision<0)return '请先读取 Fiji 最新状态，使用对应的 revision。'
  }
  if(bind){
    allowed.push('mode')
    if(!['IF','WB'].includes(obj.mode))return '请选择 IF 或 WB。'
  }
  if(a==='bind'){
    allowed.push('imageId')
    if(!Number.isSafeInteger(obj.imageId)||obj.imageId===0)return '请选择已打开的 Fiji 图像。'
  }
  if(a==='preview'||a==='detect')allowed.push(...Object.keys(fields))
  for(const [key,value] of Object.entries(obj)){
    if(!allowed.includes(key))return '该操作含有不支持的参数。'
    const p=fields[key]
    if(!p)continue
    if(p.type==='boolean'?typeof value!=='boolean':p.type==='string'?!p.enum.includes(value):
      !(p.type==='integer'?Number.isSafeInteger(value):Number.isFinite(value))||value<p.minimum||value>p.maximum)return '请检查'+p.description+'。'
  }
  if(obj.low>obj.high)return '阈值下限不能高于上限。'
  return ''
}

// The legacy ImageJ CSV keeps a fixed schema for compatibility. For an instance
// segmentation, the union of objects is not a positivity classification.
export function cellMeasurements(values,params,nuclear=false,radius){
  if(nuclear){
    const valid=['number','string'].includes(typeof radius)&&/^[0-8]$/.test(String(radius))
    params.measurementRegion=valid?(+radius===0?'nucleus':'nucleusPlusRim'):'nuclearRegionUnspecified'
    if(valid)params.nuclearRimPx=+radius
    delete values.bodyChannel
  }
  for(const key of ['low','high','thresholdPercent','thresholdPixels','thresholdArea','removedSmall','removedEdge','otsu','triangle','li'])
    delete values[key]
  for(const metric of ['Area','Mean','Percent','Pixels']){
    const key='positive'+metric
    if(Object.hasOwn(values,key))values[(nuclear?'region':'cell')+metric]=values[key]
    delete values[key]
  }
  for(const key of ['threshold','low','high','minArea','physical','excludeEdge','watershed','splitTouching','dense'])
    delete params[key]
}
