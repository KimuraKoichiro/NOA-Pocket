package io.noa.pocket
import java.io.*
import java.nio.file.Files
import org.junit.Test
import org.junit.Assert.*
class BackupTest {
 @Test fun staged(){
    val lib=Library(Files.createTempDirectory("noa").toFile())
    lib.settings.store(mapOf("lang" to "ja"))
    val out=ByteArrayOutputStream()
    lib.pack(out)
    lib.settings.store(mapOf("lang" to "en"))
    assertThrows(Exception::class.java){lib.stage(out.toByteArray().copyOf(50).inputStream())}
    val dest=lib.stage(out.toByteArray().inputStream())
    assertEquals("en",lib.settings.settings()["lang"])
    lib.activate(dest)
    assertEquals("ja",lib.settings.settings()["lang"])
    lib.activate(lib.previous()!!)
    assertEquals("en",lib.settings.settings()["lang"])
 }
}
