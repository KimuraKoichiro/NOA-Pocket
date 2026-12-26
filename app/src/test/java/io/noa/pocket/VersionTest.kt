package io.noa.pocket
import org.junit.Test
import org.junit.Assert.*
import java.nio.file.Files
class VersionTest{
 @Test fun versions(){
    assertEquals("2.3_D9",versionFromRule("Test-v2.3-r9.gba","{game}-v{version}-r{revision}.gba"))
    assertEquals("2.1.5_D4",identify("Game_v2.1.5_D4.gba").second)
    assertTrue(compareVersions("2.10","2.9")!!>0)
    assertNull(compareVersions("?","1"))
 }
 @Test fun crash(){
    val dir=Files.createTempDirectory("noa").toFile()
    val g=Game(dir)
    fun add(i:Int)=g.add(byteArrayOf(i.toByte()),mapOf("sha" to byteArrayOf(i.toByte()).sha(),"type" to "EEPROM"))
    val a=add(1);val b=add(2)
    a.save(ByteArray(512))
    val live=g.change("active" to a.dir.name)
    assertThrows(IllegalStateException::class.java){live.trial(b){_,_->error("crash")}}
    Game(dir).recover()
    assertEquals(a.dir,Game(dir).current.dir)
    val trial=live.trial(b){_,_->}
    trial.current.save(ByteArray(512){2})
    assertEquals(0,a.read().first().toInt())
    assertEquals(a.dir.name,Game(dir).info["trial"])
 }
}
