globalThis.window=globalThis
const listeners={}, timers=new Set()
let init, timerId=0, failedStatus=0
const initialized=new Promise(resolve=>init=resolve)
globalThis.setTimeout=(fn,ms,...args)=>{
  const id=++timerId
  timers.add(id)
  sleepMs(ms||0).then(()=>{if(timers.delete(id))fn(...args)})
  return id
}
globalThis.clearTimeout=id=>timers.delete(id)
globalThis.console={log(){},info(){},warn(){},error(){},debug(){}}
const buffer={
  from:(value,encoding='utf8')=>typeof value==='string'?new Uint8Array(JSON.parse(codec('decode',value,encoding))):new Uint8Array(value),
  bufToString:(value,encoding='utf8')=>codec('encode',JSON.stringify(Array.from(value)),encoding)
}
const b64=value=>buffer.bufToString(typeof value==='string'?buffer.from(value):value,'base64')
const bytes=(op,...args)=>buffer.from(transform(op,...args),'base64')
globalThis.lx={
  env:'mobile', version:'2.0.0', currentScriptInfo:scriptInfo,
  EVENT_NAMES:{inited:'inited',request:'request',updateAlert:'updateAlert'},
  on(event,fn){listeners[event]=fn},
  send(event,data){if(event==='inited')init(data);return Promise.resolve()},
  request(url,options,cb){
    if(typeof options==='function'){cb=options;options={}}
    let cancelled=false
    network(url,JSON.stringify(options||{})).then(raw=>{
      const res=JSON.parse(raw)
      if(cancelled)return
      if(res.statusCode>=400)failedStatus=res.statusCode
      cb(null,res,res.body)
    },err=>{if(!cancelled)cb(err,null,null)})
    return ()=>{cancelled=true}
  },
  utils:{
    buffer,
    crypto:{
      md5:value=>codec('md5',String(value),''),
      randomBytes:n=>bytes('random',String(n)),
      aesEncrypt:(data,mode,key,iv)=>bytes('aes',b64(data),mode,b64(key),b64(iv||[])),
      rsaEncrypt:(data,key)=>bytes('rsa',b64(data),typeof key==='string'?key:buffer.bufToString(key))
    },
    zlib:{
      deflate:async data=>bytes('deflate',b64(data)),
      inflate:async data=>bytes('inflate',b64(data))
    }
  }
}
async function dispatch(input){
  const info=await initialized
  if(!info || info.status===false || !info.sources)throw Error(info?.message||'初始化失败')
  if(!input)return JSON.stringify(info.sources)
  if(typeof listeners.request!=='function')throw Error('LX_NO_LISTENER')
  failedStatus=0
  try {
    const result=await listeners.request(input)
    if(!result && failedStatus)throw Error('HTTP '+failedStatus)
    return JSON.stringify(result??null)
  }catch(err){
    if(failedStatus)throw Error('LX_HTTP_'+failedStatus)
    throw err
  }
}
