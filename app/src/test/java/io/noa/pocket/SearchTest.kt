package io.noa.pocket
import org.junit.Test
import org.junit.Assert.*
class SearchTest{
 @Test fun narrow(){
    val s=Search()
    s.width=2;s.signed=true
    s.scan(byteArrayOf(-1,-1,1,0),0,0)
    s.scan(byteArrayOf(0,0,1,0),2,0)
    assertArrayEquals(intArrayOf(0),s.offsets)
    s.scan(byteArrayOf(0,0,2,0),4,0)
    assertEquals(0,s.offsets.size)
 }
}
