package com.fuzstar.pass;
import com.google.zxing.*;
import com.google.zxing.common.*;
import com.google.zxing.qrcode.detector.Detector;
import com.google.zxing.qrcode.decoder.Decoder;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.google.zxing.qrcode.encoder.*;
import java.util.*;
public class Mark{
 // FZ1 visual framing. The transformed modules carry only a short-lived random lookup ID.
 // Authentication relies on signed challenges, never on this layout.
 static void transform(BitMatrix m){
  if(m.getWidth()!=37||m.getHeight()!=37)throw new IllegalArgumentException();
  for(int y=10;y<27;y++)for(int x=9;x<37;x++)if((x*11+y*7)%5<3)m.flip(x,y);
 }
 public static BitMatrix matrix(String id)throws Exception{
  Map<EncodeHintType,Object> hints=new EnumMap<>(EncodeHintType.class);hints.put(EncodeHintType.QR_VERSION,5);
  ByteMatrix raw=Encoder.encode("FZ1."+id,ErrorCorrectionLevel.M,hints).getMatrix();
  BitMatrix m=new BitMatrix(37);
  for(int y=0;y<37;y++)for(int x=0;x<37;x++)if(raw.get(x,y)==1)m.set(x,y);
  transform(m);return m;
 }
 public static String svg(String id)throws Exception{
  BitMatrix m=matrix(id);StringBuilder s=new StringBuilder("<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 45 45' shape-rendering='crispEdges'><rect width='45' height='45' fill='white'/><path fill='#15191e' d='");
  for(int y=0;y<37;y++)for(int x=0;x<37;x++)if(m.get(x,y))s.append("M").append(x+4).append(" ").append(y+4).append("h1v1h-1z");
  return s.append("'/></svg>").toString();
 }
 public static String scan(byte[] pixels,int w,int h)throws Exception{
  LuminanceSource src=new PlanarYUVLuminanceSource(pixels,w,h,0,0,w,h,false);
  BitMatrix m=new Detector(new HybridBinarizer(src).getBlackMatrix()).detect().getBits();
  transform(m);
  String data=new Decoder().decode(m).getText();
  if(!data.matches("FZ1\\.[A-Za-z0-9_-]{43}"))throw new IllegalArgumentException();
  return data.substring(4);
 }
}
