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
    // Paleta padrão clara do desenho original.
    private var keyboardColor=Color.rgb(225,225,228)
    private var mouseColor=Color.rgb(205,205,208)
    private var padColor=Color.rgb(155,155,158)
    private var mouseStyle=0
    private var hatStyle=0
    private var glassesStyle=0
    private var backgroundStyle=0
    private var rgbEnabled=false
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
    private var rightReachX = 420f
    private var rightReachY = 190f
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
        val targetY=target.second-3f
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
                    rightReachX=420f
                    rightReachY=190f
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
                    val point = keyboardPoint(cursor+w/2f, v+0.085f)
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
        return fallback.x to fallback.y
    }
    private fun path(c:Canvas,p:Paint,build:Path.()->Unit){c.drawPath(Path().apply(build),p)}
    private fun polygon(c:Canvas,p:Paint,vararg xy:Float){val q=Path();q.moveTo(xy[0],xy[1]);var i=2;while(i<xy.size){q.lineTo(xy[i],xy[i+1]);i+=2};q.close();c.drawPath(q,p)}
    private fun drawMouse(c:Canvas){
        c.save()
        c.translate(mouseOffsetX*0.35f,mouseOffsetY*0.25f)
        c.rotate(-18f+mouseLean*.12f+mouseTurn,125f,235f)
        val body=RectF(92f,210f,158f,260f)
        c.drawOval(RectF(body).apply{offset(0f,4f)},Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.argb(65,0,0,0)})
        val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=if(mouseStyle==1)Color.rgb(238,238,241) else mouseColor}
        c.drawOval(body,fill)
        val mp=Path().apply{addOval(body,Path.Direction.CW)}
        drawTexture(c,"mouse",mp)
        c.drawOval(body,outline)
        c.drawLine(125f,211f,125f,228f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(115,115,120);strokeWidth=1.5f})
        c.drawRoundRect(RectF(120f,216f,130f,226f),4f,4f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(145,145,150)})
        if(mouseProgress>0f)c.drawOval(RectF(114f,227f,136f,243f),softPink)
        c.restore()
    }
    private data class KeyCap(val label:String,val code:Int,val units:Float=1f)
    private fun keyboardPoint(u:Float,v:Float):PointF {
        // Teclado ampliado, com a perspectiva compartilhada pelas teclas e pela animação.
        // Perspectiva diagonal do teclado do desenho original.
        val topX=230f+(510f-230f)*u; val topY=210f+(245f-210f)*u
        val bottomX=110f+(485f-110f)*u; val bottomY=300f+(354f-300f)*u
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
        val legend=Paint(keyLegend).apply{ textSize=if(label.length>3)5.6f else 8f; color=if(active)Color.WHITE else Color.rgb(65,65,70) }
        c.drawText(label,center.x,center.y+2.1f,legend)
        if(rgbEnabled){
            val glow=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=rgbColor((u*250f+v*90f)%360f);style=Paint.Style.STROKE;strokeWidth=0.65f}
            c.drawLine(a.x+1f,a.y+1f,b.x-1f,b.y+1f,glow)
        }
    }
    private fun drawKeyboard(c:Canvas){
        val body=Paint(Paint.ANTI_ALIAS_FLAG).apply{shader=LinearGradient(230f,210f,360f,354f,Color.rgb(248,248,249),Color.rgb(190,190,194),Shader.TileMode.CLAMP)}
        polygon(c,body,230f,210f,510f,245f,485f,354f,110f,300f)
        val kbPath=Path().apply{moveTo(230f,210f);lineTo(510f,245f);lineTo(485f,354f);lineTo(110f,300f);close()}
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
        if(rgbEnabled){val strip=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=rgbColor(170f);strokeWidth=3f;strokeCap=Paint.Cap.ROUND};c.drawLine(270f,352f,622f,302f,strip)}
    }
    private fun drawLeftArm(c:Canvas){
        val endX=126f+leftReach*.65f+mouseOffsetX*.55f; val endY=255f+(mouseLean*.12f)+(mouseOffsetY*.6f)+(mouseProgress*7f)
        path(c,white){moveTo(202f,171f);cubicTo(165f,178f,132f,205f,endX-15f,endY-8f);cubicTo(endX-29f,endY+18f,endX-7f,endY+36f, endX+17f,endY+22f);cubicTo(160f,244f,184f,213f,222f,204f);close()}
        path(c,outline){moveTo(202f,171f);cubicTo(165f,178f,132f,205f,endX-15f,endY-8f);cubicTo(endX-29f,endY+18f,endX-7f,endY+36f,endX+17f,endY+22f);cubicTo(160f,244f,184f,213f,222f,204f)}
        // A pata apoiada no mouse também mantém o tamanho de uma mão, não de um dedo.
        c.drawOval(RectF(endX-18f,endY-9f,endX+18f,endY+17f),softPink)
        c.drawOval(RectF(endX-16f,endY-7f,endX+16f,endY+15f),white)
        c.drawOval(RectF(endX-8f,endY+2f,endX+8f,endY+11f),pink)
        c.drawCircle(endX-12f,endY-5f,4f,pink);c.drawCircle(endX-4f,endY-9f,4f,pink);c.drawCircle(endX+5f,endY-9f,4f,pink);c.drawCircle(endX+13f,endY-4f,4f,pink)
    }
    private fun drawRightArm(c:Canvas){
        val x=rightReachX
        val y=rightReachY
        // Braço sai de trás da borda da mesa e alcança a tecla pressionada.
        path(c,white){moveTo(500f,164f);cubicTo(520f,182f,535f,205f,x+10f,y-10f);cubicTo(x+18f,y-5f,x+16f,y+9f,x+5f,y+11f);cubicTo(x-7f,y+13f,x-13f,y+4f,x-9f,y-7f);cubicTo(430f,218f,438f,181f,454f,166f);close()}
        path(c,outline){moveTo(500f,164f);cubicTo(520f,182f,535f,205f,x+10f,y-10f);cubicTo(x+18f,y-5f,x+16f,y+9f,x+5f,y+11f);cubicTo(x-7f,y+13f,x-13f,y+4f,x-9f,y-7f);cubicTo(430f,218f,438f,181f,454f,166f)}
        // Patinha larga: cobre a tecla pressionada e parte das teclas vizinhas,
        // como no desenho de referência, em vez de parecer um dedo minúsculo.
        val pawOutline=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.BLACK;style=Paint.Style.STROKE;strokeWidth=4.2f;strokeCap=Paint.Cap.ROUND}
        c.drawOval(RectF(x-18f,y-13f,x+18f,y+15f),white)
        c.drawOval(RectF(x-18f,y-13f,x+18f,y+15f),pawOutline)
        c.drawOval(RectF(x-8f,y+1f,x+8f,y+10f),softPink)
        c.drawOval(RectF(x-7f,y+2f,x+7f,y+9f),pink)
        c.drawCircle(x-12f,y-7f,4.1f,pink);c.drawCircle(x-4f,y-11f,4.2f,pink);c.drawCircle(x+5f,y-11f,4.2f,pink);c.drawCircle(x+13f,y-6f,4.0f,pink)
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
        // Silhueta simétrica do gato: cabeça arredondada e duas orelhas pontudas.
        path(canvas,white){moveTo(130f,190f);cubicTo(122f,145f,151f,91f,213f,62f);cubicTo(240f,48f,265f,43f,278f,39f);lineTo(292f,15f);cubicTo(300f,2f,309f,20f,320f,48f);cubicTo(365f,55f,411f,78f,444f,105f);lineTo(472f,57f);cubicTo(487f,48f,491f,73f,488f,108f);cubicTo(486f,143f,477f,169f,492f,198f);cubicTo(481f,232f,433f,250f,315f,250f);cubicTo(205f,250f,144f,232f,130f,190f);close()}
        path(canvas,outline){moveTo(130f,190f);cubicTo(122f,145f,151f,91f,213f,62f);cubicTo(240f,48f,265f,43f,278f,39f);lineTo(292f,15f);cubicTo(300f,2f,309f,20f,320f,48f);cubicTo(365f,55f,411f,78f,444f,105f);lineTo(472f,57f);cubicTo(487f,48f,491f,73f,488f,108f);cubicTo(486f,143f,477f,169f,492f,198f);cubicTo(481f,232f,433f,250f,315f,250f);cubicTo(205f,250f,144f,232f,130f,190f)}
        // Interior das duas orelhas, em posições espelhadas.
        val earPink=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(255,205,215)}
        path(canvas,earPink){moveTo(214f,91f);lineTo(230f,43f);cubicTo(235f,35f,242f,39f,250f,53f);lineTo(267f,79f);cubicTo(248f,80f,230f,84f,214f,91f);close()}
        path(canvas,earPink){moveTo(373f,79f);lineTo(390f,53f);cubicTo(398f,39f,405f,35f,410f,43f);lineTo(426f,91f);cubicTo(410f,84f,392f,80f,373f,79f);close()}
        // Rosto simples e equilibrado, com olhos e focinho centralizados.
        canvas.drawCircle(242f,132f,9f,black);canvas.drawCircle(360f,145f,9f,black)
        path(canvas,outline){moveTo(292f,145f);cubicTo(301f,160f,312f,161f,320f,148f);cubicTo(328f,161f,339f,160f,348f,145f)}
        val blush=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.argb(42,244,137,157)}
        canvas.drawOval(RectF(218f,151f,251f,165f),blush);canvas.drawOval(RectF(389f,151f,422f,165f),blush)
        val fur=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(215,215,221);strokeWidth=1.4f;strokeCap=Paint.Cap.ROUND}
        canvas.drawLine(178f,150f,169f,155f,fur);canvas.drawLine(181f,157f,171f,164f,fur)
        canvas.drawLine(462f,150f,471f,155f,fur);canvas.drawLine(459f,157f,469f,164f,fur)
        drawFaceAccessories(canvas)
        // Mesa branca com borda frontal escura e sombra fina.
        polygon(canvas,desk,0f,150f,640f,260f,640f,360f,0f,360f)
        canvas.drawLine(0f,150f,640f,260f,Paint(outline).apply{strokeWidth=5.5f})
        canvas.drawLine(0f,156f,640f,266f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(205,205,210);strokeWidth=2f})
        // Mousepad largo e cinza, à esquerda, como no original.
        polygon(canvas,deskShade,0f,164f,190f,194f,285f,275f,0f,265f)
        polygon(canvas,padPaint,0f,158f,190f,188f,278f,268f,0f,258f)
        val padPath=Path().apply{moveTo(0f,158f);lineTo(190f,188f);lineTo(278f,268f);lineTo(0f,258f);close()}
        drawTexture(canvas,"mousepad",padPath)
        path(canvas,outline){moveTo(0f,200f);lineTo(188f,212f);lineTo(276f,305f);lineTo(0f,334f);close()}
        drawMouse(canvas)
        drawKeyboard(canvas)
        // Braços/patas na frente da mesa: mão esquerda no mouse e direita nas teclas.
        drawLeftArm(canvas);drawRightArm(canvas)
        canvas.restore()
    }
}
