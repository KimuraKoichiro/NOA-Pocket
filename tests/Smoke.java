package io.noa.pocket;
import java.nio.*;
import java.nio.file.*;
import java.util.Arrays;

public class Smoke {
 public static void main(String[] args) throws Exception {
  // Original ARM program sets mode 3, paints a red pixel and loops.
  ByteBuffer rom=ByteBuffer.allocate(32768).order(ByteOrder.LITTLE_ENDIAN);
  rom.putInt(0xea00002e).put(0xb2,(byte)0x96);
  rom.put(0xbd,(byte)(-0x19-0x96));
  rom.position(192);
  for(int n:new int[]{0xe3a00301,0xe3a01b01,0xe3811003,0xe1c010b0,
      0xe3a00406,0xe3a0101f,0xe1c010b0,0xeafffffe})rom.putInt(n);
  Path p=Files.createTempFile("noa",".gba");
  Files.write(p,rom.array());
  Core c=new Mgba();
  byte[] save=new byte[32768];save[1]=42;
  long h=c.open(p.toString(),save);
  assert h!=0;
  int[] pix=new int[38400];short[] pcm=new short[4096];
  int count=0;
  long start=System.nanoTime();
  for(int i=0;i<600;i++)count+=c.frame(h,i&1,pix,pcm);
  System.out.printf("600 frames %.2f ms, samples %d, pixel %08x%n",(System.nanoTime()-start)/1e6,count,pix[0]);
  assert count>900000 && (pix[0]&0xf80000)==0xf80000;
  assert Arrays.equals(c.snapshot(h,false),save);
  c.write(h,1,25,1);
  byte[] state=c.snapshot(h,true);
  c.write(h,1,42,1);
  assert c.ram(h)[1]==42;
  assert c.restore(h,state) && c.ram(h)[1]==25;
  assert !c.restore(h,save);
  c.reset(h);c.close(h);
  Files.delete(p);
 }
}
