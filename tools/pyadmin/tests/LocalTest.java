package com.fuzstar.pass;
import static com.fuzstar.pass.Proof.*;
import java.nio.file.*;
import org.json.*;
import com.google.zxing.common.*;
public class LocalTest{
 interface Run {void go()throws Exception;}
 static void reject(Run work)throws Exception{try{work.go();}catch(Exception e){return;}throw new AssertionError();}
 static JSONObject enrollment(Gate g,String role)throws Exception{
  String s=g.issue(role,role);
  JSONObject c=new JSONObject(new String(d(s.substring(5)),"UTF-8"));
  JSONObject next=keys(),start=g.begin(true);
  JSONObject e=seal(c,start,pub(next));
  g.submit(e);reject(()->g.submit(e));c.put("keys",next);
  return c;
 }
 public static void main(String[] args)throws Exception{
  Path p=Files.createTempDirectory("pass-test").resolve("users.json");
  Gate g=new Gate("https://localhost:3009",p);
  JSONObject c=enrollment(g,"ROOT");System.out.println("activated");
  JSONObject pair=g.begin(false);String tid=pair.getString("id"),owner=pair.getString("owner");
  BitMatrix m=Mark.matrix(tid);
  reject(()->new com.google.zxing.qrcode.decoder.Decoder().decode(m.clone()));
  byte[] frame=new byte[450*450];java.util.Arrays.fill(frame,(byte)255);
  for(int y=0;y<370;y++)for(int x=0;x<370;x++)if(m.get(x/10,y/10))frame[(y+40)*450+x+40]=0;
  Gate.require(Mark.scan(frame,450,450).equals(tid));
  JSONObject challenge=g.challenge(tid,false);
  JSONObject e=seal(c,challenge,null);
  JSONObject msg=open(g.pending.get(tid).kem(),challenge.getString("context"),e);
  for(String field:new String[]{"ml","sl"}){
   JSONObject altered=new JSONObject(msg.toString());byte[] corrupt=d(altered.getString(field));corrupt[0]^=1;altered.put(field,b(corrupt));
   Gate.require(!verify(pub(c.getJSONObject("keys")),challenge.getString("context"),challenge.getString("kem"),altered));
  }
  g.submit(e);reject(()->g.submit(e));reject(()->g.poll(tid,"other",false));
  String token=g.poll(tid,owner,false).getString("session");reject(()->g.poll(tid,owner,false));
  g.run(token,"list",new JSONObject());
  JSONObject a=enrollment(g,"REVIEW"),pair2=g.begin(false);
  g.submit(seal(a,g.challenge(pair2.getString("id"),false),null));
  String secondary=g.poll(pair2.getString("id"),pair2.getString("owner"),false).getString("session");
  reject(()->g.run(secondary,"list",new JSONObject()));
  g.run(token,"revoke",new JSONObject().put("id",a.getString("id")));
  reject(()->g.run(secondary,"me",new JSONObject()));
  g.run(token,"logout",new JSONObject());reject(()->g.run(token,"me",new JSONObject()));
  Files.delete(p);Files.delete(p.getParent());
  System.out.println("PASS: private symbol, activation, dual signatures, one-time approval, desk binding, roles, revocation, logout");
 }
}
