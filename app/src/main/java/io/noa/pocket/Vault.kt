package io.noa.pocket

import java.io.*
import java.nio.file.*
import java.security.MessageDigest
import java.util.*
import java.util.zip.CRC32

typealias Options = Map<String,String>
fun ByteArray.sha()=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(this))
fun File.publish(data:ByteArray){
    parentFile!!.mkdirs()
    val tmp=File.createTempFile("new",".tmp",parentFile)
    try{
        tmp.outputStream().use{it.write(data);it.fd.sync()}
        check(tmp.readBytes().sha()==data.sha())
        Files.move(tmp.toPath(),toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
    }finally{tmp.delete()}
}
fun File.settings():Options=if(!exists())emptyMap() else Properties().apply{inputStream().use{load(it)}}.entries.associate{it.key.toString() to it.value.toString()}
fun File.store(values:Options){
    val out=ByteArrayOutputStream()
    Properties().apply{putAll(values);store(out,null)}
    publish(out.toByteArray())
}
fun validSize(n:Int)=n in setOf(512,8192,32768,65536,131072)
fun stamp()=System.currentTimeMillis()
fun uid()=UUID.randomUUID().toString()

class Vault(val dir:File){
    val rom=dir.resolve("game.gba")
    val meta get()=dir.resolve("info").settings()
    fun verify(){
        check(rom.readBytes().sha()==meta["sha"]){"ROM SHA-256"}
    }
    val batteryDir get()=dir.resolve("battery")
    fun saves()=batteryDir.listFiles()?.filter{it.isDirectory&&it.resolve("info").exists()}?.sortedByDescending{it.name}?:emptyList()
    fun read(folder:File?=saves().firstOrNull()):ByteArray{
        if(folder==null)return byteArrayOf()
        val info=folder.resolve("info").settings()
        val data=folder.resolve("game."+info.getValue("format")).readBytes()
        check(validSize(data.size)&&data.sha()==info["sha"]){"Battery SHA-256"}
        return data
    }
    fun save(bytes:ByteArray,format:String="sav",both:Boolean=true){
        require(validSize(bytes.size)&&format in listOf("sav","srm"))
        val old=saves()
        if(old.isNotEmpty()&&read(old.first()).contentEquals(bytes)&&old.first().resolve("game.$format").exists()&&
            (!both||listOf("sav","srm").all{old.first().resolve("game.$it").exists()}))return
        val gen=maxOf(stamp(),(old.firstOrNull()?.name?.toLongOrNull()?:0)+1)
        val dest=batteryDir.resolve("$gen")
        check(dest.mkdirs())
        for(ext in if(both)listOf("sav","srm")else listOf(format))dest.resolve("game.$ext").publish(bytes)
        dest.resolve("info").store(mapOf("format" to format,"sha" to bytes.sha()))
        old.drop(4).forEach{it.deleteRecursively()}
    }
    private fun slot(index:Int)=dir.resolve("slot$index")
    fun state(index:Int):Pair<ByteArray,ByteArray>?{
        val file=slot(index)
        if(!file.exists())return null
        val data=file.readBytes()
        require(data.size>32)
        val body=data.copyOfRange(32,data.size)
        check(HexFormat.of().formatHex(data,0,32)==body.sha()){"State SHA-256"}
        return DataInputStream(body.inputStream()).use{
            check(it.readUTF()=="mGBA/0.10.5/1/"+meta.getValue("sha")){"Incompatible state"}
            it.readLong()
            val n=it.readInt()
            require(n in 1..it.available())
            ByteArray(n).also(it::readFully) to it.readBytes()
        }
    }
    fun snapshot(index:Int,bytes:ByteArray,png:ByteArray){
        require(index in 0..10 && bytes.isNotEmpty())
        val out=ByteArrayOutputStream()
        DataOutputStream(out).use{
            it.writeUTF("mGBA/0.10.5/1/"+meta.getValue("sha"))
            it.writeLong(stamp());it.writeInt(bytes.size);it.write(bytes);it.write(png)
        }
        val data=out.toByteArray()
        slot(index).publish(MessageDigest.getInstance("SHA-256").digest(data)+data)
    }
}
data class Game(val dir:File,val info:Options=dir.resolve("index").settings()){
    val id get()=dir.name
    val title get()=info.getValue("title")
    val current get()=Vault(dir.resolve(info.getValue("active")))
    fun change(vararg values:Pair<String,String>):Game{
        val next=dir.resolve("index").settings()+values
        dir.resolve("index").store(next)
        return Game(dir,next)
    }
    fun versions()=dir.listFiles().orEmpty().filter{it.isDirectory&&it.resolve("info").isFile}.map{Vault(it)}
}
fun inspect(name:String,bytes:ByteArray):Options{
    require(name.endsWith(".gba",true)&&bytes.size in 192..33554432){"GBA size / extension"}
    require(bytes[178]==0x96.toByte() && ((160..189).sumOf{bytes[it].toInt()}+25) and 255==0){"GBA header"}
    val text=bytes.toString(Charsets.ISO_8859_1)
    val type=Regex("(FLASH1M|FLASH512|FLASH|EEPROM|SRAM_F|SRAM)_V[0-9]{3}").find(text)?.groupValues?.get(1)?:"?"
    return mapOf("file" to name,"sha" to bytes.sha(),"crc32" to CRC32().apply{update(bytes)}.value.toString(16),
        "size" to bytes.size.toString(),"code" to text.substring(172,176),"header" to text.substring(160,172).trimEnd('\u0000'),
        "rev" to (bytes[188].toInt() and 255).toString(),"type" to type,"RTC" to ("SIIRTC_V" in text).toString())
}
