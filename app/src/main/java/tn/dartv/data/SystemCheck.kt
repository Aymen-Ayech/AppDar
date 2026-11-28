package tn.dartv.data

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import android.provider.Settings

/**
 * Bilan « pourquoi le mode développeur ne s'active pas ? ».
 * Lecture seule : n'utilise que des API publiques, ne modifie rien sur la box.
 */
object SystemCheck {

    data class Item(val label: String, val value: String, val problem: Boolean = false)
    data class Report(val items: List<Item>, val verdict: String)

    private fun global(ctx: Context, key: String): Int? =
        runCatching { Settings.Global.getInt(ctx.contentResolver, key) }.getOrNull()

    fun run(ctx: Context): Report {
        val um = ctx.getSystemService(Context.USER_SERVICE) as UserManager
        val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val pm = ctx.packageManager

        val devEnabled = global(ctx, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED) == 1
        val adbEnabled = global(ctx, Settings.Global.ADB_ENABLED) == 1
        val debugRestricted = um.hasUserRestriction(UserManager.DISALLOW_DEBUGGING_FEATURES)
        val unknownRestricted = um.hasUserRestriction(UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
        val systemUser = runCatching { um.isSystemUser }.getOrDefault(true)
        val demoMode = global(ctx, "device_demo_mode") == 1
        val admins = runCatching { dpm.activeAdmins.orEmpty().map { it.packageName }.distinct() }.getOrDefault(emptyList())
        val owners = admins.filter { runCatching { dpm.isDeviceOwnerApp(it) }.getOrDefault(false) }
        val devScreenExists = pm.resolveActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), 0) != null

        val items = listOf(
            Item("Options développeur", if (devEnabled) "ACTIVÉES" else "désactivées"),
            Item("Débogage USB", if (adbEnabled) "activé" else "désactivé"),
            Item("Restriction « débogage »", if (debugRestricted) "OUI : bloqué par le système" else "non", debugRestricted),
            Item("Restriction « sources inconnues »", if (unknownRestricted) "OUI" else "non", unknownRestricted),
            Item("Profil principal", if (systemUser) "oui" else "NON (profil secondaire)", !systemUser),
            Item("Mode démo / magasin", if (demoMode) "OUI" else "non", demoMode),
            Item(
                "Gestion de l'appareil",
                when {
                    owners.isNotEmpty() -> "géré par ${owners.joinToString()}"
                    admins.isNotEmpty() -> "administrateurs : ${admins.joinToString()}"
                    else -> "aucune"
                },
                owners.isNotEmpty(),
            ),
            Item("Écran développeur présent", if (devScreenExists) "oui" else "NON (retiré par le fabricant)", !devScreenExists),
            Item("Système", "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · ${Build.TYPE}"),
            Item("Version", Build.DISPLAY),
        )

        val verdict = when {
            devEnabled && !adbEnabled -> "Les options développeur sont activées, mais le débogage USB est désactivé. Sur cette box, l'activer fait planter le système : utilisez plutôt « Contrôle de la box » (Réglages DarTV)."
            devEnabled -> "Le mode développeur et le débogage USB sont activés."
            debugRestricted -> "Une restriction du système interdit le débogage (contrôle parental, Family Link ou appareil géré). C'est ce qui bloque les 7 appuis."
            owners.isNotEmpty() -> "La box est gérée par une application d'entreprise (${owners.joinToString()}) qui peut bloquer le mode développeur."
            !systemUser -> "Vous n'êtes pas sur le profil principal : seul le propriétaire peut activer le mode développeur."
            demoMode -> "La box est en mode démo / magasin, ce qui bloque les réglages avancés."
            !devScreenExists -> "Xiaomi a retiré l'écran des options développeur sur cette version : il ne peut pas être activé normalement."
            else -> "Aucun blocage détecté. Essayez « Ouvrir À propos » puis 7 appuis rapides sur « Build Android TV », ou le bouton « Ouvrir les options développeur »."
        }
        return Report(items, verdict)
    }

    fun openDeveloperSettings(ctx: Context): Boolean = open(ctx, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
    fun openAbout(ctx: Context): Boolean = open(ctx, Settings.ACTION_DEVICE_INFO_SETTINGS)
    fun openAccessibility(ctx: Context): Boolean = open(ctx, Settings.ACTION_ACCESSIBILITY_SETTINGS)

    private fun open(ctx: Context, action: String): Boolean = runCatching {
        ctx.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrElse {
        DiagLog.error("Impossible d'ouvrir l'écran système ($action)")
        false
    }
}
