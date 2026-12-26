package io.noa.pocket
import org.junit.Test
import org.junit.Assert.*
class ScaleTest{
 @Test fun edge(){
    val out=IntArray(36)
    scale2x(intArrayOf(0,1,0,1,2,3,0,3,0),out,3,3)
    assertEquals(1,out[14]);assertEquals(3,out[21])
    assertEquals(0,out[0]);assertEquals(0,out.last())
 }
}
