package io.noa.pocket

import kotlin.math.min
import kotlin.math.roundToInt

/** Converts interleaved stereo before AudioTrack. All positions are stereo frames. */
internal class TurboPcm(private val output:(ShortArray,Int)->Unit) {
    private companion object {
        const val HOP=480 // 10 ms at 48 kHz
        const val OVERLAP=144
        const val SEARCH=480
        const val WINDOW=HOP+OVERLAP+SEARCH
    }

    private val input=ShortArray(WINDOW*2)
    private val tail=ShortArray(OVERLAP*2)
    private val block=ShortArray(HOP*2)
    private var mode=-1
    private var filled=0
    private var haveTail=false
    private var fraction=0.0
    private var left=0.0
    private var right=0.0

    fun process(pcm:ShortArray,n:Int,rate:Double,setting:String?){
        require(n in 0..pcm.size && n%2==0 && rate in 1.0..16.0)
        val next=when {
            rate==1.0 -> 3
            setting=="0" -> 0
            setting=="1" -> 1
            else -> 2
        }
        if(mode!=next){
            mode=next
            haveTail=false
            filled=0
            fraction=0.0
            left=0.0
            right=0.0
        }
        if(n==0)return
        when(mode){
            1 -> resample(pcm,n,rate)
            2 -> compress(pcm,n,rate)
            3 -> output(pcm,n)
        }
    }

    // Integrate each output interval, including fractional samples at chunk boundaries.
    private fun resample(pcm:ShortArray,n:Int,rate:Double){
        val step=1.0/rate
        var i=0
        while(i<n){
            val l=pcm[i++].toDouble()
            val r=pcm[i++].toDouble()
            val weight=min(step,1.0-fraction)
            left+=l*weight
            right+=r*weight
            fraction+=weight
            if(fraction>=1.0-1e-10){
                block[2*filled]=left.roundToInt().toShort()
                block[2*filled+1]=right.roundToInt().toShort()
                if(++filled==HOP){
                    output(block,block.size)
                    filled=0
                }
                fraction=step-weight
                left=l*fraction
                right=r*fraction
            }
        }
    }

    // Waveform similarity overlap-add. The nominal cursor advances independently
    // of the best match so the correlation search cannot accumulate timing drift.
    private fun compress(pcm:ShortArray,n:Int,rate:Double){
        var pos=0
        while(pos<n/2){
            if(filled<0){
                val skip=min(-filled,n/2-pos)
                filled+=skip
                pos+=skip
                continue
            }
            val take=min(WINDOW-filled,n/2-pos)
            pcm.copyInto(input,filled*2,pos*2,(pos+take)*2)
            filled+=take
            pos+=take
            if(filled<WINDOW)continue
            val offset=if(haveTail)bestMatch() else 0
            input.copyInto(block,0,offset*2,(offset+HOP)*2)
            if(haveTail)for(i in tail.indices){
                val w=i/2
                block[i]=((tail[i]*(OVERLAP-w)+block[i]*w)/OVERLAP).toShort()
            }
            output(block,block.size)
            input.copyInto(tail,0,(offset+HOP)*2,(offset+HOP+OVERLAP)*2)
            haveTail=true
            val advance=HOP*rate+fraction
            val consumed=advance.toInt()
            fraction=advance-consumed
            filled-=consumed
            if(filled>0)input.copyInto(input,0,consumed*2,WINDOW*2)
        }
    }

    private fun bestMatch():Int{
        var best=0
        var minError=Long.MAX_VALUE
        for(offset in 0..SEARCH){
            var error=0L
            for(i in tail.indices step 8){
                val a=tail[i]-input[2*offset+i]
                val b=tail[i+1]-input[2*offset+i+1]
                error+=a.toLong()*a+b.toLong()*b
                if(error>=minError)break
            }
            if(error<minError){
                minError=error
                best=offset
                if(error==0L)break
            }
        }
        return best
    }
}

/** Only reduce the audio compression ratio if the core cannot sustain the requested speed. */
internal class AudioPace {
    private var requested=1.0
    private var start=0L
    private var samples=0
    private var rate=1.0
    fun update(speed:Double,frames:Int,now:Long):Double{
        if(speed!=requested){
            requested=speed
            start=now
            samples=0
            rate=speed
        }
        if(speed==1.0)return 1.0
        val elapsed=now-start
        if(elapsed>=100_000_000L){
            val achieved=samples*1e9/(48_000.0*elapsed)
            rate=if(achieved>=speed*.97)speed else achieved.coerceIn(1.00001,speed)
            samples=0
            start=now
        }
        samples+=frames
        return rate
    }
}
