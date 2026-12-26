package io.noa.pocket
import org.junit.Test
import org.junit.Assert.*
class PadTest {
 @Test fun sectors(){
  assertEquals(0,direction(.1f,.1f,.2f))
  assertEquals(16,direction(1f,0f,.2f))
  assertEquals(96,direction(-1f,-1f,.2f))
  assertEquals(144,direction(1f,1f,.2f))
 }
}
