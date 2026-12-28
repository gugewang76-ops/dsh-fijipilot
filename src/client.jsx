import React from 'react'
import {Panel,Mark} from './panel.jsx'
import {remoteDefinition,serviceKey} from './wire.js'
export const inject=['slots','locale','layout','uiWorkspace','remote']
const id='fijipilot'
export function apply(ctx){
  const memory={}
  let invoke,cleanup,detach,disposed=false
  async function mount(){
    cleanup=await ctx.remote.$mount(remoteDefinition)
    if(disposed)return
    detach=ctx.inject(['remote.'+serviceKey],child=>{
      const fn=(request,signal)=>child.remote[serviceKey].run(request,signal)
      invoke=fn
      return ()=>{if(invoke===fn)invoke=undefined}
    })
  }
  const mounting=mount().catch(()=>{})
  ctx.effect(()=>async()=>{
    disposed=true;await mounting
    await detach?.dispose?.()
    await cleanup?.()
  },'fijipilot client')
  const rpc=async(params,signal)=>{
    await mounting
    for(let i=0;!invoke&&!disposed&&!signal?.aborted&&i<40;i++) await new Promise(done=>setTimeout(done,80))
    signal?.throwIfAborted()
    if(!invoke||disposed)throw Error('DSH 主机尚未加载像析，请检查插件是否启用。')
    let res
    try{res=await invoke(JSON.stringify(params),signal)}
    catch{throw Error('DSH 接口连接中断，操作状态未知。请先刷新。')}
    if(!res?.ok)throw Error('DSH 未完成像析指令，请先刷新。')
    return JSON.parse(res.value)
  }
  ctx.effect(()=>ctx.locale.register(id,{zh:{panel:'像析'},en:{panel:'FijiPilot'}}),'fijipilot locale')
  const t=ctx.locale.bind(id)
  const compose=prompt=>ctx.uiWorkspace.startSession(undefined,{prompt,whenDraftExists:'append'})
  ctx.slots.inject('main',()=>ctx.slots.register({name:'main',key:id,locale:id},()=>(
    <Panel memory={memory} rpc={rpc} compose={compose}/>
  )))
  ctx.slots.inject('sidebar.panellist',()=>ctx.slots.register({name:'sidebar.panellist',id,order:17,locale:id,label:()=>t('panel')},Mark))
}
