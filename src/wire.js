// One typed DSH RPC shared between the panel and the host.
export const serviceKey = 'fijiPilotFiji'
const string = limit => ({
  mode:'strict',typeSymbol:'dsh-fijipilot#string',
  create:()=>({ parse(value){
    if(typeof value!=='string'||value.length>limit) throw Error('像析消息格式错误')
    return value
  }})
})
export const descriptors=[{
  id:'dsh-fijipilot#fijiPilotFiji/run',namespace:serviceKey,service:serviceKey,method:'run',
  invocation:{kind:'direct'},parameters:[{name:'payload',wire:'payload',source:'json',codec:string(3000)}],
  result:string(524288),cancellation:{parameter:'signal'},sourceLocation:{file:'src/wire.js',line:10,column:1}
}]
export const remoteDefinition={package:'dsh-fijipilot',descriptors}
