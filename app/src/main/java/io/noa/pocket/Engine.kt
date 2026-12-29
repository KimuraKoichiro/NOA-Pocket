package io.noa.pocket

import android.content.Context
import android.graphics.*
import android.media.*
import android.view.View
import java.io.ByteArrayOutputStream
import java.util.concurrent.*
import kotlin.math.*

class Display(context:Context):View(context){
    val image=Bitmap.createBitmap(240,160,Bitmap.Config.ARGB_8888)
    private val large=Bitmap.createBitmap(480,320,Bitmap.Config.ARGB_8888)
    private val scaled=IntArray(480*320)
    private var useScale=false
    @Volatile var filter="0"
    var lcd="0"
    private val paint=Paint()
    fun present(pixels:IntArray){
        val zoom=filter=="2"||filter=="3"
        if(zoom)scale2x(pixels,scaled,240,160)
        synchronized(image){
            useScale=zoom
            if(zoom)large.setPixels(scaled,0,480,0,0,480,320)
            else image.setPixels(pixels,0,240,0,0,240,160)
        }
        postInvalidateOnAnimation()
    }
    override fun onDraw(c:Canvas){
        paint.isFilterBitmap=filter=="1"||filter=="3"
        paint.alpha=255
        synchronized(image){c.drawBitmap(if(useScale)large else image,null,Rect(0,0,width,height),paint)}
        if(lcd!="0"){
            paint.color=0x44000000
            for(i in 0..160)c.drawLine(0f,height*i/160f,width.toFloat(),height*i/160f,paint)
            if(lcd=="1")for(i in 0..240)c.drawLine(width*i/240f,0f,width*i/240f,height.toFloat(),paint)
        }
    }
}
internal class Sound(low:Boolean, private val onError:(Throwable)->Unit) {
    private class Packet {
        val data=ShortArray(4096)
        var count=0
        var rate=1.0
        var setting:String?=null
        var volume=1f
    }
    // Reuse packets: at 16x the core produces nearly 960 chunks per second.
    private val free=ArrayBlockingQueue<Packet>(48).apply{repeat(48){add(Packet())}}
    private val ready=ArrayBlockingQueue<Packet>(48)
    private val pace=AudioPace()
    @Volatile private var running=true
    @Volatile var signalFramesWritten=0L
        private set
    private var previousMode:String?=null
    private var previousSpeed=1.0

    init {
        Thread({
            try{play(low)}
            catch(e:Exception){if(running)onError(e)}
            finally{running=false}
        },"NOA audio").start()
    }

    private fun play(low:Boolean){
        val track=AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(48000).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(max(if(low)8192 else 16384,AudioTrack.getMinBufferSize(48000,12,2)))
            .setPerformanceMode(if(low)AudioTrack.PERFORMANCE_MODE_LOW_LATENCY else AudioTrack.PERFORMANCE_MODE_NONE).build()
        try{
            val converter=TurboPcm { data,n->
                var offset=0
                while(running&&offset<n){
                    val count=track.write(data,offset,n-offset,AudioTrack.WRITE_BLOCKING)
                    check(count>0){"AudioTrack.write: $count"}
                    offset+=count
                    if(BuildConfig.DEBUG){
                        for(i in offset-count until offset){
                            if(data[i].toInt()!=0){
                                signalFramesWritten+=count/2
                                break
                            }
                        }
                    }
                }
            }
            track.play()
            var volume=-1f
            while(running){
                val packet=ready.poll(50,TimeUnit.MILLISECONDS)?:continue
                try{
                    if(volume!=packet.volume){
                        volume=packet.volume
                        track.setVolume(volume)
                    }
                    converter.process(packet.data,packet.count,packet.rate,packet.setting)
                }finally{free.add(packet)}
            }
        }finally{track.release()}
    }

    fun push(data:ShortArray,n:Int,speed:Double,setting:String?,volume:Float){
        if(!running||n==0)return
        val changed=previousMode!=setting||previousSpeed!=speed
        if(changed){
            while(true)free.add(ready.poll()?:break)
            previousMode=setting
            previousSpeed=speed
        }
        val rate=pace.update(speed,n/2,System.nanoTime())
        val muted=speed>1.0&&setting=="0"
        if(muted&&!changed)return
        val packet=free.poll()?:ready.poll()?:return
        packet.rate=rate
        packet.volume=volume
        packet.setting=setting
        packet.count=if(muted)0 else n
        data.copyInto(packet.data,0,0,packet.count)
        ready.add(packet)
    }
    fun stop(){running=false}
}

private fun Options.turboRate()=this["speed"]?.toDoubleOrNull()?.takeIf{it in 1.01..16.0}?:2.0

