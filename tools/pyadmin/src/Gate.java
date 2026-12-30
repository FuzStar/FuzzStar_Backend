package com.fuzstar.pass;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import static com.fuzstar.pass.Proof.*;

final class Gate{
 final String origin;
 final Path file;
 final JSONObject users;
 static final Set<String> ROLES=Set.of("ROOT","COMMUNITY","REVIEW","AUDIT");
 static void require(boolean ok){if(!ok)throw new SecurityException();}
 static long now(){return System.currentTimeMillis();}
 record Ticket(String purpose,String owner,String text,String code,long expires,AsymmetricCipherKeyPair kem){}
 record Session(String uid,long expires){}
 final Map<String,Ticket> pending=new HashMap<>();
 final Map<String,String> approved=new HashMap<>();
 final Map<String,Session> sessions=new HashMap<>();

 Gate(String host,Path f)throws Exception{
  origin=host;file=f;users=Files.exists(file)?new JSONObject(Files.readString(file)):new JSONObject();
 }
 void save()throws Exception{
  Path tmp=Files.createTempFile(file.toAbsolutePath().getParent(),"public-",".tmp");
  Files.writeString(tmp,users.toString());
  Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
 }
 synchronized String issue(String name,String role)throws Exception{
  require(ROLES.contains(role)&&name.matches("[\\p{L}0-9_.-]{1,32}"));
  for(String uid:users.keySet()){JSONObject u=users.getJSONObject(uid);require(!u.getString("name").equals(name)||u.optBoolean("revoked"));}
  String uid=id();JSONObject key=keys();
  users.put(uid,new JSONObject().put("name",name).put("role",role).put("pub",pub(key)).put("created",now()).put("active",false));
  try{save();}catch(Exception e){users.remove(uid);throw e;}
  return "FZK1."+b(bytes(new JSONObject().put("id",uid).put("keys",key).put("origin",origin).toString()));
 }
 synchronized void clean(){
  pending.values().removeIf(t->now()>=t.expires);
  approved.keySet().retainAll(pending.keySet());
  sessions.values().removeIf(s->now()>=s.expires);
 }
 synchronized JSONObject begin(boolean init)throws Exception{
  clean();require(pending.size()<100);
  String uid=id(),owner=id(),code=String.format(Locale.ROOT,"%06d",rng.nextInt(1000000));
  String purpose=init?"ACTIVATE":"LOGIN";
  long end=now()+180000;
  Ticket t=new Ticket(purpose,owner,origin+"|"+purpose+"|"+uid+"|"+end+"|"+code,code,end,kem());
  pending.put(uid,t);
  if(init)return challenge(uid,true);
  return new JSONObject().put("id",uid).put("owner",owner).put("code",code).put("expires",end).put("image",Mark.svg(uid));
 }
 synchronized JSONObject challenge(String uid,boolean init)throws Exception{
  clean();Ticket t=pending.get(uid);
  require(t!=null&&!approved.containsKey(uid)&&init==t.purpose.equals("ACTIVATE"));
  return new JSONObject().put("id",uid).put("context",t.text).put("kem",encapsulationKey(t.kem)).put("code",t.code);
 }
 synchronized JSONObject submit(JSONObject envelope)throws Exception{
  clean();String tid=envelope.getString("id");Ticket t=pending.get(tid);
  require(t!=null&&!approved.containsKey(tid));
  JSONObject payload=open(t.kem,t.text,envelope);
  String uid=payload.getString("id");
  if(users.length()==0&&Files.isRegularFile(file)){
   JSONObject init=new JSONObject(Files.readString(file));
   for(String k:init.keySet())users.put(k,init.getJSONObject(k));
  }
  JSONObject u=users.getJSONObject(uid);
  boolean init=t.purpose.equals("ACTIVATE");
  require(!u.optBoolean("revoked")&&init!=u.getBoolean("active")&&init==payload.has("next"));
  require(verify(u.getJSONObject("pub"),t.text,encapsulationKey(t.kem),payload)&&now()<t.expires);
  if(init){
   require(now()-u.getLong("created")<86400000);
   JSONObject next=payload.getJSONObject("next");
   require(d(next.getString("m")).length==2592&&d(next.getString("s")).length==64);
   JSONObject before=u.getJSONObject("pub");
   u.put("pub",new JSONObject().put("m",next.getString("m")).put("s",next.getString("s"))).put("active",true);
   try{save();}catch(Exception e){u.put("pub",before).put("active",false);throw e;}
   pending.remove(tid);
  }else approved.put(tid,uid);
  return info(uid);
 }
 JSONObject info(String uid)throws Exception{
  JSONObject u=users.getJSONObject(uid);require(!u.optBoolean("revoked"));
  return new JSONObject().put("id",uid).put("name",u.getString("name")).put("role",u.getString("role")).put("active",u.getBoolean("active"));
 }
 synchronized JSONObject poll(String tid,String owner,boolean cancel)throws Exception{
  clean();Ticket t=pending.get(tid);
  require(t!=null&&t.purpose.equals("LOGIN")&&t.owner.equals(owner));
  if(cancel){pending.remove(tid);approved.remove(tid);return new JSONObject();}
  if(!approved.containsKey(tid))return new JSONObject().put("waiting",true);
  pending.remove(tid);String uid=approved.remove(tid),token=id();
  JSONObject u=info(uid);
  sessions.put(token,new Session(uid,now()+900000));
  return u.put("session",token);
 }
 synchronized JSONObject run(String token,String action,JSONObject args)throws Exception{
  clean();Session session=sessions.get(token);require(session!=null);
  String uid=session.uid;JSONObject u=info(uid);
  if(action.equals("logout")){sessions.remove(token);return new JSONObject();}
  if(action.equals("me"))return u;
  if(action.equals("roster")){
   String role=u.getString("role");JSONArray a=new JSONArray();
   for(String k:users.keySet()){
    JSONObject entry=users.getJSONObject(k);
    boolean visible=k.equals(uid)||role.equals("ROOT")||role.equals("AUDIT")||role.equals("COMMUNITY")&&entry.getString("role").equals("REVIEW");
    if(visible&&(!entry.optBoolean("revoked")||role.equals("AUDIT")))a.put(new JSONObject().put("name",entry.getString("name")).put("role",entry.getString("role")).put("active",entry.getBoolean("active")).put("revoked",entry.optBoolean("revoked")));
   }
   return new JSONObject().put("records",a);
  }
  require(u.getString("role").equals("ROOT"));
  if(action.equals("list")){
   JSONArray a=new JSONArray();
   for(String k:users.keySet())if(!users.getJSONObject(k).optBoolean("revoked"))a.put(info(k));
   return new JSONObject().put("users",a);
  }
  if(action.equals("issue"))return new JSONObject().put("key",issue(args.getString("name"),args.getString("role")));
  if(action.equals("revoke")){
   String target=args.getString("id");require(!target.equals(uid));
   users.getJSONObject(target).put("revoked",true);save();
   sessions.values().removeIf(v->v.uid.equals(target));
   return new JSONObject();
  }
  throw new SecurityException();
 }
}
