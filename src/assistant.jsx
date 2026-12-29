import React,{useState,useRef,useEffect} from 'react'

const release="https://github.com/gugewang76-ops/dsh-fijipilot/releases/tag/v0.9.0"
export function Assistant({rpc,compact}){
  const [note,say]=useState(''),[busy,setBusy]=useState(false)
  const active=useRef(null)
  useEffect(()=>()=>active.current?.abort(),[])
  async function save(){
    if(active.current)return
    const c=new AbortController();active.current=c
    setBusy(true)
    try{
      let hash='',size=0,parts=1,total=0
      const chunks=[]
      for(let index=0;index<parts;index++){
        say('正在读取本机配套文件 '+(index+1)+' / '+parts)
        const a=await rpc({action:'companionChunk',index},c.signal)
        c.signal.throwIfAborted()
        if(!a?.ok)throw Error()
        if(index===0){
          size=a.size;hash=a.sha256;parts=a.parts
          if(!Number.isSafeInteger(size)||size<1024||size>8388608||!Number.isInteger(parts)||parts<1||parts>57||!/^[a-f0-9]{64}$/.test(hash))throw Error()
        }
        if(a.index!==index||a.size!==size||a.parts!==parts||a.sha256!==hash||typeof a.data!=='string'||a.data.length>196608)throw Error()
        const u=Uint8Array.from(atob(a.data),v=>v.charCodeAt(0))
        total+=u.length;if(total>size)throw Error()
        chunks.push(u)
      }
      if(total!==size||!globalThis.crypto?.subtle)throw Error()
      const blob=new Blob(chunks,{type:'application/java-archive'})
      const computed=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',await blob.arrayBuffer())),
        x=>x.toString(16).padStart(2,'0')).join('')
      if(hash!==computed)throw Error()
      c.signal.throwIfAborted()
      const url=URL.createObjectURL(blob)
      const link=document.createElement('a')
      link.href=url;link.download='FijiPilot_Assistant.jar'
      document.body.appendChild(link)
      try{link.click()}finally{link.remove();setTimeout(()=>URL.revokeObjectURL(url),60000)}
      say('校验通过，已请求下载。将 JAR 放进 Fiji 的 plugins 文件夹，保留一份像析助手并重启 Fiji。')
    }catch{
      if(!c.signal.aborted)say('配套包读取或校验失败。请使用本地预览压缩包中同版的 FijiPilot_Assistant.jar。')
    }finally{
      active.current=null;if(!c.signal.aborted)setBusy(false)
    }
  }
  return <div className={'il-companion'+(compact?' il-compact':'')}>
    <div className="il-line">
      <div><strong>{__PILOT_BUILD_LABEL__}</strong><small>随插件提供 · 无需 Python 或显卡</small></div>
      <div className="il-controls">
        <button type="button" disabled={busy} onClick={save} className="il-primary">{busy?'正在校验…':'下载配套 JAR'}</button>
        <a rel="noreferrer noopener" href={release} target="_blank">稳定版发布页 ↗</a>
      </div>
    </div>
    <p>将 <code>FijiPilot_Assistant.jar</code> 放入 Fiji 的 <code>plugins</code> 文件夹，避免多个版本并存。重启 Fiji 后按下方提示连接。</p>
    <small>科研辅助工具。组织模型仅限非商业研究，需在 Fiji 主动选择。建议和定量须核对原图。</small>
    {note&&<p className="il-status" role="status">{note}</p>}
  </div>
}