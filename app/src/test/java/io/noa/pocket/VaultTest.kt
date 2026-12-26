package io.noa.pocket
import org.junit.Test
import org.junit.Assert.*
import java.nio.file.Files

class VaultTest {
 @Test fun generations(){
    val v=Vault(Files.createTempDirectory("noa").toFile())
    repeat(8){i->v.save(ByteArray(512){i.toByte()})}
    assertEquals(5,v.saves().size)
    assertEquals(7,v.read()[0].toInt())
    assertArrayEquals(v.read(),v.saves().first().resolve("game.srm").readBytes())
    v.batteryDir.resolve("9999999999999").mkdirs()
    assertEquals(7,v.read()[0].toInt())
    assertThrows(IllegalArgumentException::class.java){v.save(ByteArray(100))}
    v.saves().first().resolve("game.sav").writeBytes(ByteArray(512))
    assertThrows(IllegalStateException::class.java){v.read()}
 }
 @Test fun states(){
    val v=Vault(Files.createTempDirectory("noa").toFile())
    v.dir.resolve("info").store(mapOf("sha" to "abc"))
    repeat(11){v.snapshot(it,byteArrayOf(it.toByte()),byteArrayOf(1))}
    assertEquals(10,v.state(10)!!.first.first().toInt())
    v.dir.resolve("slot0").appendText("broken")
    assertThrows(IllegalStateException::class.java){v.state(0)}
    v.dir.resolve("info").store(mapOf("sha" to "xyz"))
    assertThrows(IllegalStateException::class.java){v.state(1)}
 }
}
