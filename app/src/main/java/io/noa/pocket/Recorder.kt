package io.noa.pocket

import android.media.*
import java.io.File
import java.nio.*
import java.util.concurrent.*

/** Bounded queue. Stop on sustained overload rather than silently losing audio. */
class Recorder(private val path:File,private val sound:Boolean,private val failed:(Throwable)->Unit){
    private data class Sample(val pixels:IntArray,val pcm:ShortArray)
    private val queue=ArrayBlockingQueue<Sample>(24)
    @Volatile private var done=false
    @Volatile private var failure:Throwable?=null
    private val thread=Thread({
        try{encode()}catch(e:Exception){failure=e;failed(e)}
    },"NOA capture").apply{start()}
    fun frame(pixels:IntArray,samples:ShortArray,n:Int){
        if(done||failure!=null)return
        if(!queue.offer(Sample(pixels.copyOf(),samples.copyOf(n)))){
            done=true
            failed(IllegalStateException("Recording stopped: encoder overload"))
        }
    }
    fun finish(){
        done=true;thread.join(8000)
        check(!thread.isAlive)
        failure?.let{throw it}
    }
    private fun encode(){
        val mux=MediaMuxer(path.path,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val codecs=mutableListOf<MediaCodec>()
        val tracks=IntArray(if(sound)2 else 1){-1}
        var started=false
        data class Packet(val track:Int,val time:Long,val flags:Int,val data:ByteArray)
        val backlog=ArrayDeque<Packet>()
        fun add(format:MediaFormat){
            val codec=MediaCodec.createEncoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codecs.add(codec)
            codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
        }
        fun drain(i:Int,end:Boolean=false){
            val codec=codecs[i]
            val info=MediaCodec.BufferInfo()
            var retries=0
            while(true){
                val idx=codec.dequeueOutputBuffer(info,if(end)10000 else 0)
                if(idx==MediaCodec.INFO_TRY_AGAIN_LATER){
                    if(!end)return
                    check(++retries<300);continue
                }
                if(idx==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    tracks[i]=mux.addTrack(codec.outputFormat)
                    if(tracks.all{it>=0}){mux.start();started=true}
                }
                if(idx>=0){
                    if(info.size>0&&info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0){
                        val bytes=ByteArray(info.size)
                        codec.getOutputBuffer(idx)!!.get(bytes)
                        check(backlog.size<240)
                        backlog.add(Packet(i,info.presentationTimeUs,info.flags,bytes))
                    }
                    codec.releaseOutputBuffer(idx,false)
                }
                while(started&&backlog.isNotEmpty()){
                    val p=backlog.removeFirst()
                    mux.writeSampleData(tracks[p.track],ByteBuffer.wrap(p.data),MediaCodec.BufferInfo().apply{set(0,p.data.size,p.time,p.flags)})
                }
                if(idx>=0&&info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0)return
            }
        }
        fun feed(i:Int,time:Long,s:Sample?){
            val codec=codecs[i]
            var idx=-1
            for(attempt in 0..100){
                drain(i);idx=codec.dequeueInputBuffer(10000)
                if(idx>=0)break
            }
            check(idx>=0)
            val n=when{
                s==null->0
                i==1->{codec.getInputBuffer(idx)!!.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(s.pcm);s.pcm.size*2}
                else->{
                    val image=checkNotNull(codec.getInputImage(idx))
                    val planes=image.planes
                    for(y in 0 until 160)for(x in 0 until 240){
                        val c=s.pixels[y*240+x];val r=c shr 16 and 255;val g=c shr 8 and 255;val b=c and 255
                        val yp=planes[0]
                        yp.buffer.put(y*yp.rowStride+x*yp.pixelStride,(((66*r+129*g+25*b+128) shr 8)+16).toByte())
                        if(x%2==0&&y%2==0){
                            val u=planes[1];val v=planes[2]
                            u.buffer.put(y/2*u.rowStride+x/2*u.pixelStride,(((-38*r-74*g+112*b+128) shr 8)+128).toByte())
                            v.buffer.put(y/2*v.rowStride+x/2*v.pixelStride,(((112*r-94*g-18*b+128) shr 8)+128).toByte())
                        }
                    }
                    240*160*3/2
                }
            }
            codec.queueInputBuffer(idx,0,n,time,if(s==null)MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
        }
        try{
            add(MediaFormat.createVideoFormat("video/avc",240,160).apply{
                setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_FRAME_RATE,60);setInteger(MediaFormat.KEY_BIT_RATE,1500000)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,2)
            })
            if(sound)add(MediaFormat.createAudioFormat("audio/mp4a-latm",48000,2).apply{
                setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE,128000)
            })
            var samples=0L
            while(!done||queue.isNotEmpty()){
                val frame=queue.poll(50,TimeUnit.MILLISECONDS)?:continue
                for(i in codecs.indices)feed(i,samples*1000000/48000,frame)
                samples+=frame.pcm.size/2
            }
            for(i in codecs.indices)feed(i,samples*1000000/48000,null)
            for(i in codecs.indices)drain(i,true)
            check(started)
            mux.stop()
        }finally{
            codecs.forEach{it.release()};mux.release()
        }
    }
}
