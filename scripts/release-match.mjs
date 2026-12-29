// Release check only. javap reads the class constant and never launches ImageJ.
import {spawnSync} from 'node:child_process'
import {readFileSync} from 'node:fs'
import {join} from 'node:path'

export function checkRelease(root,version){
  if(!/^\d+\.\d+\.\d+(?:-preview\.\d+)?$/.test(version))throw new Error('Invalid release version')
  const jar=join(root,'companion','FijiPilot_Assistant.jar')
  const check=spawnSync('javap',['-constants','-classpath',jar,'lens.Preview'],
    {encoding:'utf8',timeout:25000,maxBuffer:128*1024,windowsHide:true})
  if(check.error||check.status!==0)throw new Error('Cannot read assistant version. Check the JDK and built companion.')
  const actual=/\bString VERSION = "([^"\r\n]+)";/.exec(check.stdout)?.[1]
  if(actual!==version)throw new Error('Fiji companion version mismatch: expected '+version+', got '+(actual||'unknown'))
  const client=readFileSync(join(root,'lib','client.js'),'utf8')
  const found=[...client.matchAll(/FijiPilot (\d+\.\d+\.\d+(?:-preview\.\d+)?)(?=\s|["'\x60])/g)]
  // Brand, footer and companion card are separate UI surfaces.
  if(found.length<3||found.some(m=>m[1]!==version)||/FijiPilot\s*\/\s*\d+\.\d+\.\d+|(?:Fiji 助手|FijiPilot)\s*\d+\.\d+\.\d+\s*预览/.test(client))throw new Error('Client version mismatch. Rebuild the panel.')
  // The README is also installed by a release tarball. Do not ship an old local preview URL.
  const readme=readFileSync(join(root,'README.md'),'utf8').replaceAll('\r','')
  const commands=readme.match(/^dsh plugin add .*$/gm)||[]
  const archives=readme.match(/dsh-fijipilot-[\w.-]+\.tgz/g)||[]
  if(!readme.startsWith('# 像析 · FijiPilot '+version+'\n')||
      archives.some(name=>name!=='dsh-fijipilot-'+version+'.tgz')||
      commands.length!==1||commands[0]!=='dsh plugin add ./dsh-fijipilot-'+version+'.tgz')
    throw new Error('README version mismatch. Check the heading and installation command.')
}
