package com.example.bongocat

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private var pendingTextureKind="keyboard"
    companion object {
        const val ACTION_TEXTURE_CHANGED="com.example.bongocat.TEXTURE_CHANGED"
        const val EXTRA_TEXTURE_KIND="texture_kind"
        const val ACTION_SKIN_CHANGED="com.example.bongocat.SKIN_CHANGED"
        const val EXTRA_SKIN_ID="skin_id"
        private const val PICK_TEXTURE=401
    }
    private fun chooseTexture(kind:String) {
        pendingTextureKind=kind
        val pick=Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type="image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(pick,PICK_TEXTURE)
    }
    @Deprecated("Legacy activity result is retained for Android 8+")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==PICK_TEXTURE && resultCode==RESULT_OK) {
            val uri=data?.data ?: return
            try { contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_:Exception) {}
            getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().putString("texture_$pendingTextureKind",uri.toString()).apply()
            sendBroadcast(Intent(ACTION_TEXTURE_CHANGED).setPackage(packageName).setData(uri).putExtra(EXTRA_TEXTURE_KIND,pendingTextureKind))
            Toast.makeText(this,"Imagem aplicada: $pendingTextureKind",Toast.LENGTH_SHORT).show()
        }
    }

    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
    private val ink=Color.rgb(49,43,46)
    private val muted=Color.rgb(119,107,112)
    private val blush=Color.rgb(255,239,242)
    private fun rounded(color:Int,radius:Int=20):GradientDrawable=GradientDrawable().apply{setColor(color);cornerRadius=dp(radius).toFloat()}
    private fun text(value:String,size:Float,color:Int=ink,bold:Boolean=false)=TextView(this).apply{ text=value;textSize=size;setTextColor(color);if(bold)typeface=Typeface.create("sans-serif",Typeface.BOLD) }
    private fun card():LinearLayout=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(17),dp(18),dp(17));background=rounded(Color.WHITE,22);elevation=dp(2).toFloat()}
    private fun action(label:String,primary:Boolean=false,onClick:()->Unit):Button=Button(this).apply{
        text=label;textSize=14f;isAllCaps=false;setTextColor(if(primary)Color.WHITE else ink);background=rounded(if(primary)Color.rgb(225,112,137) else blush,16);setPadding(dp(12),dp(8),dp(12),dp(8));setOnClickListener{onClick()}
    }
    override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState)
        // Preserve the real fatal exception so the next launch can show why Android killed Bombi.
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val trace = java.io.StringWriter().also { error.printStackTrace(java.io.PrintWriter(it)) }.toString()
                getSharedPreferences("bongo_custom",MODE_PRIVATE).edit()
                    .putString("last_fatal_crash", trace.take(6000)).commit()
            } catch (_: Exception) {}
            previousHandler?.uncaughtException(thread,error)
        }
        window.statusBarColor=Color.rgb(255,247,248);window.navigationBarColor=Color.rgb(255,247,248);window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        val page=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(18),dp(20),dp(26));setBackgroundColor(Color.rgb(255,247,248))}
        val scroll=ScrollView(this).apply{isFillViewport=true;addView(page)}
        page.addView(text("BOMBI  •  DESKTOP PET",12f,Color.rgb(204,105,128),true))
        page.addView(text("Seu setup ganhou\num companheiro. 🐾",31f,ink,true),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8)})
        page.addView(text("Um mascote flutuante que acompanha seu teclado e mouse.",15f,muted),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8);bottomMargin=dp(18)})
        val hero=card().apply{
            background=rounded(Color.WHITE,26)
            gravity=Gravity.CENTER
            val art=ImageView(this@MainActivity).apply{setImageResource(R.drawable.bombi_scene);scaleType=ImageView.ScaleType.FIT_CENTER}
            addView(art,LinearLayout.LayoutParams(dp(280),dp(162)).apply{gravity=Gravity.CENTER})
            addView(text("BOMBI • CAT COMPANION",14f,Color.rgb(204,105,128),true).apply{gravity=Gravity.CENTER},LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8)})
            addView(text("Teclas individuais • RGB • skins • modo compacto",13f,Color.rgb(119,107,112)).apply{gravity=Gravity.CENTER},LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(5)})
        }
        page.addView(hero,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(16)})
        val startCard=card();startCard.addView(text("COMEÇAR",12f,Color.rgb(204,105,128),true));startCard.addView(text("Ative o mascote flutuante",19f,ink,true),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(5)});startCard.addView(text("Ele aparece por cima dos seus aplicativos. Você pode mover, redimensionar e abrir as opções.",14f,muted),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(5)})
        startCard.addView(action("Ativar Bombi flutuante",true){enableOverlayAndStart()},LinearLayout.LayoutParams(-1,dp(52)).apply{topMargin=dp(14)})
        startCard.addView(action("Fechar janela flutuante"){stopService(Intent(this,OverlayService::class.java));Toast.makeText(this,"Bombi fechado",Toast.LENGTH_SHORT).show()},LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(8)})
        page.addView(startCard,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(14)})
        val inputCard=card();inputCard.addView(text("RASTREAMENTO",12f,Color.rgb(204,105,128),true));inputCard.addView(text("Faça as patinhas reagirem",19f,ink,true),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(5)});inputCard.addView(text("Ative o serviço de acessibilidade para animar as teclas físicas e reagir aos cliques e eventos de ponteiro que o Android disponibiliza. O app não intercepta o movimento global do mouse, para não bloquear outros aplicativos.",14f,muted),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(5)});inputCard.addView(action("Configurar teclado e mouse",false){startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))},LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(12)})
        page.addView(inputCard,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(14)})

        val advancedCard=card()
        advancedCard.addView(text("MOUSE AVANÇADO • SHIZUKU",12f,Color.rgb(204,105,128),true))
        advancedCard.addView(text("Configure o rastreamento do mouse físico. O modo Shizuku exige o aplicativo Shizuku instalado, serviço iniciado e autorização concedida.",14f,muted),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(6)})
        advancedCard.addView(action("Ativar e autorizar Shizuku",true){
            getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().putString("mouse_mode","shizuku").apply()
            if(!Settings.canDrawOverlays(this)){
                Toast.makeText(this,"Primeiro permita que o Bombi apareça sobre outros apps. Depois toque novamente.",Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))
            }else{
                startBombiService("com.example.bongocat.CONFIGURE_SHIZUKU")
                val shizukuApp=packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                if(shizukuApp!=null){
                    try{startActivity(shizukuApp)}catch(e:Exception){Toast.makeText(this,"Não foi possível abrir Shizuku: ${e.message}",Toast.LENGTH_LONG).show()}
                }else{
                    Toast.makeText(this,"Instale o Shizuku, inicie o serviço dele e toque novamente para autorizar o Bombi.",Toast.LENGTH_LONG).show()
                }
            }
        },LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(12)})
        advancedCard.addView(action("Abrir configurações do Shizuku",false){
            val launch=packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
            if(launch!=null) try{startActivity(launch)}catch(_:Exception){} else Toast.makeText(this,"Shizuku não encontrado no aparelho.",Toast.LENGTH_SHORT).show()
        },LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(8)})
        advancedCard.addView(action("Abrir opções da janela Bombi",false){startBombiService()},LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(8)})
        page.addView(advancedCard,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(14)})
        val customCard=card()
        customCard.addView(text("PERSONALIZAR COM SUAS FOTOS",12f,Color.rgb(204,105,128),true))
        customCard.addView(text("Use uma imagem da galeria como textura do teclado, mouse ou mousepad. A imagem fica salva para as próximas vezes.",14f,muted),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(6)})
        customCard.addView(action("Escolher foto do teclado",false){chooseTexture("keyboard")},LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(10)})
        customCard.addView(action("Escolher foto do mouse",false){chooseTexture("mouse")},LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(7)})
        customCard.addView(action("Escolher foto do mousepad",false){chooseTexture("mousepad")},LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(7)})
        page.addView(customCard,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(14)})
        val skinCard=card()
        skinCard.addView(text("ESCOLHA SEU BOMBI",12f,Color.rgb(204,105,128),true))
        skinCard.addView(text("Troque a aparência do mascote a qualquer momento.",14f,muted),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(5)})
        val skinRow=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        listOf("Clássico" to "classic","Noturno" to "midnight","Morango" to "strawberry","Menta" to "mint","Baunilha" to "cream","Smoke" to "smoke").forEach{(name,skinId)->
            skinRow.addView(action(name,false){getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().putString("cat_skin",skinId).apply();sendBroadcast(Intent(ACTION_SKIN_CHANGED).setPackage(packageName).putExtra(EXTRA_SKIN_ID,skinId));Toast.makeText(this,"Skin $name selecionada",Toast.LENGTH_SHORT).show()},LinearLayout.LayoutParams(0,dp(48),1f).apply{marginEnd=dp(4)})
        }
        skinCard.addView(skinRow,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(10)})
        page.addView(skinCard,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(14)})
        page.addView(text("DICAS RÁPIDAS",12f,Color.rgb(204,105,128),true),LinearLayout.LayoutParams(-1,-2).apply{leftMargin=dp(3);bottomMargin=dp(8)})
        page.addView(text("• Use ☰ Opções na janela para personalizar as cores.\n• O botão Compacto deixa só o gatinho visível.\n• O rastreamento depende das permissões e dos recursos oferecidos pelo Android.",14f,muted))
        setContentView(scroll)
        val lastError=getSharedPreferences("bongo_custom",MODE_PRIVATE).getString("overlay_start_error",null)
        val lastCrash=getSharedPreferences("bongo_custom",MODE_PRIVATE).getString("last_fatal_crash",null)
        if(lastCrash!=null){
            android.app.AlertDialog.Builder(this)
                .setTitle("Diagnóstico da falha do Bombi")
                .setMessage(lastCrash.take(3500))
                .setPositiveButton("OK",null)
                .setNeutralButton("Limpar diagnóstico"){_,_->getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().remove("last_fatal_crash").remove("overlay_start_error").apply()}
                .show()
        } else if(lastError!=null) {
            Toast.makeText(this,"Última falha da janela: $lastError",Toast.LENGTH_LONG).show()
        }
    }
    private fun startBombiService(action:String?=null){
        try {
            val serviceIntent=Intent(this,OverlayService::class.java).apply { if(action!=null)this.action=action }
            if(Build.VERSION.SDK_INT>=26) startForegroundService(serviceIntent) else startService(serviceIntent)
            Toast.makeText(this,"Iniciando janela do Bombi...",Toast.LENGTH_SHORT).show()
        } catch(e:Exception) {
            Toast.makeText(this,"Não foi possível iniciar: ${e.javaClass.simpleName} — ${e.message}",Toast.LENGTH_LONG).show()
        }
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==100) startBombiService()
    }
    private fun enableOverlayAndStart(){
        if(!Settings.canDrawOverlays(this)){
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))
            Toast.makeText(this,"Permita Exibir sobre outros apps e depois toque novamente.",Toast.LENGTH_LONG).show()
            return
        }
        // Wait for the notification permission dialog to finish before starting the foreground service.
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),100)
            return
        }
        startBombiService()
    }
}
