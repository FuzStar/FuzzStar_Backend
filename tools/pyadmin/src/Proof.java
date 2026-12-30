package com.fuzstar.pass;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.JSONObject;
import org.bouncycastle.crypto.*;
import org.bouncycastle.crypto.digests.*;
import org.bouncycastle.crypto.engines.*;
import org.bouncycastle.crypto.generators.HKDFBytesGenerator;
import org.bouncycastle.crypto.params.HKDFParameters;
import org.bouncycastle.crypto.params.ParametersWithRandom;
import org.bouncycastle.crypto.prng.*;
import org.bouncycastle.pqc.crypto.mldsa.*;
import org.bouncycastle.pqc.crypto.slhdsa.*;
import org.bouncycastle.pqc.crypto.mlkem.*;

public final class Proof {
 static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
 static String b(byte[] v){return Base64.getUrlEncoder().withoutPadding().encodeToString(v);}
 static byte[] d(String v){return Base64.getUrlDecoder().decode(v);}
 static byte[] hash(String v)throws Exception{return MessageDigest.getInstance("SHA-384").digest(bytes(v));}
 static final SecureRandom entropy=new SecureRandom();
 static final SecureRandom rng=new SP800SecureRandomBuilder(entropy,false).setSecurityStrength(256).setEntropyBitsRequired(256)
   .setPersonalizationString(bytes("Fuzstar-Pass/1")).buildCTR(AESEngine.newInstance(),256,entropy.generateSeed(16),false);
 static byte[] rand(int n){byte[] x=new byte[n];rng.nextBytes(x);return x;}
 static String id(){return b(rand(32));}
 static final MLDSAParameters ML=MLDSAParameters.ml_dsa_87;
 static final SLHDSAParameters SL=SLHDSAParameters.shake_256s;
 static final MLKEMParameters K=MLKEMParameters.ml_kem_1024;
 static JSONObject keys()throws Exception{
  MLDSAKeyPairGenerator a=new MLDSAKeyPairGenerator();a.init(new MLDSAKeyGenerationParameters(rng,ML));
  SLHDSAKeyPairGenerator c=new SLHDSAKeyPairGenerator();c.init(new SLHDSAKeyGenerationParameters(rng,SL));
  AsymmetricCipherKeyPair p=a.generateKeyPair(),q=c.generateKeyPair();
  return new JSONObject().put("m",b(((MLDSAPrivateKeyParameters)p.getPrivate()).getSeed()))
   .put("s",b(((SLHDSAPrivateKeyParameters)q.getPrivate()).getEncoded()));
 }
 static JSONObject pub(JSONObject key)throws Exception{
  return new JSONObject().put("m",b(new MLDSAPrivateKeyParameters(ML,d(key.getString("m"))).getPublicKey()))
   .put("s",b(new SLHDSAPrivateKeyParameters(SL,d(key.getString("s"))).getPublicKey()));
 }
 static String fingerprint(JSONObject pub)throws Exception{return b(hash(pub.getString("m")+"."+pub.getString("s")));}
 static AsymmetricCipherKeyPair kem(){
  MLKEMKeyPairGenerator k=new MLKEMKeyPairGenerator();k.init(new MLKEMKeyGenerationParameters(rng,K));return k.generateKeyPair();
 }
 static String encapsulationKey(AsymmetricCipherKeyPair k){return b(((MLKEMPublicKeyParameters)k.getPublic()).getEncoded());}
 static byte[] crypt(boolean encrypt,byte[] shared,String ctx,byte[] nonce,byte[] input)throws Exception{
  HKDFBytesGenerator hk=new HKDFBytesGenerator(new SHA384Digest());
  hk.init(new HKDFParameters(shared,hash(ctx),bytes("Fuzstar-Pass/envelope/v1")));
  byte[] key=new byte[32];hk.generateBytes(key,0,32);
  try{
   Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
   c.init(encrypt?Cipher.ENCRYPT_MODE:Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));
   c.updateAAD(bytes(ctx));return c.doFinal(input);
  }finally{Arrays.fill(key,(byte)0);Arrays.fill(shared,(byte)0);}
 }
 static byte[] message(String ctx,String binding)throws Exception{return hash("Fuzstar-Pass/v1\n"+ctx+"\n"+binding);}
 static JSONObject seal(JSONObject credential,JSONObject challenge,JSONObject replacement)throws Exception{
  JSONObject keys=credential.getJSONObject("keys");
  String ctx=challenge.getString("context"),kem=challenge.getString("kem"),uid=credential.getString("id");
  JSONObject payload=new JSONObject().put("id",uid);
  if(replacement!=null)payload.put("next",replacement);
  byte[] msg=message(ctx,uid+"."+b(hash(kem))+"."+(replacement==null?"-":fingerprint(replacement)));
  MLDSASigner a=new MLDSASigner();a.init(true,new ParametersWithRandom(new MLDSAPrivateKeyParameters(ML,d(keys.getString("m"))),rng));
  a.update(msg,0,msg.length);payload.put("ml",b(a.generateSignature()));
  SLHDSASigner s=new SLHDSASigner();s.init(true,new ParametersWithRandom(new SLHDSAPrivateKeyParameters(SL,d(keys.getString("s"))),rng));
  payload.put("sl",b(s.generateSignature(msg)));
  SecretWithEncapsulation enc=new MLKEMGenerator(rng).generateEncapsulated(new MLKEMPublicKeyParameters(K,d(kem)));
  try{
   byte[] iv=rand(12);
   return new JSONObject().put("id",challenge.getString("id")).put("iv",b(iv)).put("wrapped",b(enc.getEncapsulation()))
    .put("body",b(crypt(true,enc.getSecret(),ctx,iv,bytes(payload.toString()))));
  }finally{enc.destroy();}
 }
 static JSONObject open(AsymmetricCipherKeyPair kp,String ctx,JSONObject data)throws Exception{
  byte[] secret=new MLKEMExtractor((MLKEMPrivateKeyParameters)kp.getPrivate()).extractSecret(d(data.getString("wrapped")));
  return new JSONObject(new String(crypt(false,secret,ctx,d(data.getString("iv")),d(data.getString("body"))),StandardCharsets.UTF_8));
 }
 static boolean verify(JSONObject key,String ctx,String kem,JSONObject data)throws Exception{
  String binding=data.getString("id")+"."+b(hash(kem))+"."+(data.has("next")?fingerprint(data.getJSONObject("next")):"-");
  byte[] msg=message(ctx,binding);
  MLDSASigner a=new MLDSASigner();a.init(false,new MLDSAPublicKeyParameters(ML,d(key.getString("m"))));
  a.update(msg,0,msg.length);
  SLHDSASigner s=new SLHDSASigner();s.init(false,new SLHDSAPublicKeyParameters(SL,d(key.getString("s"))));
  return a.verifySignature(d(data.getString("ml")))&&s.verifySignature(msg,d(data.getString("sl")));
 }
}
