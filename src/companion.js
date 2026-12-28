import {lstat,readFile} from 'node:fs/promises'
import {createHash} from 'node:crypto'

// Panel-only delivery of a single prepackaged file. No path, URL, process or write argument.
const jar=new URL('../companion/FijiPilot_Assistant.jar',import.meta.url)
const sums=new URL('../companion/SHA256SUMS',import.meta.url)
const limit=8*1024*1024
export const block=144*1024
let cached
async function packaged(){
  const [a,b]=await Promise.all([lstat(jar),lstat(sums)])
  if(!a.isFile()||a.size>limit||!b.isFile()||b.size>160)throw Error()
  const [bytes,line]=await Promise.all([readFile(jar),readFile(sums,'utf8')])
  const sha256=createHash('sha256').update(bytes).digest('hex')
  if(bytes.length!==a.size||bytes.length<1024||bytes.readUInt32LE(0)!==0x04034b50||
    line.trim()!==sha256+'  FijiPilot_Assistant.jar')throw Error()
  return {bytes,sha256}
}
export async function companion(request,signal){
  if(!request||request.action!=='companionChunk'||Object.keys(request).sort().join('|')!=='action|index'||
    !Number.isSafeInteger(request.index)||request.index<0||request.index*block>=limit)return {ok:false,error:'安装包分片编号无效。'}
  signal?.throwIfAborted()
  try{
    const {bytes,sha256}=await (cached??=packaged())
    const i=request.index*block
    signal?.throwIfAborted()
    if(i>=bytes.length)return {ok:false,error:'请求超出助手包范围。'}
    return {ok:true,sha256,index:request.index,size:bytes.length,parts:Math.ceil(bytes.length/block),
      data:bytes.subarray(i,i+block).toString('base64')}
  }catch{
    cached=undefined
    signal?.throwIfAborted()
    return {ok:false,error:'未找到完整的配套助手，请重新安装像析或从发布页下载。'}
  }
}