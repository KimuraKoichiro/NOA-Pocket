package io.noa.pocket

// Scale2x selects a neighbour only when the surrounding edges disagree.
fun scale2x(src:IntArray,dst:IntArray,w:Int,h:Int){
    for(y in 0 until h)for(x in 0 until w){
        val i=y*w+x
        val t=if(y>0)src[i-w]else src[i]
        val l=if(x>0)src[i-1]else src[i]
        val r=if(x<w-1)src[i+1]else src[i]
        val b=if(y<h-1)src[i+w]else src[i]
        val j=4*y*w+x*2
        val edge=t!=b&&l!=r
        dst[j]=if(edge&&t==l)l else src[i]
        dst[j+1]=if(edge&&t==r)r else src[i]
        dst[j+2*w]=if(edge&&b==l)l else src[i]
        dst[j+2*w+1]=if(edge&&b==r)r else src[i]
    }
}
