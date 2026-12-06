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
import android.view.animation.LinearInterpolator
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
    // Estado real do botão: não depende de movimento nem do timeout de clique sintético.
    private var mouseButtonHeld = false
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
        // Nesta etapa o Bombi permanece apenas com a arte original.
        white.color=Color.WHITE
        pink.color=Color.rgb(244,137,157)
        softPink.color=Color.rgb(255,218,226)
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

    /** UP permanece visível até o evento real de pressionar. */
    private val heldKeys = linkedSetOf<Int>()
    fun keyDown(keyCode:Int) {
        heldKeys.add(keyCode); pressedKey=keyCode
        val target=keyCenter(keyCode); rightReachX=target.first; rightReachY=target.second-2f
        keyProgress=1f; invalidate()
    }
    fun keyUp(keyCode:Int) {
        heldKeys.remove(keyCode)
        if(heldKeys.isEmpty()) { pressedKey=-1; rightReachX=394.5f; rightReachY=234f; keyProgress=0f }
        else { pressedKey=heldKeys.last(); val target=keyCenter(pressedKey); rightReachX=target.first; rightReachY=target.second-2f; keyProgress=1f }
        invalidate()
    }
    fun keyTap(keyCode:Int = KeyEvent.KEYCODE_A) { keyDown(keyCode); postDelayed({ keyUp(keyCode) },115L) }
    fun mouseDown() {
        mouseButtonHeld=true
        mouseProgress=1f
        invalidate()
    }
    fun mouseUp() {
        mouseButtonHeld=false
        mouseProgress=0f
        invalidate()
    }
    fun mouseClick() {
        // Clique de acessibilidade é apenas um pulso. Se o botão físico estiver
        // pressionado, nunca deixa o pulso sintético soltar a pata antes do ACTION_UP.
        if(mouseButtonHeld) return
        mouseProgress=1f
        invalidate()
        postDelayed({
            if(!mouseButtonHeld) {
                mouseProgress=0f
                invalidate()
            }
        },105L)
    }
    /** Usa deslocamento real do ponteiro, sem throttle artificial de 90 ms. */
    fun globalMouseMove(x:Float,y:Float){
        if(lastMouseX.isNaN()){lastMouseX=x;lastMouseY=y;return}
        val dx=x-lastMouseX; val dy=y-lastMouseY
        lastMouseX=x;lastMouseY=y
        if(abs(dx)+abs(dy)<0.35f)return
        // Resposta imediata ao movimento: sem espera/polling artificial.
        // O sprite do braço usa os mesmos offsets do mouse, inclusive durante o botão pressionado.
        mouseOffsetX=(mouseOffsetX + dx*0.045f*mouseSensitivity*mouseSpeed).coerceIn(-22f,22f)
        mouseOffsetY=(mouseOffsetY + dy*0.045f*mouseSensitivity*mouseSpeed).coerceIn(-13f,13f)
        mouseLean=(dx*0.035f*mouseSensitivity).coerceIn(-5f,5f)
        val targetTurn=(dx*0.10f*mouseSensitivity).coerceIn(-7f,7f)
        mouseTurnAnimator?.cancel()
        mouseTurnAnimator=ValueAnimator.ofFloat(mouseTurn,targetTurn).apply{
            duration=65L
            interpolator=LinearInterpolator()
            addUpdateListener{mouseTurn=it.animatedValue as Float;invalidate()}
            start()
        }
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
        c.restore()
    }
    private data class KeyCap(val label:String,val code:Int,val units:Float=1f)
    private fun keyboardPoint(u:Float,v:Float):PointF {
        // Coordenadas medidas sobre o teclado que já existe em bombi_scene.webp.
        // A borda de trás vai aproximadamente de (285,220) a (600,275);
        // a borda da frente vai de (248,300) a (560,352).
        val topX=285f+(600f-285f)*u
        val topY=220f+(275f-220f)*u
        val bottomX=248f+(560f-248f)*u
        val bottomY=300f+(352f-300f)*u
        return PointF(
            topX+(bottomX-topX)*v,
            topY+(bottomY-topY)*v
        )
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
    private fun drawBackground(c:Canvas) {
        val color=when(backgroundStyle){1->Color.rgb(255,231,237);2->Color.rgb(225,239,255);3->Color.rgb(231,248,235);4->Color.rgb(37,31,48);else->Color.TRANSPARENT}
        if(backgroundStyle!=0)c.drawRoundRect(RectF(4f,4f,636f,356f),26f,26f,Paint(Paint.ANTI_ALIAS_FLAG).apply{this.color=color})
    }
    private fun drawFaceAccessories(c:Canvas) { /* acessórios temporariamente removidos */ }
    private val sceneSprite:Bitmap by lazy { BitmapFactory.decodeResource(resources,R.drawable.bombi_scene) }
    // Sprites originais do Bongo Cat: overlays transparentes em tela inteira.
    private val pawUpSprite:Bitmap by lazy { BitmapFactory.decodeResource(resources,R.drawable.bombi_paw_up) }
    private val pawKeyboardDownSprite:Bitmap by lazy { BitmapFactory.decodeResource(resources,R.drawable.bombi_paw_right) }
    private val mouseSprite:Bitmap by lazy { BitmapFactory.decodeResource(resources,R.drawable.bombi_mouse) }
    private val spritePaint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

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
        // O teclado tem UP em repouso e DOWN somente enquanto uma tecla está segurada.
        // O mouse NÃO tem pose UP: sua pata DOWN original fica sempre encostada nele.
        val mx=(80f+mouseOffsetX*0.80f).coerceIn(5f,165f)
        val my=(210f+mouseOffsetY*0.60f).coerceIn(195f,245f)
        val styleScale=when(mouseStyle){1->0.92f;2->1.08f;else->1f}
        val mouseScale=styleScale*(if(mouseButtonHeld)0.94f else 1f)
        val mousePaint=Paint(spritePaint).apply{
            if(mouseColor!=Color.WHITE) colorFilter=PorterDuffColorFilter(mouseColor,PorterDuff.Mode.MULTIPLY)
        }
        // O teclado usa uma única pose por vez: UP solta ou DOWN pressionada.
        if(keyProgress>0.5f) {
            canvas.drawBitmap(pawKeyboardDownSprite,null,RectF(0f,0f,612f,354f),spritePaint)
        } else {
            canvas.drawBitmap(pawUpSprite,null,RectF(0f,0f,612f,354f),spritePaint)
        }
        // O braço do mouse é calculado separadamente pela curva Bézier de kuvster.
        drawOriginalMouseArm(canvas, mousePaint, mouseScale)
        canvas.restore()
    }

    /**
     * Port fiel da geometria drawArm/get_xy de Barkuto/bongocat (kuvster.js).
     * O ombro fica fixo; a ponta da pata e o mouse variam com a posição relativa
     * do ponteiro. Nenhum sprite do teclado participa desta renderização.
     */
    private fun drawOriginalMouseArm(c:Canvas, mousePaint:Paint, mouseScale:Float) {
        val fx=((mouseOffsetX+22f)/44f).coerceIn(0f,1f)
        val fy=((mouseOffsetY+13f)/26f).coerceIn(0f,1f)
        val x=-97f*fx+44f*fy+184f
        val y=-76f*fx-40f*fy+324f
        fun dist(x1:Float,y1:Float,x2:Float,y2:Float):Float =
            kotlin.math.hypot((x1-x2).toDouble(),(y1-y2).toDouble()).toFloat()
        fun bezier(t:Float, points:List<PointF>):PointF {
            val n=points.size-1
            var bx=1f
            var outX=0f
            var outY=0f
            for(i in 0..n) {
                if(i==0) bx=1f else bx=bx*(n-i+1).toFloat()/i.toFloat()
                val weight=bx*Math.pow(t.toDouble(),i.toDouble()).toFloat()*
                    Math.pow((1f-t).toDouble(),(n-i).toDouble()).toFloat()
                outX+=points[i].x*weight
                outY+=points[i].y*weight
            }
            return PointF(outX,outY)
        }
        val points=ArrayList<PointF>(19)
        points.add(PointF(211f,159f))
        var d=dist(211f,159f,x,y)
        val cl0=211f-0.7237f*d/2f
        val cl1=159f+0.69f*d/2f
        val first=listOf(PointF(211f,159f),PointF(cl0,cl1),PointF(x,y))
        for(i in 1 until 6) points.add(bezier(i/6f,first))
        points.add(PointF(x,y))
        var vx=y-cl1
        var vy=cl0-x
        var len=dist(0f,0f,vx,vy).coerceAtLeast(0.001f)
        val ax=x+vx/len*60f
        val ay=y+vy/len*60f
        val rightX=258f
        val rightY=228f
        d=dist(rightX,rightY,ax,ay)
        val cr0=rightX-0.6f*d/2f
        val cr1=rightY+0.8f*d/2f
        var sx=x-cl0
        var sy=y-cl1
        len=dist(0f,0f,sx,sy).coerceAtLeast(0.001f)
        sx*=20f/len; sy*=20f/len
        var s2x=ax-cr0
        var s2y=ay-cr1
        len=dist(0f,0f,s2x,s2y).coerceAtLeast(0.001f)
        s2x*=20f/len; s2y*=20f/len
        val second=listOf(PointF(x,y),PointF(x+sx,y+sy),PointF(ax+s2x,ay+s2y),PointF(ax,ay))
        for(i in 1 until 6) points.add(bezier(i/6f,second))
        points.add(PointF(ax,ay))
        val third=listOf(PointF(rightX,rightY),PointF(cr0,cr1),PointF(ax,ay))
        for(i in 5 downTo 1) points.add(bezier(i/6f,third))
        points.add(PointF(rightX,rightY))

        // A curva completa é reamostrada em 26 pontos, como no código de referência.
        val armCurve=ArrayList<PointF>(27)
        armCurve.add(PointF(points.first().x-38f,points.first().y-50f))
        for(i in 1 until 25) {
            val p=bezier(i/25f,points)
            armCurve.add(PointF(p.x-38f,p.y-50f))
        }
        val last=points.last()
        armCurve.add(PointF(last.x-38f,last.y-50f))

        val mposX=(ax+x)/2f-52f-15f-38f
        val mposY=(ay+y)/2f-34f+5f-50f
        val spriteW=mouseSprite.width*mouseScale
        val spriteH=mouseSprite.height*mouseScale
        c.drawBitmap(mouseSprite,null,
            RectF(mposX,mposY,mposX+spriteW,mposY+spriteH),mousePaint)

        // Silhueta branca do braço, com contorno preto contínuo e arredondado.
        val armPath=Path().apply {
            moveTo(armCurve[0].x,armCurve[0].y)
            for(i in 1..13) lineTo(armCurve[i].x,armCurve[i].y)
            for(i in 13 downTo 0) lineTo(armCurve[26-i].x,armCurve[26-i].y)
            close()
        }
        c.drawPath(armPath,Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color=Color.WHITE;style=Paint.Style.FILL
        })
        c.drawPath(armPath,Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color=Color.BLACK;style=Paint.Style.STROKE;strokeWidth=3.5f
            strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
        })
    }
}
