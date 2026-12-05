package com.example.bongocat

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.view.KeyEvent
import android.view.View
import android.animation.ValueAnimator
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.view.animation.AccelerateDecelerateInterpolator
import kotlin.math.abs

/** Mascote vetorial em camadas: cabeça atrás da mesa e braços/patas por cima dos periféricos. */
class CatOverlayView(context: Context) : View(context) {
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.BLACK; style=Paint.Style.STROKE; strokeWidth=5.5f; strokeCap=Paint.Cap.ROUND; strokeJoin=Paint.Join.ROUND }
    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.WHITE; style=Paint.Style.FILL }
    private val black = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.rgb(18,18,20) }
    private val pink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.rgb(244,137,157) }
    private val softPink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.rgb(255,218,226) }
    private val desk = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.rgb(255,255,255) }
    private val deskShade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.rgb(225,225,229) }
    private val padPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.rgb(150,150,153) }
    private val mousePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.rgb(35,35,39) }
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.rgb(45,45,51) }
    private val keyEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.rgb(93,93,103); style=Paint.Style.STROKE; strokeWidth=1f }
    private val keyLegend = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.rgb(225,225,232); textSize=9f; textAlign=Paint.Align.CENTER; typeface=Typeface.create("sans-serif",Typeface.BOLD) }
    private val rgb = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth=6f; strokeCap=Paint.Cap.ROUND }
    private var keyboardColor=Color.rgb(35,35,40)
    private var mouseColor=Color.rgb(35,35,40)
    private var padColor=Color.rgb(150,150,153)
    private var mouseStyle=0
    private var hatStyle=0
    private var glassesStyle=0
    private var backgroundStyle=0
    private var rgbEnabled=true
    private var rgbPhase=0f
    private val textures=mutableMapOf<String,Bitmap>()
    private var rgbAnimator:ValueAnimator?=null
    private var pressedKey = -1
    private var keyProgress = 0f
    private var mouseProgress = 0f
    private var mouseLean = 0f
    private var mouseTurn = 0f
    private var mouseOffsetX = 0f
    private var mouseOffsetY = 0f
    private var mouseTurnAnimator: ValueAnimator? = null
    private var lastMouseX = Float.NaN
    private var lastMouseY = Float.NaN
    private var leftReach = 0f
    private var rightReachX = 470f
    private var rightReachY = 215f
    private var keyAnimator: ValueAnimator? = null
    private var mouseAnimator: ValueAnimator? = null

    fun setKeyboardColor(c:Int){keyboardColor=c;invalidate()}
    fun setMouseColor(c:Int){mouseColor=c;invalidate()}
    fun setMousepadColor(c:Int){padColor=c;padPaint.color=c;invalidate()}
    fun setMouseStyle(style:Int){mouseStyle=style.coerceIn(0,2);invalidate()}
    fun setHatStyle(style:Int){hatStyle=style.coerceIn(0,3);invalidate()}
    fun setGlassesStyle(style:Int){glassesStyle=style.coerceIn(0,3);invalidate()}
    fun setBackgroundStyle(style:Int){backgroundStyle=style.coerceIn(0,4);invalidate()}
    fun setRgbEnabled(enabled:Boolean){rgbEnabled=enabled;invalidate()}
    fun setSkin(skin:String){
        when(skin){
            "midnight" -> { white.color=Color.rgb(65,68,83); pink.color=Color.rgb(125,139,255); softPink.color=Color.rgb(180,190,255) }
            "strawberry" -> { white.color=Color.rgb(255,224,231); pink.color=Color.rgb(239,92,132); softPink.color=Color.rgb(255,190,207) }
            "cream" -> { white.color=Color.rgb(247,225,185); pink.color=Color.rgb(214,145,105); softPink.color=Color.rgb(250,211,172) }
            "mint" -> { white.color=Color.rgb(218,249,235); pink.color=Color.rgb(92,185,151); softPink.color=Color.rgb(174,232,205) }
            else -> { white.color=Color.WHITE; pink.color=Color.rgb(244,137,157); softPink.color=Color.rgb(255,218,226) }
        }
        invalidate()
    }
    fun setTexture(kind:String,uri:Uri?){
        textures.remove(kind)?.recycle()
        if(uri!=null) try {
            val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            context.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,opts)}
            val sample=if(opts.outWidth>1600||opts.outHeight>1600) 2 else 1
            val bmpOpts=BitmapFactory.Options().apply{inSampleSize=sample}
            context.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,bmpOpts)}?.let{textures[kind]=it}
        } catch(_:Exception){}
        invalidate()
    }
    private fun drawTexture(c:Canvas,kind:String,shape:Path){
        val bmp=textures[kind]?:return
        c.save();c.clipPath(shape);val bounds=RectF();shape.computeBounds(bounds,true)
        c.drawBitmap(bmp,null,bounds,Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG));c.restore()
    }
    private fun rgbColor(offset:Float=0f)=Color.HSVToColor(floatArrayOf((rgbPhase+offset)%360f,0.88f,1f))
    override fun onAttachedToWindow(){super.onAttachedToWindow();if(rgbAnimator==null)rgbAnimator=ValueAnimator.ofFloat(0f,360f).apply{duration=5200;repeatCount=ValueAnimator.INFINITE;addUpdateListener{rgbPhase=it.animatedValue as Float;if(rgbEnabled)invalidate()};start()}}
    override fun onDetachedFromWindow(){rgbAnimator?.cancel();rgbAnimator=null;keyAnimator?.cancel();mouseAnimator?.cancel();mouseTurnAnimator?.cancel();super.onDetachedFromWindow()}

    /** Dispara no mesmo ACTION_DOWN recebido pelo serviço de acessibilidade. */
    fun keyTap(keyCode:Int = KeyEvent.KEYCODE_A) {
        pressedKey=keyCode
        val target=keyCenter(keyCode)
        val targetX=target.first
        val targetY=target.second-12f
        val startX=rightReachX
        val startY=rightReachY
        keyAnimator?.cancel()
        keyProgress=0f
        keyAnimator=ValueAnimator.ofFloat(0f,1f,0f).apply {
            duration=280
            interpolator=AccelerateDecelerateInterpolator()
            addUpdateListener { animator ->
                val p=animator.animatedValue as Float
                val returning=animator.currentPlayTime >= animator.duration/2
                val t=if(returning) (1f-p).coerceIn(0f,1f) else p.coerceIn(0f,1f)
                if(returning) {
                    rightReachX=targetX+(470f-targetX)*t
                    rightReachY=targetY+(215f-targetY)*t
                } else {
                    rightReachX=startX+(targetX-startX)*t
                    rightReachY=startY+(targetY-startY)*t
                }
                keyProgress=p
                invalidate()
            }
            addListener(object:AnimatorListenerAdapter(){
                override fun onAnimationEnd(animation:Animator) {
                    rightReachX=470f
                    rightReachY=215f
                    keyProgress=0f
                    pressedKey=-1
                    invalidate()
                }
            })
            start()
        }
    }
    fun mouseClick() {
        mouseAnimator?.cancel()
        mouseProgress=1f
        invalidate()
        mouseAnimator=ValueAnimator.ofFloat(1f,0f).apply {
            duration=85
            addUpdateListener { mouseProgress=it.animatedValue as Float; invalidate() }
            start()
        }
    }
    /** Usa deslocamento real do ponteiro, sem throttle artificial de 90 ms. */
    fun globalMouseMove(x:Float,y:Float){
        if(lastMouseX.isNaN()){lastMouseX=x;lastMouseY=y;return}
        val dx=x-lastMouseX; val dy=y-lastMouseY
        lastMouseX=x;lastMouseY=y
        if(abs(dx)+abs(dy)<0.35f)return
        mouseOffsetX=(mouseOffsetX + dx*0.12f).coerceIn(-58f,58f)
        mouseOffsetY=(mouseOffsetY + dy*0.12f).coerceIn(-30f,30f)
        mouseLean=(mouseLean + dx*0.075f).coerceIn(-32f,32f)
        mouseTurn=(dx*0.25f).coerceIn(-8f,8f)
        invalidate()
    }
    fun bounce(){keyTap(KeyEvent.KEYCODE_SPACE);mouseClick()}

    private fun keyCenter(code:Int):Pair<Float,Float>{
        // Use exactly the same rows, key widths and perspective as drawKeyboard().
        val rows = listOf(
            listOf(KeyCap("ESC",KeyEvent.KEYCODE_ESCAPE),KeyCap("1",KeyEvent.KEYCODE_1),KeyCap("2",KeyEvent.KEYCODE_2),KeyCap("3",KeyEvent.KEYCODE_3),KeyCap("4",KeyEvent.KEYCODE_4),KeyCap("5",KeyEvent.KEYCODE_5),KeyCap("6",KeyEvent.KEYCODE_6),KeyCap("7",KeyEvent.KEYCODE_7),KeyCap("8",KeyEvent.KEYCODE_8),KeyCap("9",KeyEvent.KEYCODE_9),KeyCap("0",KeyEvent.KEYCODE_0),KeyCap("-",KeyEvent.KEYCODE_MINUS),KeyCap("=",KeyEvent.KEYCODE_EQUALS),KeyCap("⌫",KeyEvent.KEYCODE_DEL)),
            listOf(KeyCap("TAB",KeyEvent.KEYCODE_TAB,1.35f),KeyCap("Q",KeyEvent.KEYCODE_Q),KeyCap("W",KeyEvent.KEYCODE_W),KeyCap("E",KeyEvent.KEYCODE_E),KeyCap("R",KeyEvent.KEYCODE_R),KeyCap("T",KeyEvent.KEYCODE_T),KeyCap("Y",KeyEvent.KEYCODE_Y),KeyCap("U",KeyEvent.KEYCODE_U),KeyCap("I",KeyEvent.KEYCODE_I),KeyCap("O",KeyEvent.KEYCODE_O),KeyCap("P",KeyEvent.KEYCODE_P),KeyCap("[",KeyEvent.KEYCODE_LEFT_BRACKET),KeyCap("]",KeyEvent.KEYCODE_RIGHT_BRACKET),KeyCap("\\",KeyEvent.KEYCODE_BACKSLASH,0.65f)),
            listOf(KeyCap("CAPS",KeyEvent.KEYCODE_CAPS_LOCK,1.55f),KeyCap("A",KeyEvent.KEYCODE_A),KeyCap("S",KeyEvent.KEYCODE_S),KeyCap("D",KeyEvent.KEYCODE_D),KeyCap("F",KeyEvent.KEYCODE_F),KeyCap("G",KeyEvent.KEYCODE_G),KeyCap("H",KeyEvent.KEYCODE_H),KeyCap("J",KeyEvent.KEYCODE_J),KeyCap("K",KeyEvent.KEYCODE_K),KeyCap("L",KeyEvent.KEYCODE_L),KeyCap(";",KeyEvent.KEYCODE_SEMICOLON),KeyCap("'",KeyEvent.KEYCODE_APOSTROPHE),KeyCap("ENTER",KeyEvent.KEYCODE_ENTER,1.45f)),
            listOf(KeyCap("SHIFT",KeyEvent.KEYCODE_SHIFT_LEFT,1.8f),KeyCap("Z",KeyEvent.KEYCODE_Z),KeyCap("X",KeyEvent.KEYCODE_X),KeyCap("C",KeyEvent.KEYCODE_C),KeyCap("V",KeyEvent.KEYCODE_V),KeyCap("B",KeyEvent.KEYCODE_B),KeyCap("N",KeyEvent.KEYCODE_N),KeyCap("M",KeyEvent.KEYCODE_M),KeyCap(",",KeyEvent.KEYCODE_COMMA),KeyCap(".",KeyEvent.KEYCODE_PERIOD),KeyCap("/",KeyEvent.KEYCODE_SLASH),KeyCap("SHIFT",KeyEvent.KEYCODE_SHIFT_RIGHT,1.8f)),
            listOf(KeyCap("CTRL",KeyEvent.KEYCODE_CTRL_LEFT,1.25f),KeyCap("WIN",KeyEvent.KEYCODE_META_LEFT,1.15f),KeyCap("ALT",KeyEvent.KEYCODE_ALT_LEFT,1.15f),KeyCap("SPACE",KeyEvent.KEYCODE_SPACE,5.1f),KeyCap("ALT",KeyEvent.KEYCODE_ALT_RIGHT,1.15f),KeyCap("FN",KeyEvent.KEYCODE_FUNCTION,1.1f),KeyCap("☰",KeyEvent.KEYCODE_MENU,1.05f),KeyCap("CTRL",KeyEvent.KEYCODE_CTRL_RIGHT,1.05f))
        )
        rows.forEachIndexed { rowIndex, row ->
            val total = row.sumOf { it.units.toDouble() }.toFloat()
            var cursor = 0f
            val v = rowIndex*0.195f+0.035f
            row.forEach { key ->
                val w = key.units/total
                if (key.code == code) {
                    val point = scaledKeyboardPoint(keyboardPoint(cursor+w/2f, v+0.085f))
                    return point.x to point.y
                }
                cursor += w
            }
        }
        // Navigation/numpad keys absent from this compact 61-key drawing.
        val fallback = when(code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> keyboardPoint(0.82f,0.12f)
            KeyEvent.KEYCODE_DPAD_DOWN -> keyboardPoint(0.88f,0.12f)
            KeyEvent.KEYCODE_DPAD_UP -> keyboardPoint(0.88f,0.22f)
            KeyEvent.KEYCODE_DPAD_RIGHT -> keyboardPoint(0.94f,0.12f)
            else -> keyboardPoint(0.52f,0.52f)
        }
        val scaledFallback=scaledKeyboardPoint(fallback)
        return scaledFallback.x to scaledFallback.y
    }
    private fun path(c:Canvas,p:Paint,build:Path.()->Unit){c.drawPath(Path().apply(build),p)}
    private fun polygon(c:Canvas,p:Paint,vararg xy:Float){val q=Path();q.moveTo(xy[0],xy[1]);var i=2;while(i<xy.size){q.lineTo(xy[i],xy[i+1]);i+=2};q.close();c.drawPath(q,p)}
    private fun drawMouse(c:Canvas){
        c.save(); c.translate(mouseOffsetX,mouseOffsetY); c.rotate(55f+mouseLean*.22f+mouseTurn,130f,273f); c.scale(1.2f,1.2f,130f,282f)
        val fill=when(mouseStyle){1->Paint(mousePaint).apply{color=Color.rgb(239,239,243)};else->Paint(mousePaint).apply{color=mouseColor}}
        val r=if(mouseStyle==2)RectF(91f,238f,166f,326f) else RectF(96f,238f,160f,326f)
        c.drawRoundRect(RectF(r).apply{offset(0f,5f)},if(mouseStyle==2)16f else 28f,if(mouseStyle==2)16f else 28f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.argb(100,0,0,0)})
        c.drawRoundRect(r,if(mouseStyle==2)16f else 28f,if(mouseStyle==2)16f else 28f,fill)
        val mp=Path().apply{addRoundRect(r,if(mouseStyle==2)16f else 28f,if(mouseStyle==2)16f else 28f,Path.Direction.CW)}
        drawTexture(c,"mouse",mp)
        c.drawRoundRect(r,if(mouseStyle==2)16f else 28f,if(mouseStyle==2)16f else 28f,outline)
        c.drawRoundRect(RectF(r.left+4f,r.top+3f,r.right-4f,r.top+34f),18f,18f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.argb(34,255,255,255)})
        c.drawLine(128f,240f,128f,273f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.argb(190,8,9,12);strokeWidth=1.5f})
        c.drawRoundRect(RectF(123f,248f,133f,266f),4f,4f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(185,190,201)})
        c.drawLine(125f,252f,131f,252f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.DKGRAY;strokeWidth=1f})
        c.drawRoundRect(RectF(151f,277f,157f,289f),2f,2f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(105,110,123)})
        if(rgbEnabled){c.drawLine(105f,318f,151f,318f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=rgbColor(80f);strokeWidth=4f;strokeCap=Paint.Cap.ROUND});c.drawCircle(128f,270f,6f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=rgbColor(180f)})}
        if(mouseProgress>0f)c.drawCircle(128f,270f,10f*mouseProgress,softPink)
        c.restore()
    }
    private data class KeyCap(val label:String,val code:Int,val units:Float=1f)
    private fun scaledKeyboardPoint(point:PointF):PointF {
        val scale=0.86f
        return PointF(480f+(point.x-480f)*scale,270f+(point.y-270f)*scale)
    }
    private fun keyboardPoint(u:Float,v:Float):PointF {
        // Bilinear projection: each key follows the same trapezoid perspective as the chassis.
        val topX=322f+(590f-322f)*u; val topY=220f+(182f-220f)*u
        val bottomX=350f+(635f-350f)*u; val bottomY=356f+(305f-356f)*u
        return PointF(topX+(bottomX-topX)*v,topY+(bottomY-topY)*v)
    }
    private fun drawCap(c:Canvas,u:Float,v:Float,w:Float,h:Float,label:String,code:Int){
        val insetU=0.012f; val insetV=0.018f
        val a=keyboardPoint(u+insetU,v+insetV); val b=keyboardPoint(u+w-insetU,v+insetV)
        val d=keyboardPoint(u+insetU,v+h-insetV); val e=keyboardPoint(u+w-insetU,v+h-insetV)
        val down=2.1f
        val side=Path().apply{moveTo(d.x,d.y);lineTo(e.x,e.y);lineTo(e.x+0.3f,e.y+down);lineTo(d.x+0.3f,d.y+down);close()}
        c.drawPath(side,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(12,13,17)})
        val face=Path().apply{moveTo(a.x,a.y);lineTo(b.x,b.y);lineTo(e.x,e.y);lineTo(d.x,d.y);close()}
        val active=code==pressedKey && keyProgress>.05f
        val base=if(active)Color.rgb(167,111,180) else keyboardColor
        c.drawPath(face,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=base;style=Paint.Style.FILL})
        c.drawPath(face,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.argb(105,255,255,255);style=Paint.Style.STROKE;strokeWidth=0.8f})
        val center=keyboardPoint(u+w/2f,v+h/2f)
        val legend=Paint(keyLegend).apply{ textSize=if(label.length>3)4.8f else 6.6f; color=if(active)Color.WHITE else Color.rgb(236,239,247) }
        c.drawText(label,center.x,center.y+2.1f,legend)
        if(rgbEnabled){
            val glow=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=rgbColor((u*250f+v*90f)%360f);style=Paint.Style.STROKE;strokeWidth=0.65f}
            c.drawLine(a.x+1f,a.y+1f,b.x-1f,b.y+1f,glow)
        }
    }
    private fun drawKeyboard(c:Canvas){
        c.save()
        c.scale(0.86f,0.86f,480f,270f)
        val body=Paint(Paint.ANTI_ALIAS_FLAG).apply{shader=LinearGradient(320f,190f,390f,360f,Color.rgb(68,72,84),Color.rgb(19,21,28),Shader.TileMode.CLAMP)}
        polygon(c,body,322f,220f,590f,182f,635f,305f,350f,356f)
        val kbPath=Path().apply{moveTo(322f,220f);lineTo(590f,182f);lineTo(635f,305f);lineTo(350f,356f);close()}
        drawTexture(c,"keyboard",kbPath)
        c.drawPath(kbPath,Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE;strokeWidth=7f;color=Color.rgb(10,11,15)})
        c.drawPath(kbPath,Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE;strokeWidth=1.4f;color=Color.rgb(119,125,141)})
        // Layout compacto de 61 teclas inspirado no Redragon Fizz K617: 14/14/13/12/8.
        val rows=listOf(
            listOf(KeyCap("ESC",KeyEvent.KEYCODE_ESCAPE),KeyCap("1",KeyEvent.KEYCODE_1),KeyCap("2",KeyEvent.KEYCODE_2),KeyCap("3",KeyEvent.KEYCODE_3),KeyCap("4",KeyEvent.KEYCODE_4),KeyCap("5",KeyEvent.KEYCODE_5),KeyCap("6",KeyEvent.KEYCODE_6),KeyCap("7",KeyEvent.KEYCODE_7),KeyCap("8",KeyEvent.KEYCODE_8),KeyCap("9",KeyEvent.KEYCODE_9),KeyCap("0",KeyEvent.KEYCODE_0),KeyCap("-",KeyEvent.KEYCODE_MINUS),KeyCap("=",KeyEvent.KEYCODE_EQUALS),KeyCap("⌫",KeyEvent.KEYCODE_DEL)),
            listOf(KeyCap("TAB",KeyEvent.KEYCODE_TAB,1.35f),KeyCap("Q",KeyEvent.KEYCODE_Q),KeyCap("W",KeyEvent.KEYCODE_W),KeyCap("E",KeyEvent.KEYCODE_E),KeyCap("R",KeyEvent.KEYCODE_R),KeyCap("T",KeyEvent.KEYCODE_T),KeyCap("Y",KeyEvent.KEYCODE_Y),KeyCap("U",KeyEvent.KEYCODE_U),KeyCap("I",KeyEvent.KEYCODE_I),KeyCap("O",KeyEvent.KEYCODE_O),KeyCap("P",KeyEvent.KEYCODE_P),KeyCap("[",KeyEvent.KEYCODE_LEFT_BRACKET),KeyCap("]",KeyEvent.KEYCODE_RIGHT_BRACKET),KeyCap("\\",KeyEvent.KEYCODE_BACKSLASH,0.65f)),
            listOf(KeyCap("CAPS",KeyEvent.KEYCODE_CAPS_LOCK,1.55f),KeyCap("A",KeyEvent.KEYCODE_A),KeyCap("S",KeyEvent.KEYCODE_S),KeyCap("D",KeyEvent.KEYCODE_D),KeyCap("F",KeyEvent.KEYCODE_F),KeyCap("G",KeyEvent.KEYCODE_G),KeyCap("H",KeyEvent.KEYCODE_H),KeyCap("J",KeyEvent.KEYCODE_J),KeyCap("K",KeyEvent.KEYCODE_K),KeyCap("L",KeyEvent.KEYCODE_L),KeyCap(";",KeyEvent.KEYCODE_SEMICOLON),KeyCap("'",KeyEvent.KEYCODE_APOSTROPHE),KeyCap("ENTER",KeyEvent.KEYCODE_ENTER,1.45f)),
            listOf(KeyCap("SHIFT",KeyEvent.KEYCODE_SHIFT_LEFT,1.8f),KeyCap("Z",KeyEvent.KEYCODE_Z),KeyCap("X",KeyEvent.KEYCODE_X),KeyCap("C",KeyEvent.KEYCODE_C),KeyCap("V",KeyEvent.KEYCODE_V),KeyCap("B",KeyEvent.KEYCODE_B),KeyCap("N",KeyEvent.KEYCODE_N),KeyCap("M",KeyEvent.KEYCODE_M),KeyCap(",",KeyEvent.KEYCODE_COMMA),KeyCap(".",KeyEvent.KEYCODE_PERIOD),KeyCap("/",KeyEvent.KEYCODE_SLASH),KeyCap("SHIFT",KeyEvent.KEYCODE_SHIFT_RIGHT,1.8f)),
            listOf(KeyCap("CTRL",KeyEvent.KEYCODE_CTRL_LEFT,1.25f),KeyCap("WIN",KeyEvent.KEYCODE_META_LEFT,1.15f),KeyCap("ALT",KeyEvent.KEYCODE_ALT_LEFT,1.15f),KeyCap("SPACE",KeyEvent.KEYCODE_SPACE,5.1f),KeyCap("ALT",KeyEvent.KEYCODE_ALT_RIGHT,1.15f),KeyCap("FN",KeyEvent.KEYCODE_FUNCTION,1.1f),KeyCap("☰",KeyEvent.KEYCODE_MENU,1.05f),KeyCap("CTRL",KeyEvent.KEYCODE_CTRL_RIGHT,1.05f))
        )
        // Faixa de luz interna, visível entre as teclas e na borda frontal.
        if(rgbEnabled){
            for(i in 0..20){val u=i/20f;val a=keyboardPoint(u,0.02f);val b=keyboardPoint(u,0.98f);val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=rgbColor(u*300f);strokeWidth=1.2f};c.drawLine(a.x,a.y,b.x,b.y,p)}
        }
        rows.forEachIndexed{rowIndex,row->
            val total=row.sumOf{it.units.toDouble()}.toFloat();var cursor=0f
            val v=rowIndex*0.195f+0.035f;val h=0.17f
            row.forEach{key->val w=key.units/total;drawCap(c,cursor,v,w,h,key.label,key.code);cursor+=w}
        }
        // Indicadores laterais, parafuso e cabo USB-C do teclado.
        c.drawCircle(342f,224f,2.2f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(180,185,198)})
        c.drawCircle(613f,292f,2.2f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(180,185,198)})
        if(rgbEnabled){val strip=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=rgbColor(170f);strokeWidth=3f;strokeCap=Paint.Cap.ROUND};c.drawLine(360f,348f,622f,301f,strip)}
        c.restore()
    }
    private fun drawLeftArm(c:Canvas){
        val endX=126f+leftReach*.65f+mouseOffsetX*.55f; val endY=255f+(mouseLean*.12f)+(mouseOffsetY*.6f)+(mouseProgress*7f)
        path(c,white){moveTo(202f,171f);cubicTo(165f,178f,132f,205f,endX-15f,endY-8f);cubicTo(endX-29f,endY+18f,endX-7f,endY+36f, endX+17f,endY+22f);cubicTo(160f,244f,184f,213f,222f,204f);close()}
        path(c,outline){moveTo(202f,171f);cubicTo(165f,178f,132f,205f,endX-15f,endY-8f);cubicTo(endX-29f,endY+18f,endX-7f,endY+36f,endX+17f,endY+22f);cubicTo(160f,244f,184f,213f,222f,204f)}
        c.drawOval(RectF(endX-14f,endY-4f,endX+13f,endY+16f),softPink)
        c.drawOval(RectF(endX-11f,endY-1f,endX+10f,endY+12f),pink)
        c.drawCircle(endX-7f,endY-5f,3.2f,pink);c.drawCircle(endX,endY-7f,3.2f,pink);c.drawCircle(endX+7f,endY-5f,3.2f,pink)
    }
    private fun drawRightArm(c:Canvas){
        val x=rightReachX
        val y=rightReachY
        // Braço sai de trás da borda da mesa e alcança a tecla pressionada.
        path(c,white){moveTo(500f,164f);cubicTo(520f,182f,535f,205f,x+20f,y-22f);cubicTo(x+36f,y-8f,x+28f,y+18f,x+8f,y+20f);cubicTo(x-15f,y+20f,x-25f,y+2f,x-17f,y-15f);cubicTo(430f,218f,438f,181f,454f,166f);close()}
        path(c,outline){moveTo(500f,164f);cubicTo(520f,182f,535f,205f,x+20f,y-22f);cubicTo(x+36f,y-8f,x+28f,y+18f,x+8f,y+20f);cubicTo(x-15f,y+20f,x-25f,y+2f,x-17f,y-15f);cubicTo(430f,218f,438f,181f,454f,166f)}
        c.drawOval(RectF(x-12f,y-5f,x+13f,y+17f),softPink)
        c.drawOval(RectF(x-9f,y-2f,x+10f,y+14f),pink)
        c.drawCircle(x-12f,y-11f,4.5f,pink);c.drawCircle(x-2f,y-15f,4.5f,pink);c.drawCircle(x+9f,y-12f,4.5f,pink)
    }
    private fun drawBackground(c:Canvas) {
        val color=when(backgroundStyle){1->Color.rgb(255,231,237);2->Color.rgb(225,239,255);3->Color.rgb(231,248,235);4->Color.rgb(37,31,48);else->Color.TRANSPARENT}
        if(backgroundStyle!=0)c.drawRoundRect(RectF(4f,4f,636f,356f),26f,26f,Paint(Paint.ANTI_ALIAS_FLAG).apply{this.color=color})
    }
    private fun drawFaceAccessories(c:Canvas) {
        if(glassesStyle>0){
            val frame=when(glassesStyle){1->Color.BLACK;2->Color.rgb(225,85,120);else->Color.rgb(90,145,220)}
            val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=frame;style=Paint.Style.STROKE;strokeWidth=5f}
            val lens=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.argb(35,130,190,230)}
            c.drawRoundRect(RectF(226f,116f,287f,153f),13f,13f,lens);c.drawRoundRect(RectF(376f,132f,435f,169f),13f,13f,lens)
            c.drawRoundRect(RectF(226f,116f,287f,153f),13f,13f,p);c.drawRoundRect(RectF(376f,132f,435f,169f),13f,13f,p);c.drawLine(287f,133f,376f,148f,p)
        }
        when(hatStyle){
            1->{val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(235,90,120)};c.drawOval(RectF(270f,24f,430f,78f),p);c.drawRoundRect(RectF(300f,44f,405f,62f),9f,9f,p);c.drawCircle(350f,27f,10f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.WHITE})}
            2->{val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(55,60,82)};c.drawArc(RectF(270f,14f,430f,100f),180f,180f,true,p);c.drawRoundRect(RectF(270f,52f,432f,67f),8f,8f,p);c.drawCircle(350f,18f,7f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(255,210,90)})}
            3->{val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(244,190,75)};c.drawOval(RectF(280f,20f,420f,75f),p);c.drawOval(RectF(325f,5f,375f,43f),Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(255,220,130)})}
        }
    }
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas);canvas.save();canvas.scale(width/640f,height/360f)
        drawBackground(canvas)
        // Cabeça grande atrás da mesa, com orelhas assimétricas e rosto ampliado.
        path(canvas,white){moveTo(136f,190f);cubicTo(139f,119f,194f,68f,279f,47f);lineTo(305f,19f);cubicTo(316f,5f,329f,8f,337f,29f);lineTo(350f,56f);cubicTo(418f,66f,470f,91f,507f,126f);lineTo(531f,106f);cubicTo(546f,94f,555f,104f,551f,129f);lineTo(541f,180f);cubicTo(553f,199f,557f,218f,550f,232f);lineTo(136f,190f);close()}
        path(canvas,outline){moveTo(136f,190f);cubicTo(139f,119f,194f,68f,279f,47f);lineTo(305f,19f);cubicTo(316f,5f,329f,8f,337f,29f);lineTo(350f,56f);cubicTo(418f,66f,470f,91f,507f,126f);lineTo(531f,106f);cubicTo(546f,94f,555f,104f,551f,129f);lineTo(541f,180f);cubicTo(553f,199f,557f,218f,550f,232f)}
        // Interior rosado das orelhas, com brilho suave e volume discreto.
        path(canvas,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(255,205,215)}){moveTo(307f,48f);lineTo(316f,20f);cubicTo(321f,13f,327f,19f,333f,43f);cubicTo(325f,40f,316f,42f,307f,48f);close()}
        path(canvas,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(255,205,215)}){moveTo(535f,132f);lineTo(555f,105f);cubicTo(563f,99f,565f,111f,557f,145f);cubicTo(550f,138f,543f,134f,535f,132f);close()}
        // Face minimalista da referência: olhos redondos e focinho em W.
        canvas.drawCircle(258f,132f,10f,black);canvas.drawCircle(375f,150f,10f,black)
        path(canvas,outline){moveTo(278f,144f);cubicTo(286f,164f,301f,165f,310f,149f);cubicTo(319f,168f,334f,168f,343f,151f)}
        // Bochechas suaves e pequenos fios de pelo nas laterais do rosto.
        val blush=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.argb(42,244,137,157)}
        canvas.drawOval(RectF(218f,151f,251f,165f),blush);canvas.drawOval(RectF(388f,168f,421f,182f),blush)
        val fur=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(215,215,221);strokeWidth=1.4f;strokeCap=Paint.Cap.ROUND}
        canvas.drawLine(178f,150f,169f,155f,fur);canvas.drawLine(181f,157f,171f,164f,fur)
        canvas.drawLine(484f,168f,494f,173f,fur);canvas.drawLine(482f,176f,492f,183f,fur)
        drawFaceAccessories(canvas)
        // Mesa branca com borda frontal escura e sombra fina.
        polygon(canvas,desk,0f,166f,640f,278f,640f,360f,0f,360f)
        canvas.drawLine(0f,166f,640f,278f,Paint(outline).apply{strokeWidth=5.5f})
        canvas.drawLine(0f,172f,640f,284f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(205,205,210);strokeWidth=2f})
        // Mousepad em perspectiva à esquerda.
        polygon(canvas,deskShade,0f,205f,190f,216f,280f,309f,0f,339f)
        polygon(canvas,padPaint,0f,200f,188f,212f,276f,305f,0f,334f)
        val padPath=Path().apply{moveTo(0f,200f);lineTo(188f,212f);lineTo(276f,305f);lineTo(0f,334f);close()}
        drawTexture(canvas,"mousepad",padPath)
        path(canvas,outline){moveTo(0f,200f);lineTo(188f,212f);lineTo(276f,305f);lineTo(0f,334f);close()}
        drawMouse(canvas)
        drawKeyboard(canvas)
        // Braços/patas na frente da mesa: mão esquerda no mouse e direita nas teclas.
        drawLeftArm(canvas);drawRightArm(canvas)
        canvas.restore()
    }
}
