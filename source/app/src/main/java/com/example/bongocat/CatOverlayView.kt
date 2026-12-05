package com.example.bongocat

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.view.KeyEvent
import android.view.View
import android.animation.ValueAnimator
import android.view.animation.OvershootInterpolator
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
    private var rightReachY = 235f
    private var keyAnimator: ValueAnimator? = null
    private var mouseAnimator: ValueAnimator? = null

    fun setKeyboardColor(c:Int){keyboardColor=c;invalidate()}
    fun setMouseColor(c:Int){mouseColor=c;invalidate()}
    fun setMousepadColor(c:Int){padColor=c;padPaint.color=c;invalidate()}
    fun setMouseStyle(style:Int){mouseStyle=style.coerceIn(0,2);invalidate()}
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
        rightReachX=target.first; rightReachY=target.second-12f
        keyAnimator?.cancel()
        keyAnimator=ValueAnimator.ofFloat(0f,1f,0.18f,1f,0f).apply {
            duration=210; interpolator=OvershootInterpolator(1.15f)
            addUpdateListener { keyProgress=it.animatedValue as Float; invalidate() }
            start()
        }
    }
    fun mouseClick() {
        mouseAnimator?.cancel()
        mouseAnimator=ValueAnimator.ofFloat(0f,1f,0f).apply {
            duration=145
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
        mouseOffsetX=(mouseOffsetX + dx*0.035f).coerceIn(-24f,24f)
        mouseOffsetY=(mouseOffsetY + dy*0.035f).coerceIn(-13f,13f)
        mouseLean=(mouseLean + dx*0.02f).coerceIn(-18f,18f)
        val targetTurn=(-dx*0.75f).coerceIn(-32f,32f)
        mouseTurnAnimator?.cancel()
        mouseTurnAnimator=ValueAnimator.ofFloat(mouseTurn,targetTurn).apply {
            duration=95
            addUpdateListener { mouseTurn=it.animatedValue as Float; invalidate() }
            start()
        }
        invalidate()
    }
    fun bounce(){keyTap(KeyEvent.KEYCODE_SPACE);mouseClick()}

    private fun keyCenter(code:Int):Pair<Float,Float>{
        val row1 = intArrayOf(KeyEvent.KEYCODE_Q,KeyEvent.KEYCODE_W,KeyEvent.KEYCODE_E,KeyEvent.KEYCODE_R,KeyEvent.KEYCODE_T,KeyEvent.KEYCODE_Y,KeyEvent.KEYCODE_U,KeyEvent.KEYCODE_I,KeyEvent.KEYCODE_O,KeyEvent.KEYCODE_P)
        val row2 = intArrayOf(KeyEvent.KEYCODE_A,KeyEvent.KEYCODE_S,KeyEvent.KEYCODE_D,KeyEvent.KEYCODE_F,KeyEvent.KEYCODE_G,KeyEvent.KEYCODE_H,KeyEvent.KEYCODE_J,KeyEvent.KEYCODE_K,KeyEvent.KEYCODE_L)
        val row3 = intArrayOf(KeyEvent.KEYCODE_Z,KeyEvent.KEYCODE_X,KeyEvent.KEYCODE_C,KeyEvent.KEYCODE_V,KeyEvent.KEYCODE_B,KeyEvent.KEYCODE_N,KeyEvent.KEYCODE_M)
        row1.indexOf(code).takeIf{it>=0}?.let{return (369f+it*22f) to (562f-(257f-it*2.7f))}
        row2.indexOf(code).takeIf{it>=0}?.let{return (371f+it*22f) to (562f-(281f-it*2.7f))}
        row3.indexOf(code).takeIf{it>=0}?.let{return (383f+it*22f) to (562f-(305f-it*2.7f))}
        val extras=mapOf<Int, Pair<Float,Float>>(
            KeyEvent.KEYCODE_ESCAPE to (340f to 226f), KeyEvent.KEYCODE_TAB to (345f to 257f),
            KeyEvent.KEYCODE_CAPS_LOCK to (347f to 281f), KeyEvent.KEYCODE_SHIFT_LEFT to (350f to 305f),
            KeyEvent.KEYCODE_SHIFT_RIGHT to (560f to 305f), KeyEvent.KEYCODE_ENTER to (570f to 281f),
            KeyEvent.KEYCODE_DEL to (570f to 257f), KeyEvent.KEYCODE_SPACE to (470f to 330f),
            KeyEvent.KEYCODE_CTRL_LEFT to (365f to 330f), KeyEvent.KEYCODE_ALT_LEFT to (395f to 330f),
            KeyEvent.KEYCODE_ALT_RIGHT to (535f to 330f), KeyEvent.KEYCODE_CTRL_RIGHT to (565f to 330f),
            KeyEvent.KEYCODE_META_LEFT to (420f to 330f), KeyEvent.KEYCODE_DPAD_LEFT to (535f to 330f),
            KeyEvent.KEYCODE_DPAD_DOWN to (555f to 330f), KeyEvent.KEYCODE_DPAD_UP to (555f to 310f),
            KeyEvent.KEYCODE_DPAD_RIGHT to (575f to 330f),
            KeyEvent.KEYCODE_COMMA to (537f to 305f), KeyEvent.KEYCODE_PERIOD to (559f to 305f),
            KeyEvent.KEYCODE_SLASH to (581f to 305f), KeyEvent.KEYCODE_SEMICOLON to (570f to 281f),
            KeyEvent.KEYCODE_APOSTROPHE to (590f to 281f), KeyEvent.KEYCODE_MINUS to (570f to 232f),
            KeyEvent.KEYCODE_EQUALS to (590f to 232f), KeyEvent.KEYCODE_LEFT_BRACKET to (570f to 257f),
            KeyEvent.KEYCODE_RIGHT_BRACKET to (590f to 257f), KeyEvent.KEYCODE_BACKSLASH to (610f to 257f),
            KeyEvent.KEYCODE_GRAVE to (350f to 232f),
            KeyEvent.KEYCODE_1 to (362f to 232f), KeyEvent.KEYCODE_2 to (384f to 232f),
            KeyEvent.KEYCODE_3 to (406f to 232f), KeyEvent.KEYCODE_4 to (428f to 232f),
            KeyEvent.KEYCODE_5 to (450f to 232f), KeyEvent.KEYCODE_6 to (472f to 232f),
            KeyEvent.KEYCODE_7 to (494f to 232f), KeyEvent.KEYCODE_8 to (516f to 232f),
            KeyEvent.KEYCODE_9 to (538f to 232f), KeyEvent.KEYCODE_0 to (560f to 232f),
            KeyEvent.KEYCODE_F1 to (350f to 211f), KeyEvent.KEYCODE_F2 to (372f to 211f),
            KeyEvent.KEYCODE_F3 to (394f to 211f), KeyEvent.KEYCODE_F4 to (416f to 211f),
            KeyEvent.KEYCODE_F5 to (438f to 211f), KeyEvent.KEYCODE_F6 to (460f to 211f),
            KeyEvent.KEYCODE_F7 to (482f to 211f), KeyEvent.KEYCODE_F8 to (504f to 211f),
            KeyEvent.KEYCODE_F9 to (526f to 211f), KeyEvent.KEYCODE_F10 to (548f to 211f),
            KeyEvent.KEYCODE_F11 to (570f to 211f), KeyEvent.KEYCODE_F12 to (592f to 211f),
            KeyEvent.KEYCODE_MOVE_HOME to (535f to 310f), KeyEvent.KEYCODE_MOVE_END to (575f to 310f),
            KeyEvent.KEYCODE_PAGE_UP to (535f to 290f), KeyEvent.KEYCODE_PAGE_DOWN to (575f to 290f),
            KeyEvent.KEYCODE_INSERT to (555f to 290f), KeyEvent.KEYCODE_FORWARD_DEL to (590f to 290f),
            KeyEvent.KEYCODE_NUMPAD_0 to (480f to 330f), KeyEvent.KEYCODE_NUMPAD_1 to (540f to 330f),
            KeyEvent.KEYCODE_NUMPAD_2 to (560f to 330f), KeyEvent.KEYCODE_NUMPAD_3 to (580f to 330f),
            KeyEvent.KEYCODE_NUMPAD_4 to (540f to 310f), KeyEvent.KEYCODE_NUMPAD_5 to (560f to 310f),
            KeyEvent.KEYCODE_NUMPAD_6 to (580f to 310f), KeyEvent.KEYCODE_NUMPAD_7 to (540f to 290f),
            KeyEvent.KEYCODE_NUMPAD_8 to (560f to 290f), KeyEvent.KEYCODE_NUMPAD_9 to (580f to 290f),
            KeyEvent.KEYCODE_NUMPAD_ENTER to (600f to 310f), KeyEvent.KEYCODE_NUMPAD_DOT to (600f to 330f)
        )
        val point=extras[code] ?: (470f to 255f)
        return point.first to (562f-point.second)
    }
    private fun path(c:Canvas,p:Paint,build:Path.()->Unit){c.drawPath(Path().apply(build),p)}
    private fun polygon(c:Canvas,p:Paint,vararg xy:Float){val q=Path();q.moveTo(xy[0],xy[1]);var i=2;while(i<xy.size){q.lineTo(xy[i],xy[i+1]);i+=2};q.close();c.drawPath(q,p)}
    private fun drawMouse(c:Canvas){
        c.save(); c.translate(mouseOffsetX,mouseOffsetY); c.rotate(-22f+mouseLean*.22f+mouseTurn,130f,273f)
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
            val v=(rows.lastIndex-rowIndex)*0.195f+0.035f;val h=0.17f
            row.forEach{key->val w=key.units/total;drawCap(c,cursor,v,w,h,key.label,key.code);cursor+=w}
        }
        // Indicadores laterais, parafuso e cabo USB-C do teclado.
        c.drawCircle(342f,224f,2.2f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(180,185,198)})
        c.drawCircle(613f,292f,2.2f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(180,185,198)})
        if(rgbEnabled){val strip=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=rgbColor(170f);strokeWidth=3f;strokeCap=Paint.Cap.ROUND};c.drawLine(360f,348f,622f,301f,strip)}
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
        val x=470f+(rightReachX-470f)*keyProgress*.9f
        val y=215f+(rightReachY-215f)*keyProgress*.9f
        // Braço sai de trás da borda da mesa e alcança a tecla pressionada.
        path(c,white){moveTo(500f,164f);cubicTo(520f,182f,535f,205f,x+20f,y-22f);cubicTo(x+36f,y-8f,x+28f,y+18f,x+8f,y+20f);cubicTo(x-15f,y+20f,x-25f,y+2f,x-17f,y-15f);cubicTo(430f,218f,438f,181f,454f,166f);close()}
        path(c,outline){moveTo(500f,164f);cubicTo(520f,182f,535f,205f,x+20f,y-22f);cubicTo(x+36f,y-8f,x+28f,y+18f,x+8f,y+20f);cubicTo(x-15f,y+20f,x-25f,y+2f,x-17f,y-15f);cubicTo(430f,218f,438f,181f,454f,166f)}
        c.drawOval(RectF(x-12f,y-5f,x+13f,y+17f),softPink)
        c.drawOval(RectF(x-9f,y-2f,x+10f,y+14f),pink)
        c.drawCircle(x-12f,y-11f,4.5f,pink);c.drawCircle(x-2f,y-15f,4.5f,pink);c.drawCircle(x+9f,y-12f,4.5f,pink)
    }
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas);canvas.save();canvas.scale(width/640f,height/360f)
        // Cabeça grande atrás da mesa, com orelhas assimétricas e rosto ampliado.
        path(canvas,white){moveTo(143f,185f);cubicTo(151f,117f,202f,66f,277f,49f);lineTo(306f,19f);cubicTo(316f,4f,330f,7f,338f,27f);lineTo(352f,55f);cubicTo(424f,63f,480f,88f,520f,129f);lineTo(548f,102f);cubicTo(562f,88f,572f,99f,568f,122f);lineTo(559f,179f);cubicTo(570f,199f,573f,216f,566f,230f);lineTo(143f,185f);close()}
        path(canvas,outline){moveTo(143f,185f);cubicTo(151f,117f,202f,66f,277f,49f);lineTo(306f,19f);cubicTo(316f,4f,330f,7f,338f,27f);lineTo(352f,55f);cubicTo(424f,63f,480f,88f,520f,129f);lineTo(548f,102f);cubicTo(562f,88f,572f,99f,568f,122f);lineTo(559f,179f);cubicTo(570f,199f,573f,216f,566f,230f)}
        // Interior rosado das orelhas, com brilho suave e volume discreto.
        path(canvas,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(255,205,215)}){moveTo(307f,48f);lineTo(316f,20f);cubicTo(321f,13f,327f,19f,333f,43f);cubicTo(325f,40f,316f,42f,307f,48f);close()}
        path(canvas,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(255,205,215)}){moveTo(535f,132f);lineTo(555f,105f);cubicTo(563f,99f,565f,111f,557f,145f);cubicTo(550f,138f,543f,134f,535f,132f);close()}
        // Face minimalista da referência: olhos redondos e focinho em W.
        canvas.drawCircle(258f,132f,10f,black);canvas.drawCircle(405f,150f,10f,black)
        path(canvas,outline){moveTo(292f,144f);cubicTo(300f,164f,315f,165f,324f,149f);cubicTo(333f,168f,348f,168f,357f,151f)}
        // Bochechas suaves e pequenos fios de pelo nas laterais do rosto.
        val blush=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.argb(42,244,137,157)}
        canvas.drawOval(RectF(218f,151f,251f,165f),blush);canvas.drawOval(RectF(418f,168f,451f,182f),blush)
        val fur=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(215,215,221);strokeWidth=1.4f;strokeCap=Paint.Cap.ROUND}
        canvas.drawLine(178f,150f,169f,155f,fur);canvas.drawLine(181f,157f,171f,164f,fur)
        canvas.drawLine(500f,168f,510f,173f,fur);canvas.drawLine(498f,176f,508f,183f,fur)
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
