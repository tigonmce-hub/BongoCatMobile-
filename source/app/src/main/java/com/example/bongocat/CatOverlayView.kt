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
import kotlin.math.min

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
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.rgb(238,238,240) }
    private val keyEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.rgb(115,115,120); style=Paint.Style.STROKE; strokeWidth=1f }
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
    private var mouseSensitivity = 1f
    private var mouseSpeed = 1f
    private var leftReach = 0f
    private var rightReachX = 394.5f
    private var rightReachY = 234f
    private var mousePawX = 394.5f
    private var mousePawY = 234f
    private var keyAnimator: ValueAnimator? = null
    private var mouseAnimator: ValueAnimator? = null

    fun setKeyboardColor(c:Int){keyboardColor=c;invalidate()}
    fun setMouseColor(c:Int){mouseColor=c;invalidate()}
    fun setMousepadColor(c:Int){padColor=c;padPaint.color=c;invalidate()}
    fun setMouseStyle(style:Int){mouseStyle=style.coerceIn(0,2);invalidate()}
    fun setMouseSensitivity(value:Float){mouseSensitivity=value.coerceIn(0.35f,2.5f)}
    fun setMouseSpeed(value:Float){mouseSpeed=value.coerceIn(0.5f,2.5f)}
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
        val targetY=target.second-2f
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
                    rightReachX=targetX+(394.5f-targetX)*t
                    rightReachY=targetY+(234f-targetY)*t
                } else {
                    rightReachX=startX+(targetX-startX)*t
                    rightReachY=startY+(targetY-startY)*t
                }
                keyProgress=p
                invalidate()
            }
            addListener(object:AnimatorListenerAdapter(){
                override fun onAnimationEnd(animation:Animator) {
                    rightReachX=394.5f
                    rightReachY=234f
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
        mouseProgress=0f
        mouseAnimator=ValueAnimator.ofFloat(0f,1f,0f).apply {
            duration=250
            interpolator=AccelerateDecelerateInterpolator()
            addUpdateListener { animator ->
                val p=animator.animatedValue as Float
                val returning=animator.currentPlayTime>=animator.duration/2
                val t=if(returning)(1f-p).coerceIn(0f,1f) else p.coerceIn(0f,1f)
                if(returning){
                    mousePawX=130f+(394.5f-130f)*t
                    mousePawY=239f+(234f-239f)*t
                }else{
                    mousePawX=394.5f+(130f-394.5f)*t
                    mousePawY=234f+(239f-234f)*t
                }
                mouseProgress=p
                invalidate()
            }
            addListener(object:AnimatorListenerAdapter(){
                override fun onAnimationEnd(animation:Animator){
                    mousePawX=394.5f;mousePawY=234f;mouseProgress=0f;invalidate()
                }
            })
            start()
        }
    }
    /** Usa deslocamento real do ponteiro, sem throttle artificial de 90 ms. */
    fun globalMouseMove(x:Float,y:Float){
        if(lastMouseX.isNaN()){lastMouseX=x;lastMouseY=y;return}
        val dx=x-lastMouseX; val dy=y-lastMouseY
        lastMouseX=x;lastMouseY=y
        if(abs(dx)+abs(dy)<0.35f)return
        mouseOffsetX=(mouseOffsetX + dx*0.12f*mouseSensitivity*mouseSpeed).coerceIn(-94f,94f)
        mouseOffsetY=(mouseOffsetY + dy*0.12f*mouseSensitivity*mouseSpeed).coerceIn(-50f,50f)
        mouseLean=(mouseLean + dx*0.075f*mouseSensitivity).coerceIn(-32f,32f)
        mouseTurn=(dx*0.25f*mouseSensitivity).coerceIn(-8f,8f)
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
        c.rotate(-18f+mouseLean*.12f+mouseTurn,136f,244f)
        val body=RectF(82f,207f,190f,282f)
        c.drawOval(RectF(body).apply{offset(0f,4f)},Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.argb(65,0,0,0)})
        val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=if(mouseStyle==1)Color.rgb(238,238,241) else mouseColor}
        c.drawOval(body,fill)
        val mp=Path().apply{addOval(body,Path.Direction.CW)}
        drawTexture(c,"mouse",mp)
        c.drawOval(body,outline)
        c.drawLine(136f,208f,136f,234f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(115,115,120);strokeWidth=1.5f})
        c.drawRoundRect(RectF(130f,218f,142f,234f),4f,4f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(145,145,150)})
        if(mouseProgress>0f)c.drawOval(RectF(119f,239f,153f,265f),softPink)
        c.restore()
    }
    private data class KeyCap(val label:String,val code:Int,val units:Float=1f)
    private fun keyboardPoint(u:Float,v:Float):PointF {
        // Teclado ampliado, com a perspectiva compartilhada pelas teclas e pela animação.
        // Perspectiva diagonal do teclado do desenho original.
        val topX=246f+(599f-246f)*u; val topY=221f+(285f-221f)*u
        val bottomX=245f+(559f-245f)*u; val bottomY=286f+(350f-286f)*u
        return PointF(topX+(bottomX-topX)*v,topY+(bottomY-topY)*v)
    }
    private fun drawCap(c:Canvas,u:Float,v:Float,w:Float,h:Float,label:String,code:Int){
        val insetU=0.012f; val insetV=0.018f
        val a=keyboardPoint(u+insetU,v+insetV); val b=keyboardPoint(u+w-insetU,v+insetV)
        val d=keyboardPoint(u+insetU,v+h-insetV); val e=keyboardPoint(u+w-insetU,v+h-insetV)
        val down=1.2f
        val side=Path().apply{moveTo(d.x,d.y);lineTo(e.x,e.y);lineTo(e.x+0.3f,e.y+down);lineTo(d.x+0.3f,d.y+down);close()}
        c.drawPath(side,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(110,110,115)})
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
        val body=Paint(Paint.ANTI_ALIAS_FLAG).apply{shader=LinearGradient(235f,212f,380f,354f,Color.rgb(248,248,249),Color.rgb(190,190,194),Shader.TileMode.CLAMP)}
        polygon(c,body,235f,212f,535f,242f,520f,354f,215f,300f)
        val kbPath=Path().apply{moveTo(235f,212f);lineTo(535f,242f);lineTo(520f,354f);lineTo(215f,300f);close()}
        drawTexture(c,"keyboard",kbPath)
        c.drawPath(kbPath,Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE;strokeWidth=7f;color=Color.rgb(55,55,60)})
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
        // Ombro e destino usam coordenadas da cena 612x354; onDraw aplica
        // uma única escala/centralização, então a pata acompanha qualquer tamanho.
        val endX=mousePawX + mouseOffsetX*0.25f
        val endY=mousePawY + mouseOffsetY*0.20f
        val shoulderX=202f
        val shoulderY=171f
        path(c,white){
            moveTo(shoulderX,shoulderY)
            cubicTo(178f,183f,150f,207f,endX-17f,endY-8f)
            cubicTo(endX-28f,endY+8f,endX-13f,endY+25f,endX+12f,endY+17f)
            cubicTo(168f,252f,188f,218f,222f,204f)
            close()
        }
        path(c,outline){
            moveTo(shoulderX,shoulderY)
            cubicTo(178f,183f,150f,207f,endX-17f,endY-8f)
            cubicTo(endX-28f,endY+8f,endX-13f,endY+25f,endX+12f,endY+17f)
            cubicTo(168f,252f,188f,218f,222f,204f)
        }
        c.drawOval(RectF(endX-18f,endY-9f,endX+18f,endY+17f),softPink)
        c.drawOval(RectF(endX-16f,endY-7f,endX+16f,endY+15f),white)
        c.drawOval(RectF(endX-8f,endY+2f,endX+8f,endY+11f),pink)
        c.drawCircle(endX-12f,endY-5f,4f,pink)
        c.drawCircle(endX-4f,endY-9f,4f,pink)
        c.drawCircle(endX+5f,endY-9f,4f,pink)
        c.drawCircle(endX+13f,endY-4f,4f,pink)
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
    private val sceneSprite:Bitmap by lazy { BitmapFactory.decodeResource(resources,R.drawable.bombi_scene) }
    private val leftPawSprite:Bitmap by lazy { BitmapFactory.decodeResource(resources,R.drawable.bombi_paw_left) }
    // O decode do WebP pode falhar em alguns aparelhos; use o desenho vetorial como fallback.
    private val rightPawSprite:Bitmap? by lazy {
        runCatching { BitmapFactory.decodeResource(resources,R.drawable.bombi_paw_right) }.getOrNull()
    }
    private val raisedPawSprite:Bitmap by lazy { BitmapFactory.decodeResource(resources,R.drawable.bombi_paw_up) }
    private val mouseSprite:Bitmap by lazy { BitmapFactory.decodeResource(resources,R.drawable.bombi_mouse) }
    private val smokeSprite:Bitmap by lazy { BitmapFactory.decodeResource(resources,R.drawable.bombi_smoke) }
    private val spritePaint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private fun drawRaisedPaw(c:Canvas,targetX:Float,targetY:Float,alpha:Int=255) {
        c.save()
        c.translate(targetX-419f,targetY-175f)
        val p=Paint(spritePaint).apply{this.alpha=alpha}
        c.drawBitmap(raisedPawSprite,null,RectF(0f,0f,612f,354f),p)
        c.restore()
    }

    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas)
        canvas.save()
        // Mantém a mesma proporção da cena e aplica a mesma transformação
        // a sprites, ombro, pata e destino da animação em qualquer tamanho.
        val sceneScale = min(width/612f, height/354f)
        val sceneLeft = (width - 612f*sceneScale)/2f
        val sceneTop = (height - 354f*sceneScale)/2f
        canvas.translate(sceneLeft, sceneTop)
        canvas.scale(sceneScale, sceneScale)
        when(backgroundStyle) {
            1 -> canvas.drawColor(Color.rgb(255,226,234))
            2 -> canvas.drawColor(Color.rgb(220,235,255))
            3 -> canvas.drawColor(Color.rgb(220,247,235))
            4 -> canvas.drawColor(Color.rgb(31,27,43))
            else -> Unit
        }
        // Cena original do ZIP: gato, mesa, teclado e mousepad sem redesenho vetorial.
        canvas.drawBitmap(sceneSprite,null,RectF(0f,0f,612f,354f),spritePaint)
        // Tint overlays stay clipped to the real mousepad and keyboard silhouettes.
        val padPath=Path().apply{moveTo(0f,187f);lineTo(272f,187f);lineTo(272f,318f);lineTo(0f,332f);close()}
        canvas.save()
        canvas.clipPath(padPath)
        if(padColor!=Color.WHITE) canvas.drawRect(0f,180f,280f,340f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=padColor;alpha=70})
        canvas.restore()
        val keyboardPath=Path().apply{moveTo(246f,221f);lineTo(599f,285f);lineTo(559f,350f);lineTo(245f,286f);close()}
        canvas.save()
        canvas.clipPath(keyboardPath)
        if(keyboardColor!=Color.WHITE) canvas.drawRect(230f,210f,610f,355f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=keyboardColor;alpha=70})
        if(rgbEnabled){
            val rgb=Paint(Paint.ANTI_ALIAS_FLAG).apply{
                shader=LinearGradient(245f,230f,590f,315f,intArrayOf(Color.RED,Color.YELLOW,Color.GREEN,Color.CYAN,Color.BLUE,Color.MAGENTA),null,Shader.TileMode.CLAMP)
                alpha=105
            }
            canvas.drawRect(230f,210f,610f,355f,rgb)
        }
        canvas.restore()
        drawFaceAccessories(canvas)
        // Mouse gamer fornecido, sobre o mousepad da própria cena.
        val mx=(80f+mouseOffsetX*0.80f).coerceIn(5f,165f)
        val my=(210f+mouseOffsetY*0.60f).coerceIn(195f,245f)
        val styleScale=when(mouseStyle){1->0.92f;2->1.08f;else->1f}
        val mouseScale=styleScale*(if(mouseProgress>0f)0.94f else 1f)
        val mousePaint=Paint(spritePaint).apply{
            if(mouseColor!=Color.WHITE) colorFilter=PorterDuffColorFilter(mouseColor,PorterDuff.Mode.MULTIPLY)
        }
        canvas.drawBitmap(mouseSprite,null,RectF(mx,my,mx+101f*mouseScale,my+58f*mouseScale),mousePaint)
        // A cena base já contém a pata esquerda em repouso. Não redesenhe
        // leftPawSprite por cima: isso criava uma segunda pata estática.
        // Durante a digitação, substitua a pata direita de repouso por um braço
        // vetorial ancorado no ombro; ele usa o mesmo canvas escalado da cena.
        if(keyProgress>0.02f) {
            drawRightArm(canvas)
            val target=keyCenter(pressedKey)
            canvas.drawCircle(target.first,target.second,5f+3f*keyProgress,
                Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.argb((70*keyProgress).toInt(),255,255,255)})
        } else {
            rightPawSprite?.let { canvas.drawBitmap(it,null,RectF(0f,0f,612f,354f),spritePaint) } ?: drawRightArm(canvas)
        }
        // No clique do mouse, a pata esquerda animada substitui a camada de repouso.
        if(mouseProgress>0.02f) drawLeftArm(canvas)
        if(keyProgress>0.05f) {
            val effect=Paint(spritePaint).apply { alpha=(keyProgress*105f).toInt().coerceIn(0,105) }
            canvas.drawBitmap(smokeSprite,null,RectF(0f,0f,612f,354f),effect)
        }
        canvas.restore()
    }
}
