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
  Tone.install(rom,220);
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
  int peak=0;
  for(short sample:pcm)peak=Math.max(peak,Math.abs((int)sample));
  System.out.println("Square wave peak: "+peak);
  assert peak>100;
  assert Arrays.equals(c.snapshot(h,false),save);
  c.write(h,1,25,1);
  byte[] state=c.snapshot(h,true);
  c.write(h,1,42,1);
  assert c.ram(h)[1]==42;
  assert c.restore(h,state) && c.ram(h)[1]==25;
  assert !c.restore(h,save);
  assert c.cheat(h,"32000000 001B",1);
  c.frame(h,0,pix,pcm);
  c.clear(h);
  c.reset(h);c.close(h);
  // Write 0x1f to SRAM via STRB, booting without an existing save.
  rom.putInt(220,0xe3a0040e).putInt(224,0xe5c01000).putInt(228,0xeafffffe);
  Files.write(p,rom.array());
  h=c.open(p.toString(),new byte[0]);
  assert h!=0;
  for(int i=0;i<5;i++)c.frame(h,0,pix,pcm);
  byte[] written=c.snapshot(h,false);
  assert written.length==32768 && written[0]==31;
  c.close(h);
  h=c.open(p.toString(),written);
  assert h!=0 && Arrays.equals(written,c.snapshot(h,false));
  c.close(h);
  Files.delete(p);
 }
}
