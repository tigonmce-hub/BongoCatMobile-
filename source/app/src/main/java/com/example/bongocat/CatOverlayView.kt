package com.example.bongocat

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.view.KeyEvent
import android.view.View
import android.os.Handler
import android.os.Looper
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
    private var smokeEnabled=false
    private var backgroundStyle=0
    private var rgbEnabled=false
    private var activeSkin="classic"
    private var selectedMverFace=0
    private var skinScale=1f
    private var skinYOffset=0f
    private var rgbPhase=0f
    private val textures=mutableMapOf<String,Bitmap>()
    private val textureGenerations=mutableMapOf<String,Int>()
    private val textureMainHandler=Handler(Looper.getMainLooper())
    private var rgbAnimator:ValueAnimator?=null
    private var pressedKey = -1
    private var keyProgress = 0f
    private var mouseProgress = 0f
    // Estado real do botão: não depende de movimento nem do timeout de clique sintético.
    private var mouseButtonHeld = false
    private var mousePressGeneration = 0
    private var mouseLean = 0f
    private var mouseTurn = 0f
    private var mouseOffsetX = 0f
    private var mouseOffsetY = 0f
    private var mouseTurnAnimator: ValueAnimator? = null
    private var lastMouseX = Float.NaN
    private var lastMouseY = Float.NaN
    private var mouseSensitivity = 1f
    private var mouseSpeed = 0.65f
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
    fun setMouseSpeed(value:Float){mouseSpeed=value.coerceIn(0.35f,1.35f)}
    fun setHatStyle(style:Int){hatStyle=style.coerceIn(0,3);invalidate()}
    fun setGlassesStyle(style:Int){glassesStyle=style.coerceIn(0,3);invalidate()}
    fun setSmokeEnabled(enabled:Boolean){smokeEnabled=enabled;invalidate()}
    fun resetMouseTracking(){lastMouseX=Float.NaN;lastMouseY=Float.NaN}
    fun setBackgroundStyle(style:Int){backgroundStyle=style.coerceIn(0,4);invalidate()}
    fun setRgbEnabled(enabled:Boolean){
        if(rgbEnabled==enabled) return
        rgbEnabled=enabled
        if(enabled && isAttachedToWindow) startRgbAnimator() else if(!enabled) stopRgbAnimator()
        invalidate()
    }
    fun setMverFace(face:Int){selectedMverFace=face.coerceIn(0,3);invalidate()}
    fun setSkin(skin:String){
        val requested=skin.lowercase()
        // Mantém apenas as skins disponíveis no seletor; opções removidas migram para Classic.
        activeSkin=when(requested) {
            "classic","mver","usagi","bongoreact" -> requested
            "dekim_cat" -> "bongoreact"
            else -> "classic"
        }
        invalidate()
    }
    fun setSkinScale(value:Float){skinScale=value.coerceIn(0.75f,1.30f);invalidate()}
    fun setSkinYOffset(value:Float){skinYOffset=value.coerceIn(-42f,42f);invalidate()}

    fun setTexture(kind:String,uri:Uri?){
        // A galeria pode entregar fotos enormes. Decodificar no thread da janela
        // bloqueava o desenho e podia deixar o mascote aparentemente congelado.
        val generation=(textureGenerations[kind]?:0)+1
        textureGenerations[kind]=generation
        textures.remove(kind)?.let { old -> if(!old.isRecycled) old.recycle() }
        if(uri==null){ invalidate(); return }
        Thread({
            val decoded=try {
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,bounds) }
                if(bounds.outWidth<=0 || bounds.outHeight<=0) null else {
                    var sample=1
                    val largest=maxOf(bounds.outWidth,bounds.outHeight)
                    while(largest/sample>2048) sample*=2
                    val options=BitmapFactory.Options().apply{
                        inSampleSize=sample
                        inPreferredConfig=Bitmap.Config.ARGB_8888
                    }
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it,null,options)
                    }
                }
            } catch(_:Exception){ null }
            textureMainHandler.post {
                if(textureGenerations[kind]!=generation) {
                    decoded?.takeUnless{it.isRecycled}?.recycle()
                } else {
                    if(decoded!=null && !decoded.isRecycled) textures[kind]=decoded
                    invalidate()
                }
            }
        },"BombiTextureDecode").start()
    }
    private fun drawTexture(c:Canvas,kind:String,shape:Path){
        val bmp=textures[kind]?:return
        c.save();c.clipPath(shape);val bounds=RectF();shape.computeBounds(bounds,true)
        c.drawBitmap(bmp,null,bounds,Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG));c.restore()
    }
    private fun backgroundStyleColor():Int? = when(backgroundStyle) {
        1 -> Color.rgb(255,226,234)
        2 -> Color.rgb(220,235,255)
        3 -> Color.rgb(220,247,235)
        4 -> Color.rgb(31,27,43)
        else -> null
    }
    private fun drawBackgroundColor(c:Canvas,preserveClassicHead:Boolean=false,preserveMverHead:Boolean=false) {
        val color=backgroundStyleColor() ?: return
        val target=RectF(0f,0f,612f,232f)
        c.save()
        if(preserveMverHead) {
            val sky=Path().apply {
                moveTo(0f,0f); lineTo(612f,0f); lineTo(612f,232f)
                lineTo(0f,153f); close()
            }
            val head=Path().apply {
                moveTo(0f,153f); lineTo(171f,108f)
                cubicTo(205f,82f,247f,62f,266f,53f)
                cubicTo(279f,37f,288f,19f,297f,20f)
                cubicTo(307f,21f,309f,45f,316f,54f)
                cubicTo(365f,67f,410f,88f,442f,107f)
                lineTo(475f,88f); cubicTo(490f,94f,485f,145f,473f,172f)
                lineTo(505f,232f); close()
            }
            sky.op(head,Path.Op.DIFFERENCE)
            c.clipPath(sky)
        } else if(preserveClassicHead) {
            val clip=Path().apply {
                moveTo(0f,0f); lineTo(612f,0f); lineTo(612f,232f)
                lineTo(263f,232f); lineTo(0f,185f); close()
            }
            val head=Path().apply {
                moveTo(70f,205f); lineTo(92f,95f); lineTo(190f,12f); lineTo(285f,0f)
                lineTo(405f,35f); lineTo(510f,105f); lineTo(558f,230f)
                lineTo(558f,245f); lineTo(70f,245f); close()
            }
            clip.op(head,Path.Op.DIFFERENCE)
            c.clipPath(clip)
        } else {
            c.clipRect(target)
        }
        c.drawRect(target,colorPaint(color))
        c.restore()
    }
    private fun colorPaint(color:Int)=Paint(Paint.ANTI_ALIAS_FLAG).apply{this.color=color}
    private fun drawBackgroundTexture(c:Canvas,preserveClassicHead:Boolean=false,preserveMverHead:Boolean=false) {
        val bmp=textures["background"]?:return
        if(bmp.isRecycled || bmp.width<=0 || bmp.height<=0) return
        // Fundo ocupa somente a área de cenário. A silhueta do mascote e a mesa
        // permanecem na frente; os sprites animados são desenhados depois.
        val target=RectF(0f,0f,612f,232f)
        val scale=maxOf(target.width()/bmp.width,target.height()/bmp.height)
        val w=bmp.width*scale
        val h=bmp.height*scale
        val dst=RectF(target.centerX()-w/2f,target.centerY()-h/2f,
            target.centerX()+w/2f,target.centerY()+h/2f)
        c.save()
        if(preserveMverHead) {
            // Mver: a foto só pode substituir o CÉU. O limite inferior acompanha
            // a linha inclinada da mesa; assim teclado, mousepad e mesa nunca
            // recebem a textura. Depois removemos a silhueta branca do gato.
            val sky=Path().apply {
                moveTo(0f,0f); lineTo(612f,0f); lineTo(612f,232f)
                lineTo(0f,153f); close()
            }
            val head=Path().apply {
                moveTo(0f,153f)
                lineTo(171f,108f)
                cubicTo(205f,82f,247f,62f,266f,53f)
                cubicTo(279f,37f,288f,19f,297f,20f)
                cubicTo(307f,21f,309f,45f,316f,54f)
                cubicTo(365f,67f,410f,88f,442f,107f)
                lineTo(475f,88f)
                cubicTo(490f,94f,485f,145f,473f,172f)
                lineTo(505f,240f)
                close()
            }
            sky.op(head,Path.Op.DIFFERENCE)
            c.clipPath(sky)
        } else if(preserveClassicHead) {
            // Classic: limitar o fundo à região acima da linha da mesa inclinada.
            // O retângulo antigo alcançava o topo do teclado e cobria parte dele.
            val clip=Path().apply {
                moveTo(0f,0f); lineTo(612f,0f); lineTo(612f,232f)
                lineTo(263f,232f); lineTo(0f,185f); close()
            }
            val head=Path().apply {
                moveTo(70f,205f); lineTo(92f,95f); lineTo(190f,12f); lineTo(285f,0f)
                lineTo(405f,35f); lineTo(510f,105f); lineTo(558f,230f)
                lineTo(558f,245f); lineTo(70f,245f); close()
            }
            clip.op(head,Path.Op.DIFFERENCE)
            c.clipPath(clip)
        } else {
            c.clipRect(target)
        }
        c.drawBitmap(bmp,null,dst,Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        c.restore()
    }
    private fun rgbColor(offset:Float=0f)=Color.HSVToColor(floatArrayOf((rgbPhase+offset)%360f,0.88f,1f))
    private fun startRgbAnimator(){
        if(!rgbEnabled || rgbAnimator!=null || !ValueAnimator.areAnimatorsEnabled()) return
        rgbAnimator=ValueAnimator.ofFloat(0f,360f).apply {
            duration=5200L
            repeatCount=ValueAnimator.INFINITE
            addUpdateListener {
                rgbPhase=it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }
    private fun stopRgbAnimator(){
        rgbAnimator?.cancel()
        rgbAnimator=null
    }
    override fun onAttachedToWindow(){
        super.onAttachedToWindow()
        sceneSprite; pawUpSprite; pawKeyboardDownSprite; mouseSprite
        startRgbAnimator()
    }
    override fun onDetachedFromWindow(){
        stopRgbAnimator()
        keyAnimator?.cancel();mouseAnimator?.cancel();mouseTurnAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    /** UP permanece visível até o evento real de pressionar. */
    private val heldKeys = linkedSetOf<Int>()
    private val physicalHeldKeys = linkedSetOf<Int>()
    private val syntheticHeldKeys = linkedSetOf<Int>()
    private val keyTapGenerations = mutableMapOf<Int,Int>()
    private var ffMode = false
    private fun isFFKey(code:Int)=code==KeyEvent.KEYCODE_W || code==KeyEvent.KEYCODE_A || code==KeyEvent.KEYCODE_S || code==KeyEvent.KEYCODE_D || code==KeyEvent.KEYCODE_E || code==KeyEvent.KEYCODE_Q || code==KeyEvent.KEYCODE_SHIFT_LEFT || code==KeyEvent.KEYCODE_SHIFT_RIGHT

    private fun animateKeyProgress(target:Float) {
        keyAnimator?.cancel()
        if(!isAttachedToWindow) {
            keyProgress=target
            postInvalidateOnAnimation()
            return
        }
        keyAnimator=ValueAnimator.ofFloat(keyProgress,target).apply {
            duration=72L
            interpolator=AccelerateDecelerateInterpolator()
            addUpdateListener { keyProgress=it.animatedValue as Float; postInvalidateOnAnimation() }
            start()
        }
    }
    private fun refreshHeldKeyPose() {
        heldKeys.clear()
        heldKeys.addAll(physicalHeldKeys)
        heldKeys.addAll(syntheticHeldKeys)
        pressedKey=heldKeys.lastOrNull() ?: -1
        if(pressedKey==-1) {
            rightReachX=394.5f; rightReachY=234f
            animateKeyProgress(0f)
        } else {
            val target=keyCenter(pressedKey)
            rightReachX=target.first; rightReachY=target.second-2f
            animateKeyProgress(1f)
        }
    }
    fun setFFMode(enabled:Boolean) {
        ffMode=enabled
        physicalHeldKeys.clear()
        syntheticHeldKeys.clear()
        keyTapGenerations.clear()
        refreshHeldKeyPose()
    }
    fun keyDown(keyCode:Int) {
        if(ffMode && !isFFKey(keyCode)) return
        if(physicalHeldKeys.add(keyCode)) refreshHeldKeyPose()
    }
    fun keyUp(keyCode:Int) {
        if(ffMode && !isFFKey(keyCode)) return
        if(physicalHeldKeys.remove(keyCode)) refreshHeldKeyPose()
    }
    fun keyTap(keyCode:Int = KeyEvent.KEYCODE_A) {
        if(ffMode && !isFFKey(keyCode)) return
        val generation=(keyTapGenerations[keyCode]?:0)+1
        keyTapGenerations[keyCode]=generation
        syntheticHeldKeys.add(keyCode)
        refreshHeldKeyPose()
        postDelayed({
            if(keyTapGenerations[keyCode]==generation) {
                syntheticHeldKeys.remove(keyCode)
                refreshHeldKeyPose()
            }
        },115L)
    }
    fun mouseDown() {
        mousePressGeneration++
        mouseButtonHeld=true
        mouseAnimator?.cancel()
        mouseAnimator=ValueAnimator.ofFloat(mouseProgress,1f).apply {
            duration=70L; interpolator=AccelerateDecelerateInterpolator()
            addUpdateListener { mouseProgress=it.animatedValue as Float; postInvalidateOnAnimation() }
            start()
        }
    }
    fun mouseUp() {
        mousePressGeneration++
        mouseButtonHeld=false
        mouseAnimator?.cancel()
        mouseAnimator=ValueAnimator.ofFloat(mouseProgress,0f).apply {
            duration=90L; interpolator=AccelerateDecelerateInterpolator()
            addUpdateListener { mouseProgress=it.animatedValue as Float; postInvalidateOnAnimation() }
            start()
        }
    }
    fun mouseClick() {
        if(mouseButtonHeld) return
        mouseDown()
        val clickGeneration=mousePressGeneration
        // Solta o clique sintético apenas se nenhum evento físico mais recente
        // tiver assumido o botão. A condição antiga nunca era verdadeira porque
        // mouseDown() já havia marcado mouseButtonHeld=true.
        postDelayed({
            if(mousePressGeneration==clickGeneration) mouseUp()
        },105L)
    }
    /** Usa deslocamento real do ponteiro, sem throttle artificial de 90 ms. */
    fun globalMouseMove(x:Float,y:Float){
        if(lastMouseX.isNaN()){lastMouseX=x;lastMouseY=y;return}
        val dx=x-lastMouseX; val dy=y-lastMouseY
        lastMouseX=x;lastMouseY=y
        if(abs(dx)+abs(dy)<0.35f)return
        val targetX=(mouseOffsetX + dx*mouseSensitivity*mouseSpeed*0.55f).coerceIn(-60f,60f)
        val targetY=(mouseOffsetY + dy*mouseSensitivity*mouseSpeed*0.55f).coerceIn(-24f,24f)
        val targetTurn=(dx*0.25f*mouseSensitivity).coerceIn(-8f,8f)
        mouseLean=(mouseLean + dx*0.075f*mouseSensitivity).coerceIn(-32f,32f)
        // Atualização direta por pacote de movimento: evita cancelar/reiniciar
        // um ValueAnimator a cada evento do ponteiro (atraso perceptível).
        mouseOffsetX=targetX
        mouseOffsetY=targetY
        mouseTurn=targetTurn
        postInvalidateOnAnimation()
    }
    fun bounce(){keyTap(KeyEvent.KEYCODE_SPACE);mouseClick()}

    private fun keyCenter(code:Int):Pair<Float,Float>{
        // Use exactly the same rows, key widths and perspective as drawKeyboard().
        val rows = listOf(
            listOf(KeyCap("ESC",KeyEvent.KEYCODE_ESCAPE),KeyCap("1",KeyEvent.KEYCODE_1),KeyCap("2",KeyEvent.KEYCODE_2),KeyCap("3",KeyEvent.KEYCODE_3),KeyCap("4",KeyEvent.KEYCODE_4),KeyCap("5",KeyEvent.KEYCODE_5),KeyCap("6",KeyEvent.KEYCODE_6),KeyCap("7",KeyEvent.KEYCODE_7),KeyCap("8",KeyEvent.KEYCODE_8),KeyCap("9",KeyEvent.KEYCODE_9),KeyCap("0",KeyEvent.KEYCODE_0),KeyCap("-",KeyEvent.KEYCODE_MINUS),KeyCap("=",KeyEvent.KEYCODE_EQUALS),KeyCap("⌫",KeyEvent.KEYCODE_DEL)),
            listOf(KeyCap("TAB",KeyEvent.KEYCODE_TAB,1.35f),KeyCap("Q",KeyEvent.KEYCODE_Q),KeyCap("W",KeyEvent.KEYCODE_W),KeyCap("E",KeyEvent.KEYCODE_E),KeyCap("R",KeyEvent.KEYCODE_R),KeyCap("T",KeyEvent.KEYCODE_T),KeyCap("Y",KeyEvent.KEYCODE_Y),KeyCap("U",KeyEvent.KEYCODE_U),KeyCap("I",KeyEvent.KEYCODE_I),KeyCap("O",KeyEvent.KEYCODE_O),KeyCap("P",KeyEvent.KEYCODE_P),KeyCap("[",KeyEvent.KEYCODE_LEFT_BRACKET),KeyCap("]",KeyEvent.KEYCODE_RIGHT_BRACKET),KeyCap("\\",KeyEvent.KEYCODE_BACKSLASH,0.65f)),
            listOf(KeyCap("CAPS",KeyEvent.KEYCODE_CAPS_LOCK,1.55f),KeyCap("A",KeyEvent.KEYCODE_A),KeyCap("S",KeyEvent.KEYCODE_S),KeyCap("D",KeyEvent.KEYCODE_D),KeyCap("F",KeyEvent.KEYCODE_F),KeyCap("G",KeyEvent.KEYCODE_G),KeyCap("H",KeyEvent.KEYCODE_H),KeyCap("J",KeyEvent.KEYCODE_J),KeyCap("K",KeyEvent.KEYCODE_K),KeyCap("L",KeyEvent.KEYCODE_L),KeyCap(";",KeyEvent.KEYCODE_SEMICOLON),KeyCap("'",KeyEvent.KEYCODE_APOSTROPHE),KeyCap("ENTER",KeyEvent.KEYCODE_ENTER,1.45f)),
            listOf(KeyCap("SHIFT",KeyEvent.KEYCODE_SHIFT_LEFT,1.8f),KeyCap("Z",KeyEvent.KEYCODE_Z),KeyCap("X",KeyEvent.KEYCODE_X),KeyCap("C",KeyEvent.KEYCODE_C),KeyCap("V",KeyEvent.KEYCODE_V),KeyCap("B",KeyEvent.KEYCODE_B),KeyCap("N",KeyEvent.KEYCODE_N),KeyCap("M",KeyEvent.KEYCODE_M),KeyCap(",",KeyEvent.KEYCODE_COMMA),KeyCap(".",KeyEvent.KEYCODE_PERIOD),KeyCap("/",KeyEvent.KEYCODE_SLASH),KeyCap("↑",KeyEvent.KEYCODE_DPAD_UP,1.1f)),
            listOf(KeyCap("CTRL",KeyEvent.KEYCODE_CTRL_LEFT,1.25f),KeyCap("WIN",KeyEvent.KEYCODE_META_LEFT,1.15f),KeyCap("ALT",KeyEvent.KEYCODE_ALT_LEFT,1.15f),KeyCap("SPACE",KeyEvent.KEYCODE_SPACE,5.1f),KeyCap("ALT",KeyEvent.KEYCODE_ALT_RIGHT,1.15f),KeyCap("←",KeyEvent.KEYCODE_DPAD_LEFT,0.9f),KeyCap("↓",KeyEvent.KEYCODE_DPAD_DOWN,0.9f),KeyCap("→",KeyEvent.KEYCODE_DPAD_RIGHT,0.9f))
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
        // Todas as setas fazem parte do layout visível (↑ acima de ← ↓ →).
        val fallback = keyboardPoint(0.52f,0.52f)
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
            listOf(KeyCap("SHIFT",KeyEvent.KEYCODE_SHIFT_LEFT,1.8f),KeyCap("Z",KeyEvent.KEYCODE_Z),KeyCap("X",KeyEvent.KEYCODE_X),KeyCap("C",KeyEvent.KEYCODE_C),KeyCap("V",KeyEvent.KEYCODE_V),KeyCap("B",KeyEvent.KEYCODE_B),KeyCap("N",KeyEvent.KEYCODE_N),KeyCap("M",KeyEvent.KEYCODE_M),KeyCap(",",KeyEvent.KEYCODE_COMMA),KeyCap(".",KeyEvent.KEYCODE_PERIOD),KeyCap("/",KeyEvent.KEYCODE_SLASH),KeyCap("↑",KeyEvent.KEYCODE_DPAD_UP,1.1f)),
            listOf(KeyCap("CTRL",KeyEvent.KEYCODE_CTRL_LEFT,1.25f),KeyCap("WIN",KeyEvent.KEYCODE_META_LEFT,1.15f),KeyCap("ALT",KeyEvent.KEYCODE_ALT_LEFT,1.15f),KeyCap("SPACE",KeyEvent.KEYCODE_SPACE,5.1f),KeyCap("ALT",KeyEvent.KEYCODE_ALT_RIGHT,1.15f),KeyCap("←",KeyEvent.KEYCODE_DPAD_LEFT,0.9f),KeyCap("↓",KeyEvent.KEYCODE_DPAD_DOWN,0.9f),KeyCap("→",KeyEvent.KEYCODE_DPAD_RIGHT,0.9f))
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
    private val smokeSprite:Bitmap by lazy(LazyThreadSafetyMode.NONE) {
        // Alguns aparelhos/ROMs podem falhar ao decodificar um drawable; nunca deixe isso derrubar o overlay.
        runCatching { BitmapFactory.decodeResource(resources,R.drawable.skin_smoke_puff) }
            .getOrNull()
            ?.takeUnless { it.isRecycled }
            ?: createSmokeFallback()
    }
    private fun createSmokeFallback():Bitmap {
        val bitmap=Bitmap.createBitmap(72,86,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap)
        val haze=Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color=Color.WHITE
            alpha=105
            maskFilter=android.graphics.BlurMaskFilter(9f,android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawCircle(25f,57f,16f,haze)
        canvas.drawCircle(39f,43f,18f,haze)
        canvas.drawCircle(28f,27f,13f,haze)
        canvas.drawCircle(48f,19f,10f,haze)
        return bitmap
    }
    // Skin 2D adicional licenciada sob MIT (QueenDekim).

    // Remove somente o fundo chapado conectado às bordas dos sprites importados.
    // Isso preserva o contorno interno e evita o retângulo cinza/preto atrás do personagem.
    private fun decodeCharacterSprite(resId:Int, clearEdgeBackground:Boolean=true):Bitmap {
        val decoded=BitmapFactory.decodeResource(resources,resId)
            ?: return Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888)
        if(!clearEdgeBackground || decoded.width<2 || decoded.height<2) return decoded
        val source=decoded.copy(Bitmap.Config.ARGB_8888,true)
        if(source===decoded) return source
        val w=source.width; val h=source.height
        val edge=source.getPixel(0,0)
        if(Color.alpha(edge)<250) { decoded.recycle(); return source }
        val er=Color.red(edge); val eg=Color.green(edge); val eb=Color.blue(edge)
        val pixels=IntArray(w*h); source.getPixels(pixels,0,w,0,0,w,h)
        val seen=BooleanArray(w*h)
        val queue=IntArray(w*h)
        var head=0; var tail=0
        fun add(index:Int) {
            if(index !in pixels.indices || seen[index]) return
            val color=pixels[index]
            if(Color.alpha(color)<16) { seen[index]=true; return }
            val dr=Color.red(color)-er; val dg=Color.green(color)-eg; val db=Color.blue(color)-eb
            if(dr*dr+dg*dg+db*db<=56*56) {
                seen[index]=true
                queue[tail++]=index
            }
        }
        for(x in 0 until w) { add(x); add((h-1)*w+x) }
        for(y in 0 until h) { add(y*w); add(y*w+w-1) }
        while(head<tail) {
            val i=queue[head++]
            pixels[i]=Color.TRANSPARENT
            val x=i%w; val y=i/w
            if(x>0) add(i-1)
            if(x<w-1) add(i+1)
            if(y>0) add(i-w)
            if(y<h-1) add(i+w)
        }
        source.setPixels(pixels,0,w,0,0,w,h)
        decoded.recycle()
        return source
    }

    // Skin BongoCat React: base e quatro estados independentes das patas.
    private val bongoReactBase:Bitmap by lazy { decodeCharacterSprite(R.drawable.skin_bongoreact_base,true) }
    private val bongoReactLeftUp:Bitmap by lazy { decodeCharacterSprite(R.drawable.skin_bongoreact_left_up,true) }
    private val bongoReactLeftDown:Bitmap by lazy { decodeCharacterSprite(R.drawable.skin_bongoreact_left_down,true) }
    private val bongoReactRightUp:Bitmap by lazy { decodeCharacterSprite(R.drawable.skin_bongoreact_right_up,true) }
    private val bongoReactRightDown:Bitmap by lazy { decodeCharacterSprite(R.drawable.skin_bongoreact_right_down,true) }
    // Três personagens 2D completos, cada um com poses idle/left/right.
    private val usagiIdle:Bitmap by lazy { decodeCharacterSprite(R.drawable.skin_usagi_idle,true) }
    private val usagiLeft:Bitmap by lazy { decodeCharacterSprite(R.drawable.skin_usagi_left,true) }
    private val usagiRight:Bitmap by lazy { decodeCharacterSprite(R.drawable.skin_usagi_right,true) }
    private fun isFullSceneSkin() = activeSkin=="usagi"

    private fun drawClassicCatMask(canvas:Canvas) {
        val mask=Path().apply {
            moveTo(70f,205f); lineTo(92f,95f); lineTo(190f,12f); lineTo(285f,0f)
            lineTo(405f,35f); lineTo(510f,105f); lineTo(558f,230f)
            lineTo(558f,245f); lineTo(70f,245f); close()
        }
        canvas.drawPath(mask,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.WHITE;style=Paint.Style.FILL})
        canvas.drawLine(0f,185f,612f,294f,Paint(Paint.ANTI_ALIAS_FLAG).apply{
            color=Color.BLACK;strokeWidth=5.5f;strokeCap=Paint.Cap.ROUND
        })
    }

    private fun drawContainedBitmap(canvas:Canvas, bitmap:Bitmap, bounds:RectF) {
        drawContainedBitmapAlpha(canvas,bitmap,bounds,255)
    }
    private fun drawContainedBitmapAlpha(canvas:Canvas, bitmap:Bitmap, bounds:RectF, alpha:Int) {
        if(alpha<=0) return
        val scale=min(bounds.width()/bitmap.width.toFloat(),bounds.height()/bitmap.height.toFloat())
        val w=bitmap.width*scale; val h=bitmap.height*scale
        val dst=RectF(bounds.centerX()-w/2f,bounds.centerY()-h/2f,bounds.centerX()+w/2f,bounds.centerY()+h/2f)
        val paint=Paint(spritePaint).apply{this.alpha=alpha.coerceIn(0,255)}
        canvas.drawBitmap(bitmap,null,dst,paint)
    }

    private fun drawSmokeEffect(canvas:Canvas) {
        if(!smokeEnabled || activeSkin!="classic") return
        val smokePaint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply{alpha=175}
        runCatching { canvas.drawBitmap(smokeSprite,null,RectF(300f,66f,390f,174f),smokePaint) }
    }

    // Sprites originais do Bongo Cat: overlays transparentes em tela inteira.
    private val pawUpSprite:Bitmap by lazy { BitmapFactory.decodeResource(resources,R.drawable.bombi_paw_up) }
    private val pawKeyboardDownSprite:Bitmap by lazy { BitmapFactory.decodeResource(resources,R.drawable.bombi_paw_right) }
    private val mouseSprite:Bitmap by lazy { BitmapFactory.decodeResource(resources,R.drawable.bombi_mouse) }
    private val spritePaint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    // Sprites originais do Bongo Cat Mver, mantidos como assets Android.
    private val mverBitmapCache = mutableMapOf<String, Bitmap>()
    private fun mverBitmap(file: String): Bitmap? {
        mverBitmapCache[file]?.let { if (!it.isRecycled) return it }
        return runCatching {
            context.assets.open("bongo_mver/img/$file").use { input ->
                BitmapFactory.decodeStream(input)
            }
        }.getOrNull()?.also { mverBitmapCache[file] = it }
    }
    private fun drawMverFullSceneSprite(canvas: Canvas, file: String) {
        val bitmap = mverBitmap(file) ?: return
        canvas.drawBitmap(bitmap, null, RectF(0f, 0f, 612f, 354f), spritePaint)
    }
    // A Mver é uma personagem independente: usa o modo "morekeys" do pacote,
    // que contém mesa + mouse + braço e uma única pata de teclado em repouso.
    // Não mistura os sprites "keybordonly" (que pertencem a outro modo).
    // 13 quadros de teclado/pata existentes no pacote morekeys.
    // Prioriza o conjunto de jogo QWERTY, incluindo W A S D.
    private val mverKeyboardKeys = listOf(
        KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_E,
        KeyEvent.KEYCODE_R, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_S,
        KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_1,
        KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4,
        KeyEvent.KEYCODE_5
    )
    private fun drawMverCharacterScene(canvas: Canvas) {
        val scene = mverBitmap("morekeys/mousebg.png") ?: return
        val customBackground = textures["background"]

        if (customBackground != null && !customBackground.isRecycled) {
            // A foto é o FUNDO da cena inteira. Ela nunca é desenhada por cima
            // do personagem: primeiro fazemos o cenário, depois recompomos
            // apenas o gato e a mesa/periféricos do sprite original.
            val target = RectF(0f, 0f, 612f, 354f)
            val scale = maxOf(target.width() / customBackground.width, target.height() / customBackground.height)
            val w = customBackground.width * scale
            val h = customBackground.height * scale
            val dst = RectF(target.centerX() - w / 2f, target.centerY() - h / 2f,
                target.centerX() + w / 2f, target.centerY() + h / 2f)
            canvas.drawBitmap(customBackground, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))

            // Silhueta justa do gato. O recorte não inclui o halo/placa rosa
            // que fazia parte do cenário antigo.
            val catSilhouette = Path().apply {
                moveTo(72f, 204f)
                cubicTo(78f, 142f, 118f, 76f, 190f, 28f)
                cubicTo(222f, 8f, 253f, 5f, 270f, 12f)
                cubicTo(286f, -2f, 294f, -4f, 302f, 24f)
                cubicTo(373f, 38f, 435f, 69f, 510f, 108f)
                lineTo(548f, 91f)
                cubicTo(561f, 95f, 558f, 151f, 554f, 190f)
                lineTo(558f, 239f)
                lineTo(72f, 239f)
                close()
            }
            canvas.save()
            canvas.clipPath(catSilhouette)
            canvas.drawBitmap(scene, null, target, spritePaint)
            canvas.restore()

            // Recupera a mesa e os periféricos originais sem trazer de volta
            // o retângulo/fundo antigo que ficava atrás do gato.
            val deskArea = Path().apply {
                moveTo(0f, 181f)
                lineTo(612f, 232f)
                lineTo(612f, 354f)
                lineTo(0f, 354f)
                close()
            }
            canvas.save()
            canvas.clipPath(deskArea)
            canvas.drawBitmap(scene, null, target, spritePaint)
            canvas.restore()
        } else {
            canvas.drawBitmap(scene, null, RectF(0f, 0f, 612f, 354f), spritePaint)
            drawBackgroundColor(canvas, preserveMverHead = true)
            drawBackgroundTexture(canvas, preserveMverHead = true)
        }

        // Texturas personalizadas ficam dentro dos periféricos, sob os sprites
        // animados de teclas e mãos.
        val mverPad = Path().apply {
            moveTo(7f, 191f); lineTo(263f, 193f); lineTo(260f, 276f); lineTo(8f, 242f); close()
        }
        drawTexture(canvas, "mousepad", mverPad)
        val mverKeyboard = Path().apply {
            moveTo(291f, 222f); lineTo(469f, 245f); lineTo(455f, 319f); lineTo(286f, 293f); close()
        }
        drawTexture(canvas, "keyboard", mverKeyboard)
        drawMverFullSceneSprite(canvas, "morekeys/face/$selectedMverFace.png")

        drawMouseAndArm(canvas)

        val activeKey = heldKeys.lastOrNull { it in mverKeyboardKeys }
        if (activeKey == null) {
            drawMverFullSceneSprite(canvas, "morekeys/up.png")
        } else {
            val frame = mverKeyboardKeys.indexOf(activeKey)
            drawMverFullSceneSprite(canvas, "morekeys/keybord/$frame.png")
            drawMverFullSceneSprite(canvas, "morekeys/hand/$frame.png")
        }
    }

    // Braço clássico largo do Bongo Cat: usa o sprite da patinha, não uma haste vetorial.
    private fun bezierPoint(t:Double, points:List<PointF>):PointF {
        val n=points.size-1
        fun choose(n:Int,k:Int):Double {
            var v=1.0
            for(i in 1..k) v=v*(n-k+i)/i
            return v
        }
        var x=0.0; var y=0.0
        for(i in 0..n) {
            val weight=choose(n,i)*Math.pow(t,i.toDouble())*Math.pow(1.0-t,(n-i).toDouble())
            x+=points[i].x*weight; y+=points[i].y*weight
        }
        return PointF(x.toFloat(),y.toFloat())
    }

    private fun drawMouseAndArm(canvas:Canvas) {
        val x=157.5f+mouseOffsetX
        // O clique também precisa aparecer visualmente: a pata desce levemente
        // enquanto o botão está pressionado e retorna na animação de soltura.
        val y=266f+mouseOffsetY+mouseProgress*5f
        val shoulder=PointF(211f,159f)
        val dist=kotlin.math.hypot((shoulder.x-x).toDouble(),(shoulder.y-y).toDouble()).toFloat()
        val centreLeft=PointF(211f-0.7237f*dist/2f,159f+0.69f*dist/2f)

        // A curva começa no ombro verdadeiro. O segmento de fechamento fica
        // apenas no preenchimento branco: não é contornado, para não criar
        // uma listra preta atravessando o braço.
        val outline=ArrayList<PointF>(20)
        outline.add(shoulder)
        val firstCurve=listOf(shoulder,centreLeft,PointF(x,y))
        for(i in 1..5) outline.add(bezierPoint(i/6.0,firstCurve))
        outline.add(PointF(x,y))

        var vx=y-centreLeft.y
        var vy=centreLeft.x-x
        var len=kotlin.math.hypot(vx,vy).coerceAtLeast(0.001f)
        val a=x+vx/len*60f
        val b=y+vy/len*60f

        val c1=258f; val c2=228f
        val rightDist=kotlin.math.hypot((c1-a).toDouble(),(c2-b).toDouble()).toFloat()
        val centreRight=PointF(c1-0.6f*rightDist/2f,c2+0.8f*rightDist/2f)

        val push=20f
        var dx1=x-centreLeft.x; var dy1=y-centreLeft.y
        len=kotlin.math.hypot(dx1,dy1).coerceAtLeast(0.001f); dx1=dx1/len*push; dy1=dy1/len*push
        var dx2=a-centreRight.x; var dy2=b-centreRight.y
        len=kotlin.math.hypot(dx2,dy2).coerceAtLeast(0.001f); dx2=dx2/len*push; dy2=dy2/len*push

        val secondCurve=listOf(PointF(x,y),PointF(x+dx1,y+dy1),PointF(a+dx2,b+dy2),PointF(a,b))
        for(i in 1..5) outline.add(bezierPoint(i/6.0,secondCurve))
        outline.add(PointF(a,b))

        val thirdCurve=listOf(PointF(c1,c2),centreRight,PointF(a,b))
        for(i in 5 downTo 1) outline.add(bezierPoint(i/6.0,thirdCurve))
        outline.add(PointF(c1,c2))

        // Geometria da versão 2.9.3: braço largo e arredondado.
        val armPoints=(0..25).map { i ->
            val p=bezierPoint(i/25.0,outline)
            PointF(p.x-38f,p.y-50f)
        }
        val armFill=Path().apply {
            moveTo(armPoints.first().x,armPoints.first().y)
            armPoints.drop(1).forEach { lineTo(it.x,it.y) }
            close()
        }
        val armContour=Path().apply {
            moveTo(armPoints.first().x,armPoints.first().y)
            armPoints.drop(1).forEach { lineTo(it.x,it.y) }
            // Intencionalmente aberto no encaixe com o corpo: sem traço interno.
        }
        canvas.drawPath(armFill,Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color=Color.WHITE; style=Paint.Style.FILL
        })
        canvas.drawPath(armContour,Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color=Color.BLACK; style=Paint.Style.STROKE; strokeWidth=5.5f
            strokeCap=Paint.Cap.ROUND; strokeJoin=Paint.Join.ROUND
        })

        val mouseLeft=(a+x)/2f-105f
        val mouseTop=(b+y)/2f-61f
        val styleScale=when(mouseStyle){1->0.92f;2->1.08f;else->1f}
        val mouseScale=styleScale
        // mouse_left.png é apenas um recorte ciano de clique, não uma pose completa.
        // Não o sobrepor ao mouse: isso causava o risco ciano ao mover/clicar.
        val mverMouse = if(activeSkin=="mver") mverBitmap("morekeys/mouse.png") ?: mouseSprite else mouseSprite
        val mousePaint=Paint(spritePaint).apply {
            if(mouseColor!=Color.WHITE && activeSkin!="classic") colorFilter=PorterDuffColorFilter(mouseColor,PorterDuff.Mode.MULTIPLY)
        }
        val spriteWidth=if(activeSkin=="mver")104f else 101f
        val spriteHeight=if(activeSkin=="mver")68f else 58f
        val mouseRect=RectF(mouseLeft,mouseTop,mouseLeft+spriteWidth*mouseScale,mouseTop+spriteHeight*mouseScale)
        canvas.save()
        canvas.rotate(mouseTurn,mouseLeft+spriteWidth/2f,mouseTop+spriteHeight/2f)
        canvas.drawBitmap(mverMouse,null,mouseRect,mousePaint)
        // A opção de imagem do mouse estava ligada a drawMouse(), uma rotina
        // que não é chamada pelas cenas atuais. Aplica a textura sobre o corpo
        // efetivamente desenhado, mantendo a silhueta oval e seu contorno.
        val mouseTexturePath=Path().apply { addOval(mouseRect,Path.Direction.CW) }
        drawTexture(canvas,"mouse",mouseTexturePath)
        canvas.drawOval(mouseRect,Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color=Color.argb(95,0,0,0); style=Paint.Style.STROKE; strokeWidth=1.5f
        })
        canvas.restore()

        // Não desenhar um segundo recorte de pata aqui: o braço clássico já
        // termina sobre o mouse. O sprite adicional criava a pata branca solta.
    }


    // Recorta o teclado real da cena Classic (não a mesa nem o mousepad),
    // preservando a perspectiva e a transparência fora do contorno.
    private val classicKeyboardPng:Bitmap by lazy {
        val left=230; val top=210; val w=382; val h=144
        Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).also { out ->
            val cc=Canvas(out)
            val mask=Path().apply {
                moveTo(15f,11f); lineTo(369f,75f); lineTo(329f,140f); lineTo(15f,76f); close()
            }
            cc.save()
            cc.clipPath(mask)
            cc.drawBitmap(sceneSprite,-left.toFloat(),-top.toFloat(),Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            cc.restore()
        }
    }
    private fun drawCenteredClassicKeyboard(canvas:Canvas) {
        canvas.drawBitmap(classicKeyboardPng,null,RectF(158f,222f,548f,351f),spritePaint)
    }

    private fun skinBounds(left:Float,top:Float,right:Float,bottom:Float):RectF {
        val cx=(left+right)/2f; val cy=(top+bottom)/2f
        val w=(right-left)*skinScale; val h=(bottom-top)*skinScale
        return RectF(cx-w/2f,cy-h/2f+skinYOffset,cx+w/2f,cy+h/2f+skinYOffset)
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
        // Personagens 2D completos: usam os próprios arquivos de animação e a cena/mesa incluída.
        if(isFullSceneSkin()) {
            // Os sprites do Usagi removem o fundo uniforme nas bordas; assim a
            // imagem personalizada também aparece atrás desta personagem.
            drawBackgroundTexture(canvas)
            val leftKeys=setOf(
                KeyEvent.KEYCODE_Q,KeyEvent.KEYCODE_W,KeyEvent.KEYCODE_E,KeyEvent.KEYCODE_R,KeyEvent.KEYCODE_T,
                KeyEvent.KEYCODE_A,KeyEvent.KEYCODE_S,KeyEvent.KEYCODE_D,KeyEvent.KEYCODE_F,KeyEvent.KEYCODE_G,
                KeyEvent.KEYCODE_Z,KeyEvent.KEYCODE_X,KeyEvent.KEYCODE_C,KeyEvent.KEYCODE_V,KeyEvent.KEYCODE_B,
                KeyEvent.KEYCODE_1,KeyEvent.KEYCODE_2,KeyEvent.KEYCODE_3,KeyEvent.KEYCODE_4,KeyEvent.KEYCODE_5,
                KeyEvent.KEYCODE_TAB,KeyEvent.KEYCODE_CAPS_LOCK,KeyEvent.KEYCODE_SHIFT_LEFT,KeyEvent.KEYCODE_CTRL_LEFT
            )
            val leftDown=heldKeys.isNotEmpty() && pressedKey in leftKeys
            val frame=if(heldKeys.isEmpty()) usagiIdle else if(leftDown) usagiLeft else usagiRight
            val scale=min(612f/frame.width.toFloat(),354f/frame.height.toFloat())*skinScale
            val w=frame.width*scale; val h=frame.height*scale
            val dst=RectF((612f-w)/2f,(354f-h)/2f+skinYOffset,(612f+w)/2f,(354f+h)/2f+skinYOffset)
            canvas.drawBitmap(frame,null,dst,spritePaint)
            // O próprio sprite do Usagi já inclui o teclado. Não adicionar periféricos.
            canvas.restore()
            return
        }
        if(activeSkin=="bongoreact") {
            canvas.drawColor(backgroundStyleColor() ?: Color.WHITE)
            drawBackgroundColor(canvas)
            val leftSideKeys=setOf(
                KeyEvent.KEYCODE_Q,KeyEvent.KEYCODE_W,KeyEvent.KEYCODE_E,KeyEvent.KEYCODE_R,KeyEvent.KEYCODE_T,
                KeyEvent.KEYCODE_A,KeyEvent.KEYCODE_S,KeyEvent.KEYCODE_D,KeyEvent.KEYCODE_F,KeyEvent.KEYCODE_G,
                KeyEvent.KEYCODE_Z,KeyEvent.KEYCODE_X,KeyEvent.KEYCODE_C,KeyEvent.KEYCODE_V,KeyEvent.KEYCODE_B,
                KeyEvent.KEYCODE_1,KeyEvent.KEYCODE_2,KeyEvent.KEYCODE_3,KeyEvent.KEYCODE_4,KeyEvent.KEYCODE_5,
                KeyEvent.KEYCODE_TAB,KeyEvent.KEYCODE_CAPS_LOCK,KeyEvent.KEYCODE_SHIFT_LEFT,KeyEvent.KEYCODE_CTRL_LEFT
            )
            // React usa o teclado PNG recortado da cena Classic; não gera um teclado vetorial novo.
            val catBounds=RectF(64f,12f,548f,246f)
            val leftDown=heldKeys.isNotEmpty() && pressedKey in leftSideKeys
            val rightDown=heldKeys.isNotEmpty() && !leftDown
            val progress=keyProgress.coerceIn(0f,1f)
            drawBackgroundTexture(canvas)
            drawContainedBitmap(canvas,bongoReactBase,catBounds)
            drawCenteredClassicKeyboard(canvas)
            val reactKeyboardTexture=Path().apply {
                moveTo(158f,232f); lineTo(548f,286f); lineTo(507f,351f); lineTo(158f,295f); close()
            }
            drawTexture(canvas,"keyboard",reactKeyboardTexture)
            // UP e DOWN de cada lado são estados exclusivos, com crossfade curto (72–86 ms).
            drawContainedBitmapAlpha(canvas,bongoReactLeftUp,catBounds,if(leftDown)(255*(1f-progress)).toInt() else 255)
            drawContainedBitmapAlpha(canvas,bongoReactLeftDown,catBounds,if(leftDown)(255*progress).toInt() else 0)
            drawContainedBitmapAlpha(canvas,bongoReactRightUp,catBounds,if(rightDown)(255*(1f-progress)).toInt() else 255)
            drawContainedBitmapAlpha(canvas,bongoReactRightDown,catBounds,if(rightDown)(255*progress).toInt() else 0)
            canvas.restore()
            return
        }
        // Mver é uma personagem separada. Classic continua usando os sprites originais do Bombi.
        if(activeSkin=="mver") {
            drawMverCharacterScene(canvas)
            canvas.restore()
            return
        }
        // A imagem de fundo é exclusiva do Classic e fica atrás da cabeça.
        // Classic e pacotes originais continuam usando a cena e os periféricos configuráveis.
        canvas.drawBitmap(sceneSprite,null,RectF(0f,0f,612f,354f),spritePaint)
        if(activeSkin=="classic") {
            drawBackgroundColor(canvas,preserveClassicHead=true)
            drawBackgroundTexture(canvas,preserveClassicHead=true)
            val classicKeyboardTexture=Path().apply {
                moveTo(246f,221f); lineTo(599f,285f); lineTo(559f,350f); lineTo(245f,286f); close()
            }
            drawTexture(canvas,"keyboard",classicKeyboardTexture)
            // A máscara mantém a cabeça original visível enquanto a foto ocupa
            // somente o espaço de fundo ao redor dela.
            // UP original fica visível em repouso. O PNG DOWN só entra ao pressionar
            // uma tecla; ambos são sprites transparentes de tela inteira do pacote original.
            val fullScene=RectF(0f,0f,612f,354f)
            // UP e DOWN são mutuamente exclusivos visualmente: ao apertar, UP some
            // enquanto DOWN entra; ao soltar, DOWN sai e UP retorna suavemente.
            val progress=keyProgress.coerceIn(0f,1f)
            val upPaint=Paint(spritePaint).apply{alpha=(255*(1f-progress)).toInt()}
            val downPaint=Paint(spritePaint).apply{alpha=(255*progress).toInt()}
            if(upPaint.alpha>0) canvas.drawBitmap(pawUpSprite,null,fullScene,upPaint)
            if(downPaint.alpha>0) canvas.drawBitmap(pawKeyboardDownSprite,null,fullScene,downPaint)
            // O braço e o mouse originais permanecem na camada superior.
            drawMouseAndArm(canvas)
        }
        drawSmokeEffect(canvas)
        // Cores de mousepad/teclado só existem nas cenas Classic; as skins de teclado usam mesa limpa.
        if(activeSkin!="dekim_cat" && activeSkin!="bongoreact") {
            // Tint overlays stay clipped to the real mousepad and keyboard silhouettes.
            val padPath=Path().apply{moveTo(0f,187f);lineTo(272f,187f);lineTo(272f,318f);lineTo(0f,332f);close()}
            canvas.save()
            canvas.clipPath(padPath)
            drawTexture(canvas,"mousepad",padPath)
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
    
        }
        // DOWN fica fixo no centro do teclado e entra no mesmo frame do evento de tecla.

        canvas.restore()
    }

}
