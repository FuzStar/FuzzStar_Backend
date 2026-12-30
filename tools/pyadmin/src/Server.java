package com.fuzstar.pass;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.security.KeyStore;
import java.util.concurrent.*;
import javax.net.ssl.*;
import com.sun.net.httpserver.*;
import org.json.*;
import static com.fuzstar.pass.Proof.*;

public class Server{
 static final Path dir=Path.of("private");
 static final String host=System.getenv().getOrDefault("PASS_HOST","localhost:3009");
 static final String origin="https://"+host;
 static Gate gate;
 static final Map<String,Long> nonces=new ConcurrentHashMap<>();
 static final Map<String,Integer> counts=new ConcurrentHashMap<>();
 static void send(HttpExchange x,int code,String type,byte[] body)throws IOException{
  x.getResponseHeaders().set("Content-Type",type+"; charset=utf-8");
  x.sendResponseHeaders(code,body.length);x.getResponseBody().write(body);
 }
 static JSONObject action(String cmd,JSONObject data,String sid)throws Exception{
  switch(cmd){
   case "begin": return gate.begin(false);
   case "activate":return gate.begin(true);
   case "scan":return gate.challenge(data.getString("id"),false);
   case "approve":return gate.submit(data);
   case "wait":case "cancel":return gate.poll(data.getString("id"),data.getString("owner"),cmd.equals("cancel"));
   case "nonce":{
    String once=id();nonces.put(sid+"."+once,Gate.now()+60000);return new JSONObject().put("nonce",once);
   }
   default:
    Long exp=nonces.remove(sid+"."+data.getString("nonce"));Gate.require(exp!=null&&exp>Gate.now());
    return gate.run(sid,cmd,data);
  }
 }
 static void request(HttpExchange x){
  try{
   Headers hdr=x.getResponseHeaders();
   hdr.set("Cache-Control","no-store");hdr.set("X-Content-Type-Options","nosniff");
   hdr.set("Content-Security-Policy","default-src 'self'; img-src 'self' data:; form-action 'none'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'");
   hdr.set("Referrer-Policy","no-referrer");hdr.set("X-Frame-Options","DENY");
   Headers in=x.getRequestHeaders();
   Gate.require(host.equalsIgnoreCase(in.getFirst("Host"))||(host.equals("localhost:3009")&&"10.0.2.2:3009".equals(in.getFirst("Host"))));
   String path=x.getRequestURI().getPath();
   Gate.require(path.matches("/api/[a-z]+")&&x.getRequestMethod().equals("POST")&&"application/json".equals(in.getFirst("Content-Type"))&&"FZ1".equals(in.getFirst("X-Pass")));
   String cmd=path.substring(5);
   if(!Set.of("activate","scan","approve").contains(cmd)||in.containsKey("Origin"))Gate.require(origin.equals(in.getFirst("Origin")));
   String sid=Optional.ofNullable(in.getFirst("X-Session")).orElse("");
   Gate.require(sid.length()<=48);
   if(counts.merge(cmd,1,Integer::sum)>(cmd.equals("wait")?2400:cmd.equals("begin")||cmd.equals("activate")?30:120)){
    send(x,429,"application/json",bytes("{}"));return;
   }
   byte[] body=x.getRequestBody().readNBytes(100001);Gate.require(body.length<=100000);
   JSONObject r=action(cmd,new JSONObject(new String(body,"UTF-8")),sid);
   send(x,200,"application/json",bytes(r.toString()));
  }catch(Exception err){try{send(x,403,"application/json",bytes("{\"error\":\"申请无效、已过期或无权限\"}"));}catch(Exception ignored){}}
  finally{x.close();}
 }
 public static void main(String[] args)throws Exception{
  Gate.require(host.equals("localhost:3009")||host.equals("pass.fuzstar.com"));
  Files.createDirectories(dir);
  Path file=dir.resolve(host.startsWith("localhost")?"local-users.json":"users.json");
  try(var channel=java.nio.channels.FileChannel.open(dir.resolve("lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);var lock=channel.tryLock()){
   Gate.require(lock!=null);
   gate=new Gate(origin,file);
   char[] pass=Files.readString(dir.resolve("tls.pass")).trim().toCharArray();
   KeyStore ks=KeyStore.getInstance("PKCS12");
   try(InputStream input=Files.newInputStream(dir.resolve("tls.p12"))){ks.load(input,pass);}
   KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());km.init(ks,pass);
   SSLContext ctx=SSLContext.getInstance("TLSv1.3");ctx.init(km.getKeyManagers(),null,rng);
   HttpsServer server=HttpsServer.create(new InetSocketAddress("127.0.0.1",3009),32);
   server.setHttpsConfigurator(new HttpsConfigurator(ctx));
   server.createContext("/",Server::request);
   server.setExecutor(new ThreadPoolExecutor(4,10,1,TimeUnit.MINUTES,new ArrayBlockingQueue<>(48),new ThreadPoolExecutor.AbortPolicy()));
   Executors.newSingleThreadScheduledExecutor().scheduleAtFixedRate(()->{counts.clear();nonces.values().removeIf(t->t<Gate.now());gate.clean();},60,60,TimeUnit.SECONDS);
   server.start();new CountDownLatch(1).await();
  }
 }
}
