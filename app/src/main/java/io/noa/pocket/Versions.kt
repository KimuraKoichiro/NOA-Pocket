package io.noa.pocket

import java.io.File

val pattern=Regex("""^(.+?)[_ -]v?(\d+(?:\.\d+)*)(?:_D(\d+))?$""",RegexOption.IGNORE_CASE)
fun identify(file:String):Pair<String,String>{
    val name=file.substringBeforeLast('.')
    val m=pattern.matchEntire(name)?:return name to "?"
    return m.groupValues[1] to (m.groupValues[2]+m.groupValues[3].let{if(it.isBlank())"" else "_D$it"})
}
fun compareVersions(a:String,b:String):Int?{
    fun parse(v:String)=v.substringBefore("_D").split(".").map{it.toIntOrNull()}
    val x=parse(a);val y=parse(b)
    if(null in x||null in y)return null
    for(i in 0 until maxOf(x.size,y.size)){
        val c=(x.getOrNull(i)?:0).compareTo(y.getOrNull(i)?:0)
        if(c!=0)return c
    }
    return (a.substringAfter("_D","0").toIntOrNull()?:return null).compareTo(b.substringAfter("_D","0").toIntOrNull()?:return null)
}
fun Game.add(bytes:ByteArray,meta:Options):Vault{
    versions().firstOrNull{it.meta["sha"]==meta["sha"]}?.let{return it}
    val v=Vault(dir.resolve(uid()))
    v.rom.publish(bytes)
    check(bytes.sha()==meta["sha"])
    v.dir.resolve("info").store(meta)
    return v
}
fun copyVerified(from:File,to:File){
    from.walkTopDown().onFail{_,e->throw e}.filter{it.isFile}.forEach{
        to.resolve(it.relativeTo(from).path).publish(it.readBytes())
    }
}
fun Game.recover(){
    // Only the atomic index can activate a version. A crash before publication
    // leaves the previous version live, and after it leaves a durable trial.
    val journal=dir.resolve("pending")
    if(journal.exists()){
        val j=journal.settings()
        check(info["active"] in listOf(j["old"],j["next"]))
        check(journal.delete())
    }
}
fun Game.trial(candidate:Vault,probe:(Vault,ByteArray)->Unit):Game{
    require(info["trial"].isNullOrEmpty())
    recover()
    val old=current
    old.verify();candidate.verify()
    val a=old.meta;val b=candidate.meta
    require(a["sha"]!=b["sha"])
    val save=old.read()
    if(save.isNotEmpty()){
        val expected=mapOf("FLASH1M" to setOf(131072),"FLASH512" to setOf(65536),"FLASH" to setOf(65536),
            "EEPROM" to setOf(512,8192),"SRAM" to setOf(32768),"SRAM_F" to setOf(32768))
        val allowed=expected[b["type"]]
        require(allowed==null||save.size in allowed){"Incompatible save size"}
        require(a["type"]=="?"||b["type"]=="?"||expected[a["type"]]==allowed){"Incompatible save type"}
    }
    val next=Vault(dir.resolve(uid()))
    val journal=dir.resolve("pending")
    journal.store(mapOf("old" to old.dir.name,"next" to next.dir.name))
    val backup=dir.resolve("archive").resolve(uid())
    copyVerified(old.dir,backup.resolve(old.dir.name))
    backup.resolve("index").publish(dir.resolve("index").readBytes())
    next.rom.publish(candidate.rom.readBytes())
    if(save.isNotEmpty())next.save(save)
    probe(next,next.read())
    next.dir.resolve("info").store(b)
    val game=change("active" to next.dir.name,"trial" to old.dir.name)
    journal.delete()
    return game
}
fun probe(v:Vault,save:ByteArray){
    val core=Mgba()
    val h=core.open(v.rom.path,save)
    check(h!=0L){"ROM load"}
    try{
        val pcm=ShortArray(4096)
        repeat(120){core.frame(h,0,null,pcm)}
        if(save.isNotEmpty())check(core.snapshot(h,false).size==save.size){"Save size"}
    }finally{core.close(h)}
}

fun versionFromRule(file:String,rule:String):String?{
    require(rule.length in 1..128&&rule.split("{version}").size==2)
    require(rule.split("{game}").size<=2&&rule.split("{revision}").size<=2)
    val expr=Regex.escape(rule)
        .replace("{game}","\\E.+?\\Q")
        .replace("{version}","\\E(?<ver>[0-9]+(?:\\.[0-9]+)*)\\Q")
        .replace("{revision}","\\E(?<rev>[0-9]+)\\Q")
    val match=Regex(expr,RegexOption.IGNORE_CASE).matchEntire(file)?:return null
    return match.groups["ver"]!!.value+if("{revision}" in rule)"_D"+match.groups["rev"]!!.value else ""
}
