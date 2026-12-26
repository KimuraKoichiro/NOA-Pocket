package io.noa.pocket

import android.app.*
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import java.io.*
import java.nio.*
import java.util.concurrent.TimeUnit

// CI only. Runs on a clean AVD. Inject fixture data without requiring a
// document provider. This is a rendering smoke test, not a navigation test.
class ScreenRunner:Instrumentation(){
    override fun onCreate(arguments:Bundle?){super.onCreate(arguments);start()}
    override fun onStart(){
        val result=Bundle()
        try{
            val ctx=targetContext
            val lib=Library(ctx.filesDir)
            check(lib.games().isEmpty()&&!lib.settings.exists())
            val buf=ByteBuffer.allocate(32768).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(0xea00002e.toInt()).put(0xb2,0x96.toByte()).put(0xbd,(-0x19-0x96).toByte())
            buf.position(192)
            for(i in intArrayOf(0xe3a00301.toInt(),0xe3a01b01.toInt(),0xe3811003.toInt(),0xe1c010b0.toInt(),
                0xe3a00406.toInt(),0xe3a0101f.toInt(),0xe1c010b0.toInt(),0xeafffffe.toInt()))buf.putInt(i)
            val game=Game(lib.root.resolve(uid()))
            fun version(i:Int):Vault{
                val bytes=buf.array().copyOf()
                bytes[300]=i.toByte()
                val name="Pixel_$i.gba"
                return game.add(bytes,inspect(name,bytes)+("version" to "$i"))
            }
            val v=version(1);val next=version(2)
            val g=game.change("title" to "Pixel","active" to v.dir.name,"time" to "1000","last" to stamp().toString())
            v.save(ByteArray(32768))
            lib.settings.store(mapOf("dev" to "1","lang" to "ja"))
            val zip=ByteArrayOutputStream()
            lib.pack(zip)
            val restored=lib.stage(zip.toByteArray().inputStream())
            val app=startActivitySync(Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            fun field(key:String):Any=app.javaClass.getDeclaredField(key).apply{isAccessible=true}.get(app)
            @Suppress("UNCHECKED_CAST")
            fun set(key:String,value:Any){
                (field(key+"\$delegate") as androidx.compose.runtime.MutableState<Any>).value=value
            }
            val engine=field("engine") as Engine
            engine.worker.submit{}.get(20,TimeUnit.SECONDS)
            val pics=ctx.filesDir.resolve("shots");pics.mkdirs()
            fun show(n:Int){
                runOnMainSync{
                    set("pages",if(n in listOf(1,2,8,33,38))listOf(n)else listOf(1,n))
                }
                waitForIdleSync()
                Thread.sleep(600)
                val screen=checkNotNull(uiAutomation.takeScreenshot())
                pics.resolve("UI-%02d.png".format(n)).outputStream().use{check(screen.compress(Bitmap.CompressFormat.PNG,100,it))}
                screen.recycle()
            }
            runOnMainSync{
                set("proposal",next);set("pending",restored)
                set("choices",listOf("Pixel.sav" to ByteArray(32768),"Pixel.srm" to ByteArray(32768){1}))
            }
            for(n in listOf(38,39,1,2,8,9,33,34,35,36,40,41,42,43,44))show(n)
            runOnMainSync{set("selected",g)}
            for(n in listOf(3,4,5,10,11,12,13,15,16,17,18,19,20,21,22,23,24,26,27,31,37))show(n)
            engine.worker.submit{
                engine.open(g,v,false);repeat(10){engine.step()};engine.save(1)
            }.get(20,TimeUnit.SECONDS)
            runOnMainSync{set("running",true)}
            engine.submit{engine.play()}
            show(6)
            engine.worker.submit{engine.pause()}.get(10,TimeUnit.SECONDS)
            check(engine.frames>10)
            for(n in listOf(7,14,25,28,29,30,32))show(n)
            engine.worker.submit{engine.close()}.get(10,TimeUnit.SECONDS)
            check(pics.listFiles()!!.size==44)
            result.putString("status","NOA_SCREEN_OK")
            finish(Activity.RESULT_OK,result)
        }catch(t:Throwable){
            result.putString("error",t.stackTraceToString())
            finish(Activity.RESULT_CANCELED,result)
        }
    }
}
