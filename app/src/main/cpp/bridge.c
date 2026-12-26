#include <jni.h>
#include <mgba/flags.h>
#include <mgba/core/core.h>
#include <mgba/core/blip_buf.h>
#include <mgba/core/cheats.h>
#include <mgba/gba/core.h>
#include <mgba-util/vfs.h>

#define FN(name) Java_io_noa_pocket_Mgba_##name
#define ARGS JNIEnv* e, jobject self, jlong handle
typedef struct {
 struct mCore* core;
 color_t pixels[240*160];
} Machine;
#define M ((Machine*)(intptr_t)handle)
#define C (M->core)

static void destroy(Machine* machine) {
 struct mCore* core = machine->core;
 mCoreConfigDeinit(&core->config);
 core->deinit(core);
 free(machine);
}

JNIEXPORT jlong FN(open)(JNIEnv* e, jobject self, jstring path, jbyteArray save) {
 Machine* m = calloc(1,sizeof(*m));
 if (!m) return 0;
 struct mCore* c = m->core = GBACoreCreate();
 if (!c || !c->init(c)) { free(m); return 0; }
 mCoreInitConfig(c,"noa");
 c->setVideoBuffer(c,m->pixels,240);
 c->setAudioBufferSize(c,2048);
 for(int i=0;i<2;i++) blip_set_rates(c->getAudioChannel(c,i),c->frequency(c),48000);
 const char* p = (*e)->GetStringUTFChars(e,path,NULL);
 bool ok = mCoreLoadFile(c,p);
 (*e)->ReleaseStringUTFChars(e,path,p);
 if (!ok) { destroy(m); return 0; }
 jsize len = (*e)->GetArrayLength(e,save);
 jbyte* bytes = len ? (*e)->GetByteArrayElements(e,save,NULL) : NULL;
 struct VFile* vf = VFileMemChunk(bytes,len);
 if(bytes) (*e)->ReleaseByteArrayElements(e,save,bytes,JNI_ABORT);
 if(!vf || !c->loadSave(c,vf)) { destroy(m); return 0; }
 c->reset(c);
 return (jlong)(intptr_t)m;
}
JNIEXPORT void FN(close)(ARGS){destroy(M);}
JNIEXPORT void FN(reset)(ARGS){C->reset(C);}
JNIEXPORT jint FN(frame)(ARGS,jint keys,jintArray out,jshortArray pcm){
 C->setKeys(C,keys&1023);
 C->runFrame(C);
 if(out && (*e)->GetArrayLength(e,out)>=38400){
  jint* dst=(*e)->GetIntArrayElements(e,out,NULL);
  for(int i=0;i<38400;i++){
   unsigned v=M->pixels[i];
   dst[i]=0xff000000 | ((v&255)<<16) | (v&0xff00) | ((v>>16)&255);
  }
  (*e)->ReleaseIntArrayElements(e,out,dst,0);
 }
 short buf[4096];
 int n=blip_read_samples(C->getAudioChannel(C,0),buf,2048,1);
 int r=blip_read_samples(C->getAudioChannel(C,1),buf+1,2048,1);
 if(r<n)n=r;
 if((*e)->GetArrayLength(e,pcm)<2*n)return 0;
 (*e)->SetShortArrayRegion(e,pcm,0,2*n,buf);
 return 2*n;
}
JNIEXPORT jbyteArray FN(snapshot)(ARGS,jboolean state){
 void* buf=NULL;
 size_t size;
 if(state){
  size=C->stateSize(C);
  buf=malloc(size);
  if(!buf || !C->saveState(C,buf)){free(buf);return NULL;}
 }else size=C->savedataClone(C,&buf);
 jbyteArray result=(*e)->NewByteArray(e,size);
 if(size && result)(*e)->SetByteArrayRegion(e,result,0,size,buf);
 free(buf);
 return result;
}
JNIEXPORT jboolean FN(restore)(ARGS,jbyteArray state){
 if((*e)->GetArrayLength(e,state)!=C->stateSize(C))return false;
 jbyte* data=(*e)->GetByteArrayElements(e,state,NULL);
 bool ok=C->loadState(C,data);
 (*e)->ReleaseByteArrayElements(e,state,data,JNI_ABORT);
 return ok;
}
JNIEXPORT jbyteArray FN(ram)(ARGS){
 jbyteArray out=(*e)->NewByteArray(e,0x40000);
 jbyte block[4096];
 for(int offset=0;offset<0x40000;offset+=4096){
  for(int i=0;i<4096;i++)block[i]=C->busRead8(C,0x02000000+offset+i);
  (*e)->SetByteArrayRegion(e,out,offset,4096,block);
 }
 return out;
}
JNIEXPORT void FN(write)(ARGS,jint offset,jint value,jint size){
 if(size<1||size>4||offset<0||offset>0x40000-size)return;
 for(int i=0;i<size;i++)C->busWrite8(C,0x02000000+offset+i,value>>(8*i));
}
JNIEXPORT void FN(clear)(ARGS){
 struct mCheatDevice* d=C->cheatDevice(C);
 while(mCheatSetsSize(&d->cheats)){
  struct mCheatSet* s=*mCheatSetsGetPointer(&d->cheats,0);
  s->enabled=false;
  mCheatRefresh(d,s);
  mCheatRemoveSet(d,s);
  mCheatSetDeinit(s);
 }
}
JNIEXPORT jboolean FN(cheat)(ARGS,jstring lines,jint type){
 struct mCheatDevice* d=C->cheatDevice(C);
 struct mCheatSet* s=d->createSet(d,"NOA");
 const char* text=(*e)->GetStringUTFChars(e,lines,NULL);
 char* copy=strdup(text);
 (*e)->ReleaseStringUTFChars(e,lines,text);
 char* context=NULL;
 bool ok=false;
 for(char* line=strtok_r(copy,"\n",&context);line;line=strtok_r(NULL,"\n",&context)){
  ok=mCheatAddLine(s,line,type);
  if(!ok)break;
 }
 free(copy);
 if(ok)mCheatAddSet(d,s);
 else {mCheatSetDeinit(s);}
 return ok;
}