// All native calls, disk transactions and state transitions use the same worker.
class Engine(val error:(Throwable)->Unit){
    val worker=ScheduledThreadPoolExecutor(1)
    val core=Mgba()
    var handle=0L
    var game:Game?=null
    var vault:Vault?=null
    @Volatile var options:Options=emptyMap()
    @Volatile var screen:Display?=null
    @Volatile var touch=0
    @Volatile var external=0
    @Volatile var turbo=false
    @Volatile var frames=0L
    @Volatile var speedText=""
    val frozen=mutableMapOf<Int,Pair<Int,Int>>()
    var recorder:Recorder?=null
    fun stopRecording(){
        val r=recorder
        recorder=null
        r?.finish()
    }
    private var audio:Sound?=null
    val audioSignalFrames get()=audio?.signalFramesWritten?:0L
    private val pixels=IntArray(38400)
    private val pcm=ShortArray(4096)
    private var task:ScheduledFuture<*>?=null
    private var start=0L
    private var next=0L
    private var lastAuto=0L
    private var lastSave=0L
    private var measure=0L
    private var measured=0L
    fun submit(block:()->Unit){worker.execute{try{block()}catch(t:Exception){error(t)}}}
    fun open(g:Game,v:Vault,resume:Boolean){
        check(handle==0L)
        v.verify()
        val state=if(resume)requireNotNull(v.state(0)).first else null
        val h=core.open(v.rom.path,v.read())
        check(h!=0L){"mGBA"}
        try{
            if(state!=null)check(core.restore(h,state))
            core.applyCodes(h,g.info)
        }catch(t:Throwable){core.close(h);throw t}
        game=g;vault=v;handle=h;frames=0;turbo=false;pixels.fill(0xff000000.toInt())
        lastAuto=stamp();lastSave=stamp()
    }
    fun play(){
        if(handle==0L||start!=0L)return
        start=System.nanoTime()
        next=start;measure=start;measured=frames
        audio=Sound(options["low"]!="0",error)
        schedule(0)
    }
    private fun schedule(delay:Long){
        task=worker.schedule({
            try{
                step()
                val now=System.nanoTime()
                val speed=if(turbo)options.turboRate() else 1.0
                next=max(now-50000000,next+(16742706/speed).toLong())
                if(now-measure>=1000000000L){
                    val fps=(frames-measured)*1e9/(now-measure)
                    speedText="%.1f fps  %.2f×".format(fps,fps/59.7275)
                    measure=now;measured=frames
                }
                if(stamp()-lastSave>5000){battery();lastSave=stamp()}
                if(stamp()-lastAuto>(options["interval"]?.toLongOrNull()?:60)*1000){save(0);lastAuto=stamp()}
                schedule(max(0,next-System.nanoTime()))
            }catch(t:Exception){pause();error(t)}
        },delay,TimeUnit.NANOSECONDS)
    }
    fun step(){
        check(handle!=0L)
        val o=options
        val speed=if(turbo)o.turboRate() else 1.0
        val late=start!=0L&&System.nanoTime()-next>8000000L
        val adaptive=if(o["auto"]!="0")max(speed.toInt()-1,if(late)1 else 0)else 0
        val skip=max(o["skip"]?.toIntOrNull()?:0,adaptive)
        val draw=recorder!=null||start==0L||frames%(1+skip)==0L
        frozen.forEach{(k,v)->core.write(handle,k,v.first,v.second)}
        var mask=touch or external
        if(o["fire"]=="1"&&frames/(o["rate"]?.toLongOrNull()?:3)%2==1L)mask=mask and 3.inv()
        val n=core.frame(handle,mask,if(draw)pixels else null,pcm)
        if(draw)screen?.present(pixels)
        recorder?.frame(pixels,pcm,n)
        audio?.push(pcm,n,speed,o["fastAudio"],o["volume"]?.toFloatOrNull()?:.75f)
        frames++
    }
    fun battery(){
        if(handle==0L)return
        val data=checkNotNull(core.snapshot(handle,false))
        if(data.isNotEmpty())vault!!.save(data,options["format"]?:"sav",options["both"]!="0")
    }
    fun png():ByteArray{
        val out=ByteArrayOutputStream()
        val image=Bitmap.createBitmap(pixels,240,160,Bitmap.Config.ARGB_8888)
        check(image.compress(Bitmap.CompressFormat.PNG,100,out));image.recycle()
        return out.toByteArray()
    }
    fun save(slot:Int){
        battery()
        vault!!.snapshot(slot,core.snapshot(handle,true),png())
    }
    fun pause(){
        task?.cancel(false);task=null;touch=0;external=0
        audio?.stop();audio=null
        if(start!=0L){
            val elapsed=(System.nanoTime()-start)/1000000
            start=0
            val g=Game(game!!.dir)
            game=g.change("last" to stamp().toString(),"time" to ((g.info["time"]?.toLongOrNull()?:0)+elapsed).toString())
        }
    }
    fun close(){
        pause()
        if(handle!=0L){
            save(0)
            stopRecording()
            core.close(handle);handle=0;game=null;vault=null;frozen.clear()
        }
    }
}
