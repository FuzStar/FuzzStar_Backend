'use strict'
const $=s=>document.querySelector(s)
const roles={ROOT:'最高管理员',REVIEW:'内容审核员',COMMUNITY:'社区管理员',AUDIT:'审计员'}
let session='',timer,expiry,current
async function send(op,data={}){
 const headers={'Content-Type':'application/json','X-Pass':'FZ1'}
 if(session)headers['X-Session']=session
 const res=await fetch('/api/'+op,{method:'POST',headers,body:JSON.stringify(data),credentials:'omit',signal:AbortSignal.timeout(15000)})
 if(!res.ok)throw Error(res.status===429?'请求频繁，请稍后再试':'请求无效、已过期或无权限')
 return res.json()
}
async function act(name,params={}){const {nonce}=await send('nonce');return send(name,{...params,nonce})}
function expired(text){
 clearTimeout(timer);$('#refresh').hidden=false;$('#refresh').disabled=false;$('#mark').hidden=true;$('#mark').removeAttribute('src')
 $('#state').textContent=text;$('#pin').textContent='';current=null
}
async function start(){
 $('#refresh').disabled=true
 try{
  current=await send('begin')
  $('#refresh').hidden=true;$('#mark').src='data:image/svg+xml;charset=utf-8,'+encodeURIComponent(current.image);$('#mark').hidden=false
  $('#pin').textContent=current.code
  $('#state').textContent='请核对手机与电脑上的数字'
  timer=setTimeout(poll,1800)
 }catch(e){expired(e.message)}
}
async function poll(){
 if(!current)return
 if(Date.now()>=current.expires)return expired('登录码已过期，请重新生成')
 try{
  const u=await send('wait',{id:current.id,owner:current.owner})
  if(u.waiting){timer=setTimeout(poll,1800);return}
  current=null;session=u.session;$('#person').textContent=u.name;$('#level').textContent=roles[u.role]
  $('#ticket').classList.add('ok');$('.front').inert=true;$('.back').inert=false;$('#exit').hidden=false
  $('#mark').removeAttribute('src')
  expiry=setTimeout(exit,900000)
 }catch(e){expired(e.message)}
}
async function exit(){
 clearTimeout(expiry)
 try{if(session)await act('logout')}finally{session='';location.reload()}
}
async function users(){
 const result=await act('list')
 $('#users').replaceChildren()
 for(const u of result.users){
  const row=document.createElement('div'),name=document.createElement('strong'),meta=document.createElement('small')
  name.textContent=u.name;meta.textContent=roles[u.role]+' · '+(u.active?'已激活':'待激活')
  row.className='row';row.append(name,meta)
  if(u.name!==$('#person').textContent){
   const b=document.createElement('button')
   b.textContent='撤销';b.onclick=async()=>{
    if(!confirm('撤销 '+u.name+' 的密钥及所有登录会话？'))return
    b.disabled=true
    try{await act('revoke',{id:u.id});await users()}catch(e){$('#news').textContent=e.message;b.disabled=false}
   }
   row.append(b)
  }
  $('#users').append(row)
 }
}
$('#enter').onclick=async()=>{
 try{
  const u=await act('me')
  $('#ticket').hidden=true;$('#desk').hidden=false;$('#greeting').textContent=u.name
  $('#scope').textContent=roles[u.role]+' · '+(u.role==='ROOT'?'可签发和撤销通行证':'已验证身份，业务权限待关联')
  if(u.role==='ROOT'){$('#owner').hidden=false;await users()}
  else{
   $('#scope').textContent=roles[u.role]+' · '+({COMMUNITY:'本人及审核员授权状态',REVIEW:'我的设备',AUDIT:'通行证审计'})[u.role]
   const data=await act('roster')
   for(const item of data.records){
    const line=document.createElement('p')
    line.textContent=item.name+' · '+roles[item.role]+' · '+(item.revoked?'已撤销':item.active?'已激活':'待激活')
    $('#desk').append(line)
   }
  }
 }catch{await exit()}
}
$('form').onsubmit=async e=>{
 e.preventDefault()
 const name=$('input').value.trim(),role=$('select').value
 if(!name||!confirm('为 '+name+' 签发「'+roles[role]+'」通行证？'))return
 $('form button').disabled=true
 try{
  const r=await act('issue',{name,role})
  $('textarea').value=r.key;$('dialog').showModal();$('input').value=''
  await users()
 }catch(e){$('#news').textContent=e.message}
 finally{$('form button').disabled=false}
}
$('#copy').onclick=async()=>{
 try{await navigator.clipboard.writeText($('textarea').value);$('#copy').textContent='已复制，请及时清空剪贴板'}
 catch{$('textarea').select()}
}
$('dialog').onclose=()=>{$('textarea').value='';$('#copy').textContent='复制私钥'}
$('#hide').onclick=()=>$('dialog').close()
$('#exit').onclick=exit
$('#refresh').onclick=start
$('.back').inert=true
addEventListener('pagehide',()=>{clearTimeout(timer);$('textarea').value='';session='';if(current)fetch('/api/cancel',{method:'POST',headers:{'Content-Type':'application/json','X-Pass':'FZ1'},body:JSON.stringify({id:current.id,owner:current.owner}),keepalive:true}).catch(()=>{})})
addEventListener('pageshow',e=>{if(e.persisted)location.reload()})
start()
