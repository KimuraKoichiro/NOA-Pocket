package io.noa.pocket;

interface Core {
 long open(String path, byte[] battery);
 void close(long h);
 void reset(long h);
 int frame(long h,int keys,int[] pixels,short[] samples);
 byte[] snapshot(long h,boolean state);
 boolean restore(long h,byte[] state);
 byte[] ram(long h);
 void write(long h,int offset,int value,int size);
 void clear(long h);
 boolean cheat(long h,String lines,int type);
 String version();
 String platform();
}

public final class Mgba implements Core {
 static { System.loadLibrary("noa"); }
 public String version(){return "0.10.5";}
 public String platform(){return "GBA";}
 public native long open(String path,byte[] battery);
 public native void close(long h);
 public native void reset(long h);
 public native int frame(long h,int keys,int[] pixels,short[] samples);
 public native byte[] snapshot(long h,boolean state);
 public native boolean restore(long h,byte[] state);
 public native byte[] ram(long h);
 public native void write(long h,int offset,int value,int size);
 public native void clear(long h);
 public native boolean cheat(long h,String lines,int type);
}
