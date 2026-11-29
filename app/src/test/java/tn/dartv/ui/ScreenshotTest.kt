package tn.dartv.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ApplicationProvider
import androidx.tv.material3.MaterialTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tn.dartv.AppViewModel
import tn.dartv.data.Category
import tn.dartv.data.Channel
import tn.dartv.data.EpgEntry

/** Captures d'écran avec des chaînes d'exemple (aucun vrai compte). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-xhdpi", sdk = [34])
class ScreenshotTest {
    @get:Rule val rule = createComposeRule()

    private fun sampleVm(): AppViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences("dartv", 0).edit().clear().commit()
        val vm = AppViewModel(app)
        val cats = listOf(
            "FR | INFO", "FR | SPORTS", "FR | CINÉMA", "TN | INFO", "TN | SPORT", "AR | FILMS",
            "FR | GÉNÉRALISTES", "FR | ENFANTS", "UK | SPORTS", "DE | NEWS", "IT | CINEMA", "ES | GENERAL",
        ).mapIndexed { i, n -> Category("$i", n) }
        val names = mapOf(
            "0" to listOf("BFM TV", "CNews", "franceinfo", "LCI", "France 24", "Euronews"),
            "1" to listOf("beIN Sports 1", "beIN Sports 2", "RMC Sport 1", "Canal+ Sport", "Eurosport 1", "L'Équipe"),
            "2" to listOf("Canal+ Cinéma", "OCS Max", "Ciné+ Premier", "TCM Cinéma", "Paramount Channel"),
            "3" to listOf("Wataniya 1", "Mosaïque FM TV", "Diwan FM", "Telvza TV"),
            "4" to listOf("Wataniya Sport", "Ettounsiya Sport", "beIN Sports AR"),
            "5" to listOf("MBC 2", "MBC Max", "Rotana Cinema", "Rotana Classic"),
        )
        var id = 1
        val streams = cats.flatMap { c ->
            (names[c.id] ?: listOf("Chaîne A", "Chaîne B", "Chaîne C")).map { n ->
                Channel(id, id, n, null, c.id).also { id++ }
            }
        }
        vm.applyData(cats, streams)
        vm.screen = tn.dartv.Screen.Home
        listOf(1, 7, 8, 17, 18).forEach { vm.toggleFavorite(it) }
        return vm
    }

    @Test fun accueil() {
        val vm = sampleVm()
        rule.setContent { DarTvApp(vm) }
        rule.onAllNodes(hasClickAction())[7].requestFocus() // 2e carte de la 1re rangée
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("../captures/1-accueil.png")
    }

    @Test fun sport() {
        val vm = sampleVm()
        vm.selectedTab = tn.dartv.Tab.SPORT
        rule.setContent { DarTvApp(vm) }
        rule.onAllNodes(hasClickAction())[6].requestFocus()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("../captures/2-sport.png")
    }

    @Test fun reglages() {
        val vm = sampleVm()
        vm.selectedTab = tn.dartv.Tab.SETTINGS
        rule.setContent { DarTvApp(vm) }
        rule.onRoot().captureRoboImage("../captures/5-reglages.png")
    }

    @Test fun gererGroupes() {
        val vm = sampleVm()
        vm.openGroups()
        rule.setContent { DarTvApp(vm) }
        rule.onRoot().captureRoboImage("../captures/3-gerer-groupes.png")
    }

    @Test fun guide() {
        val vm = sampleVm()
        val now = System.currentTimeMillis()
        val h = 3_600_000L
        val base = now / (30 * 60_000L) * (30 * 60_000L)
        fun e(t: String, a: Double, b: Double, d: String = "") = EpgEntry(t, base + (a * h).toLong(), base + (b * h).toLong(), d)
        vm.epgCache[1] = listOf(e("Le Journal", -0.5, 0.75, "Toute l'actualité en direct."), e("Grand angle", 0.75, 2.0), e("Le débat", 2.0, 3.5))
        vm.epgCache[2] = listOf(e("L'Heure des pros", -0.25, 1.5), e("Soir Info", 1.5, 3.0))
        vm.epgCache[3] = listOf(e("Journal de 20 h", -0.5, 0.5), e("Les informés", 0.5, 1.5), e("Météo", 1.5, 1.75), e("Nuit info", 1.75, 4.0))
        vm.epgCache[4] = listOf(e("LCI Midi", -1.0, 1.0), e("24h Pujadas", 1.0, 3.0))
        vm.epgCache[5] = emptyList()
        vm.selectedTab = tn.dartv.Tab.GUIDE
        rule.setContent { DarTvApp(vm) }
        rule.waitForIdle()
        Thread.sleep(400)
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().size.let { n ->
            // Tabs (7) + 3 listes + recherche → on vise la 1re ligne de la grille.
            rule.onAllNodes(hasClickAction())[minOf(10, n - 1)].requestFocus()
        }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("../captures/7-guide.png")
    }

    @Test fun telecommandeQr() {
        val vm = sampleVm()
        vm.remoteUrl = "http://192.168.1.25:8080"
        vm.openRemoteInfo()
        rule.setContent { DarTvApp(vm) }
        rule.onRoot().captureRoboImage("../captures/10-telecommande-qr.png")
    }

    @Test fun connexionAvecQr() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences("dartv", 0).edit().clear().commit()
        val vm = AppViewModel(app)
        vm.remoteUrl = "http://192.168.1.25:8080"
        rule.setContent { DarTvApp(vm) }
        rule.onRoot().captureRoboImage("../captures/0-connexion.png")
    }

    @Test fun modeDeveloppeur() {
        val vm = sampleVm()
        vm.openSystemCheck()
        rule.setContent { DarTvApp(vm) }
        rule.onRoot().captureRoboImage("../captures/9-mode-developpeur.png")
    }

    @Test fun diagnostic() {
        val vm = sampleVm()
        tn.dartv.data.DiagLog.info("Liste mise à jour : 46 chaînes, 12 groupes en 2140 ms")
        tn.dartv.data.DiagLog.info("« beIN Sports 1 » démarrée en 1320 ms (TS)")
        tn.dartv.data.DiagLog.error("« MBC Max » TS : ERROR_CODE_IO_BAD_HTTP_STATUS → essai autre format")
        tn.dartv.data.DiagLog.info("« MBC Max » démarrée en 2210 ms (M3U8)")
        vm.openDiagnostic()
        rule.setContent { DarTvApp(vm) }
        rule.onRoot().captureRoboImage("../captures/6-diagnostic.png")
    }

    @Test fun lecture() {
        val now = System.currentTimeMillis()
        rule.setContent {
            MaterialTheme {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.linearGradient(listOf(Color(0xFF1B5E20), Color(0xFF2E7D32), Color(0xFF0D3B12))),
                    ),
                ) {
                    Overlay(
                        number = 1, total = 6, name = "beIN Sports 1", icon = null, favorite = true,
                        epg = listOf(
                            EpgEntry("Ligue 1 : PSG – OM", now - 1_800_000, now + 3_600_000),
                            EpgEntry("Le Club : après-match", now + 3_600_000, now + 7_200_000),
                        ),
                        tech = "Réel : 3840×2160 (4K) · 50 i/s · HEVC      Débit : 14,8 Mb/s",
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
        rule.onRoot().captureRoboImage("../captures/4-lecture.png")
    }

}
