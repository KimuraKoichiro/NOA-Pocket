package io.noa.pocket

import android.content.Context
import android.graphics.*
import android.os.*
import android.view.*
import kotlin.math.*

val shells = listOf("#F1ABBE","#BCC5CF","#41404A","#5184CB","#CA414D","#8575BF","#E8EAED","#86D6C0","#C6A364","#A792D4")
val labels = listOf("A","B","SELECT","START","▶","◀","▲","▼","R","L","MENU","TURBO")

fun direction(x:Float,y:Float,dead:Float):Int {
    if(hypot(x,y)<dead)return 0
    return intArrayOf(16,144,128,160,32,96,64,80)[(atan2(y,x)*4/PI).roundToInt() and 7]
}

class Pad(context:Context):View(context) {
    var prefs=mapOf<String,String>()
    var onKeys:(Int)->Unit={}
    var onAction:(Int)->Unit={}
    var onMove:((Int,Float,Float)->Unit)?=null
    var active=false
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private var keys=0
    private var held=0
    private val lockPress=Runnable{
        if(prefs["hold"]=="1"){
            held=held or (keys and 1023)
            onKeys(held or (keys and 1023))
            if(prefs["longBuzz"]=="1")buzz()
            invalidate()
        }
    }
    override fun onDetachedFromWindow(){
        removeCallbacks(lockPress)
        release()
        super.onDetachedFromWindow()
    }
    private var drag=-1
    private var dx=0f
    private var dy=0f
    private val points=listOf(.86f to .41f,.65f to .54f,.38f to .84f,.61f to .84f,
        .36f to .47f,.11f to .47f,.235f to .33f,.235f to .61f,.84f to .1f,.16f to .1f,.13f to .84f,.87f to .84f)
    private val vibrator=context.getSystemService(VibratorManager::class.java).defaultVibrator
    private var pulse=0L
    private fun number(key:String,default:Float)=prefs[key]?.toFloatOrNull()?:default
    private val unit get()=min(width.toFloat(),height*1.16f)
    private fun rect(i:Int):RectF{
        val (a,b)=points[i]
        val cross=(prefs["pad"]?:"0")=="0"
        val x=width*number("x$i",if(cross&&i in 4..5).235f+(if(i==4)1 else -1)*unit*.126f/width else a)
        val y=height*number("y$i",if(cross&&i in 6..7).47f+(if(i==7)1 else -1)*unit*.126f/height else b)
        val r=unit*number("size$i",1f)
        val w=r*when(i){0,1->.094f;in 4..7->.064f;8,9->.13f;else->.098f}
        val h=when(i){0,1,in 4..7->w;else->r*.052f}
        return RectF(x-w,y-h,x+w,y+h)
    }
    private fun shade(r:RectF,color:Int,round:Float,pressed:Boolean,alpha:Int=255){
        val d=unit*(if(pressed).004f else .014f)
        p.shader=null
        p.color=Color.argb(alpha*2/3,24,19,38)
        canvasRef!!.drawRoundRect(RectF(r).apply{offset(0f,d)},round,round,p)
        val hi=Color.valueOf(color)
        fun mix(k:Float)=Color.rgb((hi.red()*k).coerceAtMost(1f),(hi.green()*k).coerceAtMost(1f),(hi.blue()*k).coerceAtMost(1f))
        val matte=prefs["finish"]=="1"
        p.shader=LinearGradient(0f,r.top,0f,r.bottom,intArrayOf(mix(if(matte)1.08f else 1.4f),color,mix(if(matte).9f else .75f)),floatArrayOf(0f,.22f,1f),Shader.TileMode.CLAMP)
        p.alpha=alpha
        canvasRef!!.drawRoundRect(r,round,round,p)
        p.shader=null
    }
    private fun ring(c:Canvas,x:Float,y:Float,r:Float){
        p.color=0x66ffffff
        c.drawCircle(x,y+unit*.006f,r,p)
        p.color=0x53221b31
        c.drawCircle(x,y,r,p)
        p.color=0x440e0b1a
        c.drawCircle(x,y,r-unit*.006f,p)
    }
    private fun standardCross()=(prefs["pad"]?:"0")=="0"&&(4..7).none{"x$it" in prefs||"y$it" in prefs||"size$it" in prefs}
    private var canvasRef:Canvas?=null
    override fun onDraw(c:Canvas){
        canvasRef=c
        val base=Color.parseColor(prefs["shell"]?:shells.first())
        val u=unit
        shade(RectF(0f,0f,width.toFloat(),height-u*.018f),base,u*.065f,false)
        if(prefs["finish"]=="2"||base==Color.parseColor(shells.last())){
            p.color=0x33ffffff
            for(i in 0..6){
                val inset=u*(.09f+i*.016f)
                c.drawRoundRect(inset,inset,width-inset,height-inset,u*.03f,u*.03f,p.apply{style=Paint.Style.STROKE;strokeWidth=2f})
            }
            p.style=Paint.Style.FILL
        }
        for((a,b) in listOf(.04f to .265f,.27f to .73f,.735f to .96f))
            shade(RectF(width*a,0f,width*b,u*.056f),base,u*.012f,false)
        // Perforated speaker and inset power light.
        for(i in -2..2) for(j in -2..2)if(i*i+j*j<=5){
            val x=width*.51f+i*u*.021f
            val y=height*.65f+j*u*.021f
            p.color=0x70ffffff;c.drawCircle(x,y+u*.003f,u*.006f,p)
            p.color=0x990c0715.toInt();c.drawCircle(x,y,u*.006f,p)
        }
        p.color=0xff35413f.toInt();c.drawCircle(width*.5f,height*.13f,u*.017f,p)
        p.color=0xff68f5ba.toInt();c.drawCircle(width*.5f,height*.13f,u*.011f,p)
        if(prefs["hide"]!="1"||onMove!=null){
            val style=prefs["pad"]?:"0"
            val joined=standardCross()
            if(joined)ring(c,width*.235f,height*.47f,u*.213f)
            if(style=="2"){
                val x=width*.235f;val y=height*.47f;val r=u*.18f
                shade(RectF(x-r,y-r,x+r,y+r),Color.DKGRAY,r,false)
                val cx=x+dx*r*.45f;val cy=y+dy*r*.45f
                shade(RectF(cx-r*.6f,cy-r*.6f,cx+r*.6f,cy+r*.6f),0xff575866.toInt(),r,false)
            }
            for(i in labels.indices){
                if(i in 4..7 && style=="2")continue
                val r=rect(i)
                val down=(keys or held) and (1 shl i)!=0 || i==11&&active
                if(down)r.offset(0f,u*.01f)
                val col=if(i==11&&active)0xff08785f.toInt() else Color.parseColor(prefs["color$i"]?:prefs["button"]?:"#343243")
                val alpha=(255*number("alpha$i",1f)).toInt()
                if(i==4&&joined)shade(RectF(rect(6).left,rect(6).centerY(),rect(7).right,rect(7).centerY()),col,0f,false,alpha)
                if(i<2)ring(c,r.centerX(),r.centerY(),r.width()*.59f)
                shade(r,col,if(i in 4..7&&style=="0")u*.012f else r.height()/2,down,alpha)
                p.color=Color.WHITE;p.alpha=alpha;p.textAlign=Paint.Align.CENTER;p.isFakeBoldText=true
                p.textSize=min(r.height()*.44f,r.width()*1.4f/labels[i].length)
                c.drawText(labels[i],r.centerX(),r.centerY()-(p.ascent()+p.descent())/2,p)
                if(i==7&&joined){
                    p.color=0x660e091a;c.drawCircle(width*.235f,height*.47f,u*.039f,p)
                }
            }
        }
        canvasRef=null
    }
    fun release(){removeCallbacks(lockPress);held=0;keys=0;dx=0f;dy=0f;onKeys(0);invalidate()}
    override fun onTouchEvent(e:MotionEvent):Boolean{
        if(onMove!=null){
            if(e.actionMasked==0)drag=labels.indices.firstOrNull{rect(it).contains(e.x,e.y)}?:-1
            if(drag>=0&&e.actionMasked==2){parent.requestDisallowInterceptTouchEvent(true);onMove!!(drag,(e.x/width).coerceIn(.1f,.9f),(e.y/height).coerceIn(.1f,.9f))}
            return true
        }
        if(e.actionMasked==MotionEvent.ACTION_CANCEL){release();return true}
        if(prefs["hide"]=="1")return false
        var next=0;dx=0f;dy=0f
        for(j in 0 until e.pointerCount){
            if(e.actionMasked in listOf(1,6)&&e.actionIndex==j)continue
            val x=e.getX(j);val y=e.getY(j)
            val a=(x-width*.235f)/(unit*.18f);val b=(y-height*.47f)/(unit*.18f)
            if(prefs["pad"]=="2"&&hypot(a,b)<1.32f){
                dx=a.coerceIn(-1f,1f);dy=b.coerceIn(-1f,1f)
                next=next or direction(a,b,number("dead",.2f))
            }else if(standardCross()&&hypot(a,b)<=1.18f){
                next=next or direction(a,b,.22f)
            }else for(i in labels.indices){
                if(i in 4..7&&(prefs["pad"]=="2"||standardCross()))continue
                val r=rect(i)
                if(r.contains(x,y)&& (i !in 0..1||hypot(x-r.centerX(),y-r.centerY())<=r.width()/2))next=next or (1 shl i)
            }
        }
        val added=next and keys.inv()
        if(next!=keys){
            removeCallbacks(lockPress)
            held=held and added.inv()
            if(next and 1023!=0&&prefs["hold"]=="1")postDelayed(lockPress,650)
        }
        val changing=keys and 240!=0&&prefs["pad"]=="2"
        keys=next;onKeys((keys or held) and 1023)
        if(added and 2048!=0)onAction(11)
        if(added and 1024!=0)onAction(10)
        if(added!=0&&(!changing||prefs["stickBuzz"]!="0"||added and 240.inv()!=0))buzz()
        invalidate();return true
    }
    private fun buzz(){
        val now=SystemClock.elapsedRealtime()
        if(prefs["buzz"]!="0"&&now-pulse>40){
            pulse=now
            vibrator.vibrate(VibrationEffect.createOneShot(number("ms",12f).toLong(),if(vibrator.hasAmplitudeControl())number("power",95f).toInt() else -1))
        }
    }
}
