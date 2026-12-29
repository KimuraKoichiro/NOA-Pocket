package io.noa.pocket

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class TurboPcmTest {
    private fun toneTest(speed:Double,mode:String?,expected:Double){
        var frames=0
        var crossings=0
        var last=0
        var peak=0
        val converter=TurboPcm { samples,n ->
            for(i in 0 until n step 2){
                val value=samples[i].toInt()
                if(last<=0&&value>0)crossings++
                last=value
                peak=max(peak,abs(value))
                if(abs(value+samples[i+1])>1)fail("Channel mismatch")
            }
            frames+=n/2
        }
        val input=ShortArray(1606)
        var position=0
        val total=(48000*speed).toInt()
        while(position<total){
            val count=min(803,total-position)
            for(i in 0 until count){
                val value=(12000*sin(2*PI*440*(position+i)/48000)).roundToInt()
                input[i*2]=value.toShort()
                input[i*2+1]=(-value).toShort()
            }
            converter.process(input,count*2,speed,mode)
            position+=count
        }
        assertTrue("length $frames", frames in 46800..48000)
        assertTrue("peak $peak",peak>8000)
        assertEquals(expected,48000.0*crossings/frames,3.0)
    }
    @Test fun audible16x(){
        toneTest(16.0,"1",7040.0)
        toneTest(16.0,"2",440.0)
        toneTest(16.0,null,440.0)
    }
    @Test fun speedRange(){
        for(speed in listOf(1.0,1.01,1.5,2.0,2.5,3.0,4.0,8.0,15.93)){
            toneTest(speed,"1",440*speed)
            toneTest(speed,"2",440.0)
        }
    }
    @Test fun muteAndResume(){
        val input=ShortArray(1606){3000}
        var written=0
        val converter=TurboPcm{data,n->assertEquals(3000,data.first().toInt());written+=n}
        repeat(10){converter.process(input,input.size,16.0,"0")}
        assertEquals(0,written)
        converter.process(input,input.size,1.0,"0")
        assertEquals(input.size,written)
        repeat(12){converter.process(input,input.size,16.0,"1")}
        assertTrue(written>input.size)
        val before=written
        repeat(10){converter.process(input,input.size,16.0,"0")}
        assertEquals(before,written)
    }
    @Test fun paceFollowsSlowDevice(){
        val pace=AudioPace()
        assertEquals(16.0,pace.update(16.0,19200,0L),0.0)
        assertEquals(4.0,pace.update(16.0,76800,100000000L),0.0)
        assertEquals(16.0,pace.update(16.0,76800,200000000L),0.0)
        assertEquals(1.0,pace.update(1.0,803,201000000L),0.0)
    }
}
