package com.example.bongocat

import android.content.Context

/** Progresso local de uso e conquistas; não altera permissões nem comportamento do mascote. */
object BombiProgress {
    data class Achievement(val title: String, val detail: String, val icon: String, val unlocked: Boolean, val progress: String)
    private const val PREFS = "bombi_progress"
    private const val APP_START = "app_started_at"
    private const val OVERLAY_START = "overlay_started_at"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun appForeground(context: Context) {
        val p = prefs(context)
        if (p.getLong(APP_START, 0L) == 0L) p.edit()
            .putLong(APP_START, System.currentTimeMillis())
            .putInt("launch_count", p.getInt("launch_count", 0) + 1).apply()
    }

    fun appBackground(context: Context) {
        val p = prefs(context)
        val started = p.getLong(APP_START, 0L)
        if (started > 0L) p.edit()
            .putLong("app_total_ms", p.getLong("app_total_ms", 0L) + (System.currentTimeMillis() - started).coerceAtLeast(0L))
            .remove(APP_START).apply()
    }

    fun overlayStarted(context: Context) {
        val p = prefs(context)
        if (p.getLong(OVERLAY_START, 0L) == 0L) p.edit().putLong(OVERLAY_START, System.currentTimeMillis()).apply()
    }

    fun overlayStopped(context: Context) {
        val p = prefs(context)
        val started = p.getLong(OVERLAY_START, 0L)
        if (started > 0L) p.edit()
            .putLong("overlay_total_ms", p.getLong("overlay_total_ms", 0L) + (System.currentTimeMillis() - started).coerceAtLeast(0L))
            .remove(OVERLAY_START).apply()
    }

    fun achievements(context: Context, role: String): List<Achievement> {
        val p = prefs(context)
        val now = System.currentTimeMillis()
        val appMs = p.getLong("app_total_ms", 0L) + (now - p.getLong(APP_START, now)).coerceAtLeast(0L)
        val overlayMs = p.getLong("overlay_total_ms", 0L) + (now - p.getLong(OVERLAY_START, now)).coerceAtLeast(0L)
        val launches = p.getInt("launch_count", 0)
        fun format(ms: Long) = String.format(java.util.Locale.getDefault(), "%.1f h", ms / 3_600_000.0)
        return listOf(
            Achievement("Primeiro acesso", "Você abriu o Bombi pela primeira vez.", "trophy", launches >= 1, "$launches/1 acesso"),
            Achievement("Explorador", "Use o aplicativo por 1 hora no total.", "compass", appMs >= 3_600_000L, "${format(appMs)} / 1,0 h"),
            Achievement("Companheiro fiel", "Acumule 10 horas de uso do aplicativo.", "heart", appMs >= 36_000_000L, "${format(appMs)} / 10 h"),
            Achievement("Bombi ativo", "Mantenha a janela do Bombi ativa por 1 hora no total.", "paw", overlayMs >= 3_600_000L, "${format(overlayMs)} / 1,0 h"),
            Achievement("Janela veterana", "Acumule 10 horas com a janela do Bombi ativa.", "shield", overlayMs >= 36_000_000L, "${format(overlayMs)} / 10 h"),
            Achievement("Conquista de dono", "Acesso especial de proprietário/administrador.", "crown", role == "creator_admin", if (role == "creator_admin") "Desbloqueada por cargo" else "Disponível para o proprietário"),
            Achievement("Visitante frequente", "Abra o Bombi em cinco sessões diferentes.", "calendar", launches >= 5, "$launches/5 sessões"),
            Achievement("Presença constante", "Acumule 24 horas de uso do aplicativo.", "sun", appMs >= 86_400_000L, "${format(appMs)} / 24 h"),
            Achievement("Bombi companheiro", "Mantenha a janela ativa por 24 horas no total.", "clock", overlayMs >= 86_400_000L, "${format(overlayMs)} / 24 h"),
            Achievement("Colecionador de temas", "Visite a loja de temas.", "palette", p.getBoolean("achievement_store_visited", false), if (p.getBoolean("achievement_store_visited", false)) "Loja visitada" else "Visite a loja")
        )
    }
}
