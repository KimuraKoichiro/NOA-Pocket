package io.noa.pocket

import java.io.*
import java.util.zip.*

class Library(val home:File){
    private val pointer=home.resolve("root")
    val root:File get()=home.resolve(pointer.settings()["id"]?:"library")
    val settings:File get()=root.resolve("settings")
    fun games():List<Game> = root.listFiles().orEmpty().filter{it.resolve("index").isFile}.map{Game(it).apply{recover()}}
    fun pack(out:OutputStream){
        val base=root
        val manifest=StringBuilder("NOA/1\n")
        ZipOutputStream(out.buffered()).use{zip->
            base.walkTopDown().onFail{_,e->throw e}.filter{it.isFile&&!it.name.endsWith(".tmp")}.forEach{
                val path=it.relativeTo(base).invariantSeparatorsPath
                val bytes=it.readBytes()
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes);zip.closeEntry()
                manifest.append(bytes.sha()).append(" ").append(path).append('\n')
            }
            zip.putNextEntry(ZipEntry("manifest"))
            zip.write(manifest.toString().toByteArray());zip.closeEntry()
        }
    }
    fun stage(input:InputStream):File{
        val dest=home.resolve(uid())
        check(dest.mkdirs())
        val manifest=StringBuilder("NOA/1\n")
        try{
            ZipInputStream(input.buffered()).use{zip->
                while(true){
                    val entry=requireNotNull(zip.nextEntry){"Missing manifest"}
                    val path=entry.name
                    require(path.length<=300&&path.split('/').all{it.matches(Regex("[a-zA-Z0-9_-][a-zA-Z0-9._-]*"))})
                    val bytes=zip.readNBytes(33554433)
                    require(bytes.size<=33554432)
                    if(path=="manifest"){
                        require(bytes.contentEquals(manifest.toString().toByteArray())&&zip.nextEntry==null){"Manifest SHA-256"}
                        break
                    }
                    val target=dest.resolve(path)
                    require(!target.exists()&&manifest.length<8000000)
                    target.publish(bytes)
                    manifest.append(bytes.sha()).append(" ").append(path).append('\n')
                }
            }
            dest.listFiles().orEmpty().filter{it.isDirectory}.forEach{folder->
                val g=Game(folder)
                require(g.info["active"]?.matches(Regex("[a-f0-9-]{36}"))==true)
                require(g.info["trial"].isNullOrEmpty()||g.info["trial"]!!.matches(Regex("[a-f0-9-]{36}")))
                g.current.verify();g.current.read()
                g.versions().forEach{v->
                    v.verify();inspect("game.gba",v.rom.readBytes())
                    for(i in 0..10)v.state(i)
                }
            }
            return dest
        }catch(t:Throwable){dest.deleteRecursively();throw t}
    }
    fun activate(dest:File){
        require(dest.parentFile==home&&dest.isDirectory)
        pointer.store(mapOf("id" to dest.name,"previous" to root.name))
    }
    fun previous()=pointer.settings()["previous"]?.let{home.resolve(it)}
}
