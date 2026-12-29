import {test} from 'node:test'
import assert from 'node:assert/strict'
import {createHash} from 'node:crypto'
import {mkdir,mkdtemp,readFile,writeFile} from 'node:fs/promises'
import {tmpdir} from 'node:os'
import {join} from 'node:path'
import {fileURLToPath,pathToFileURL} from 'node:url'
import {block,companion} from '../src/companion.js'
import {validate,actions} from '../src/contract.js'
import {tool} from '../index.js'

import {checkRelease} from '../scripts/release-match.mjs'
const chunk=index=>({action:'companionChunk',index})
const sum=b=>createHash('sha256').update(b).digest('hex')
test('bridge actions are revision-bound and expose no file or acceptance capability',async()=>{
  for(const action of ['showCountReview','showMembrane']){
    assert.equal(validate({action,revision:42}),'')
    for(const req of [{action},{action,revision:-1},{action,revision:1,learn:true},{action,revision:1,mode:'WB'}])assert.ok(validate(req))
    assert.ok(actions.includes(action))
  }
  assert.ok(validate(chunk(0)))
  assert.equal(JSON.parse(await tool.execute(chunk(0))).ok,false)
  for(const a of ['save','run','companionChunk','copyFile','archive','download','learn','confirm'])assert.ok(!actions.includes(a))
  for(const q of [undefined,{},chunk(-1),chunk(1.1),chunk('1'),chunk(120),{...chunk(0),path:'x'}])assert.equal((await companion(q)).ok,false)
  await assert.rejects(companion(chunk(0),AbortSignal.abort()))
})
test('packaged chunks reconstruct the exact JAR with a pinned SHA-256',async t=>{
  const jar=new URL('../companion/FijiPilot_Assistant.jar',import.meta.url)
  let bytes
  try{bytes=await readFile(jar)}catch(e){
    if(process.env.REQUIRE_COMPANION||e.code!=='ENOENT')throw e
    t.skip('run package verification after building Fiji');return
  }
  const parts=Math.ceil(bytes.length/block),out=[]
  assert.ok(parts>1&&parts<=57)
  for(let j=0;j<parts;j++){
    const res=await companion(chunk(j))
    assert.deepEqual([res.ok,res.size,res.index,res.parts,res.sha256],[true,bytes.length,j,parts,sum(bytes)])
    assert.ok(res.data.length<=196608)
    out.push(Buffer.from(res.data,'base64'))
  }
  assert.ok(bytes.equals(Buffer.concat(out)))
  assert.equal((await companion(chunk(parts))).ok,false)
})
test('assistant missing, corrupt or checksum mismatched is never served',async()=>{
  const root=await mkdtemp(join(tmpdir(),'fpassist-'))
  const source=join(root,'src','companion.mjs')
  await mkdir(join(root,'src'));await mkdir(join(root,'companion'))
  await writeFile(source,await readFile(new URL('../src/companion.js',import.meta.url)))
  const {companion:read}=await import(pathToFileURL(source))
  assert.equal((await read(chunk(0))).ok,false)
  const bad=Buffer.alloc(3000,21)
  for(const mismatch of [false,true]){
    if(mismatch)bad.writeUInt32LE(0x04034b50)
    await writeFile(join(root,'companion','FijiPilot_Assistant.jar'),bad)
    await writeFile(join(root,'companion','SHA256SUMS'),(mismatch?'f'.repeat(64):sum(bad))+'  FijiPilot_Assistant.jar\n')
    const answer=await read(chunk(0))
    assert.equal(answer.ok,false);assert.ok(!answer.data&&!answer.error.includes(root))
  }
})

test('the staged panel, companion and manifest must match even if a stale JAR has its own valid checksum',async t=>{
  if(!process.env.REQUIRE_COMPANION){t.skip('release check requires a JDK and compiled panel');return}
  const base=new URL('../',import.meta.url)
  const version=JSON.parse(await readFile(new URL('package.json',base),'utf8')).version
  const root=fileURLToPath(base)
  checkRelease(root,version)
  assert.throws(()=>checkRelease(root,'99.99.99'),/companion version mismatch/)
  const stage=await mkdtemp(join(tmpdir(),'fp-mixed-'))
  await mkdir(join(stage,'companion'));await mkdir(join(stage,'lib'))
  const file='companion/FijiPilot_Assistant.jar'
  await writeFile(join(stage,file),await readFile(new URL(file,base)))
  await writeFile(join(stage,'lib/client.js'),'FijiPilot 0.9.1-preview.90 x')
  assert.throws(()=>checkRelease(stage,version),/Client version mismatch/)
  const marker='FijiPilot '+version+' '
  await writeFile(join(stage,'lib/client.js'),marker.repeat(3)+'FijiPilot  /  0.9.1 预览 2')
  assert.throws(()=>checkRelease(stage,version),/Client version mismatch/)
  await writeFile(join(stage,'lib/client.js'),marker.repeat(2))
  assert.throws(()=>checkRelease(stage,version),/Client version mismatch/)
  await writeFile(join(stage,'lib/client.js'),marker.repeat(3))
  const guide=await readFile(new URL('README.md',base),'utf8')
  for(const wrong of [guide.replace('FijiPilot '+version,'FijiPilot 0.0.1'),guide.replace(version+'.tgz','0.0.1.tgz'),guide.replace('dsh plugin add ./','dsh plugin add /invalid/')]){
    await writeFile(join(stage,'README.md'),wrong)
    assert.throws(()=>checkRelease(stage,version),/README version mismatch/)
  }
  await writeFile(join(stage,'README.md'),guide)
  checkRelease(stage,version)
})
