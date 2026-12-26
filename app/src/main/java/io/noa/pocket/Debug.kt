package io.noa.pocket

class Search {
    var width=1
    var signed=false
    var previous:ByteArray?=null
    var offsets=IntArray(0)
    fun value(bytes:ByteArray,i:Int):Long {
        var n=0L
        repeat(width){n=n or ((bytes[i+it].toLong() and 255) shl (it*8))}
        return if(signed) n shl (64-width*8) shr (64-width*8) else n
    }
    fun scan(bytes:ByteArray,op:Int,target:Long){
        val prev=previous
        val base=if(prev==null)IntArray(bytes.size/width){it*width} else offsets
        offsets=base.filter{
            val v=value(bytes,it)
            val before=prev?.let{p->value(p,it)}?:v
            when(op){0->true;1->v==target;2->v>before;3->v<before;4->v!=before;else->v==before}
        }.toIntArray()
        previous=bytes
    }
}
internal fun Core.applyCodes(h:Long,options:Options){
    clear(h)
    for((key,v) in options)if(key.startsWith("code.")&&options["on.$key"]=="1"){
        val type=v.take(1).toInt()
        val lines=v.drop(1).trim().uppercase().lines().map{it.trim()}
        require(type in 1..3 && lines.size<=128 && lines.all{it.matches(Regex("[0-9A-F]{8} [0-9A-F]{"+(if(type==1)4 else 8)+"}"))}){"8 hex + space + "+(if(type==1)4 else 8)+" hex"}
        require(cheat(h,lines.joinToString("\n"),type)){key}
    }
}
