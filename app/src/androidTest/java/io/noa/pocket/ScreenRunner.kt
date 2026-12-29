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
            val buf=ByteBuffer.allocate(131072).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(0xea00002e.toInt()).put(0xb2,0x96.toByte()).put(0xbd,(-0x19-0x96).toByte())
            buf.position(192)
            for(i in intArrayOf(0xe3a00301.toInt(),0xe3a01b01.toInt(),0xe3811003.toInt(),0xe1c010b0.toInt(),
                0xe3a00406.toInt(),0xe59f1014.toInt(),0xe59f2014.toInt(),
                0xe4913004.toInt(),0xe4803004.toInt(),0xe2522001.toInt(),0x1afffffb,0xeafffffe.toInt(),
                0x08000400,19200))buf.putInt(i)
            Tone.install(buf,236)
            // Original mode 3 test scene. ARM copies the ROM framebuffer to VRAM.
            buf.position(1024)
            for(y in 0 until 160)for(x in 0 until 240){
                val delta=x-162
                val dist=delta*delta+(y-61)*(y-61)
                val color=when{
                    y>=107->when{
                        kotlin.math.abs(delta)<(y-90)/2+(y*73%13)&&(y%5<2)->0xffc789
                        (x*27+y*11)%83<5&&y%4==0->0x88cad5
                        y<115->0x6488bd
                        y<133->0x5365a1
                        else->0x373977
                    }
                    y>103-x/3&&x>195->0x392859
                    y>70+x/3&&x<110->0x392859
                    y>99-kotlin.math.abs(x-140)/3+x%5->0x62468c
                    y>47+kotlin.math.abs(x-74)*2/3->if(x<74)0xa571a3 else 0x80589a
                    y>65+kotlin.math.abs(x-185)/2->0xab70a4
                    dist<729->0xffe5a1
                    y>85->0xffb38c
                    y>68->0xf69290
                    y>50->0xe37596
                    y>32->0xc66097
                    y>16->0x975497
                    else->0x724593
                }
                buf.putShort((((color shr 19) and 31) or ((color shr 6) and 992) or ((color shl 7) and 31744)).toShort())
            }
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
            lib.settings.store(mapOf("dev" to "1","lang" to "ja","theme" to "1","shell" to "#BCC5CF"))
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
            fun checkBar(lightBackground:Boolean){
                waitForIdleSync()
                Thread.sleep(200)
                runOnMainSync{
                    val window=app.window
                    val bars=androidx.core.view.WindowCompat.getInsetsController(window,window.decorView)
                    check(bars.isAppearanceLightStatusBars==lightBackground)
                    check(bars.isAppearanceLightNavigationBars==lightBackground)
                }
            }
            val initial=lib.settings.settings()
            checkBar(true)
            runOnMainSync{set("global",initial+("theme" to "2"))}
            checkBar(false)
            runOnMainSync{set("global",initial)}
            checkBar(true)
            for(n in listOf(38,39,1,2,8,9,33,34,35,36,40,41,42,43,44))show(n)
            runOnMainSync{set("selected",g)}
            for(n in listOf(3,4,5,10,11,12,13,15,16,17,18,19,20,21,22,23,24,26,27,31,37))show(n)
            engine.worker.submit{
                engine.open(g,v,false);repeat(10){engine.step()};engine.save(1)
                val png=engine.png()
                val bitmap=android.graphics.BitmapFactory.decodeByteArray(png,0,png.size)
                check(bitmap.getPixel(162,61)!=bitmap.getPixel(0,0))
            }.get(20,TimeUnit.SECONDS)
            runOnMainSync{set("running",true)}
            engine.submit{engine.play()}
            show(6)
            checkBar(true)
            runOnMainSync{set("global",initial+("shell" to "#252533"))}
            checkBar(false)
            ctx.filesDir.resolve("dark-shell.png").outputStream().use{
                check(uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,it))
            }
            runOnMainSync{set("global",initial)}
            checkBar(true)
            // Send actual pointer events after capture and check the engine input.
            fun padIn(view:android.view.View):Pad? {
                if(view is Pad)return view
                if(view is android.view.ViewGroup)for(i in 0 until view.childCount)padIn(view.getChildAt(i))?.let{return it}
                return null
            }
            runOnMainSync{
                val pad=checkNotNull(padIn(app.window.decorView))
                fun press(x:Float,y:Float,code:Int){
                    val now=android.os.SystemClock.uptimeMillis()
                    val event=android.view.MotionEvent.obtain(now,now,code,x*pad.width,y*pad.height,0)
                    pad.dispatchTouchEvent(event)
                    event.recycle()
                }
                press(.84f,.35f,0);check(engine.touch==1)
                press(.64f,.51f,2);check(engine.touch==2)
                press(.64f,.51f,1);check(engine.touch==0)
                repeat(2){
                    press(.87f,.82f,0);press(.87f,.82f,1)
                    check(engine.turbo==(it==0))
                }
            }
            // Exercise the live mGBA -> converter -> AudioTrack path, including
            // transitions. Discard pending samples from the previous mode first.
            fun mode(setting:String,turbo:Boolean){
                engine.worker.submit{
                    engine.options=initial+mapOf("speed" to "16","fastAudio" to setting)
                    engine.turbo=turbo
                }.get(5,TimeUnit.SECONDS)
                Thread.sleep(300)
                val before=engine.audioSignalFrames
                if(turbo&&setting=="0"){
                    Thread.sleep(300)
                    check(before==engine.audioSignalFrames){"TURBO mute still writing"}
                }else{
                    val deadline=android.os.SystemClock.elapsedRealtime()+5000
                    while(engine.audioSignalFrames-before<4800&&android.os.SystemClock.elapsedRealtime()<deadline){
                        Thread.sleep(50)
                    }
                    check(engine.audioSignalFrames-before>=4800){"No audio: speed=16 mode=$setting turbo=$turbo"}
                }
            }
            mode("2",true)
            mode("0",true)
            mode("1",true)
            mode("0",false)
            result.putString("audio","16x pitch, mute, speed and 1x resume PASS")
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
