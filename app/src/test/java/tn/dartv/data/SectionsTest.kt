package tn.dartv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SectionsTest {
    private fun section(key: String) = Sections.all.first { it.key == key }

    private var nextId = 1
    private fun ch(name: String, cat: String) = Channel(nextId++, nextId, name, null, cat)

    @Test fun keyDropsPrefixAndQualityTags() {
        assertEquals("CANAL+ SPORT 1", Sections.channelKey("VIP: CANAL+ SPORT 1 ᴴᴰ"))
        assertEquals("BEIN SPORTS 1", Sections.channelKey("AR: beIN SPORTS 1 ⁴ᴷ"))
        assertEquals("TF1", Sections.channelKey("FR: TF1 FHD"))
        assertEquals(Sections.channelKey("FR: TF1 HD"), Sections.channelKey("FR| TF1 ᴿᴬᵂ"))
    }

    @Test fun prefixIsNotAQualityAndBallSpellingMerges() {
        assertEquals(2, Sections.qualityScore("8K: beIN SP⚽RTS 1 SD"))
        assertEquals(Sections.channelKey("AR: beIN SPORTS 1 HD"), Sections.channelKey("8K: beIN SP⚽RTS 1 SD"))
        assertEquals(Sections.channelKey("AR: beIN SPORTS 1 HD"), Sections.channelKey("8K: beIN SP⚽️RTS 1 SD"))
    }

    @Test fun separatorsAreSkipped() {
        assertTrue(Sections.isSeparator("######## SPORTS FR ########"))
        assertFalse(Sections.isSeparator("FR: TF1 HD"))
    }

    @Test fun groupNamesWithAccentsAndSuperscriptsMatch() {
        assertTrue(Sections.covers("FR| GÉNÉRAL HD/4K"))
        assertTrue(Sections.covers("FR| FRANCE SPORT ⱽᴵᴾ ᴿᴬᵂ"))
        assertTrue(Sections.covers("AR| BEIN SPORTS ᴺᴹ ⚽"))
        assertTrue(Sections.covers("AR| TUNISIA 4K ▶ تونس"))
        assertTrue(Sections.covers("AR| KIDS 4K ▶ أطفال"))
        assertTrue(Sections.covers("FR| 24/7 BEIN CINEMA ᴿᴬᵂ"))
        assertTrue(Sections.covers("AR| BEIN ENTERTAINMENT 4K ▶ الترفيهية"))
        // Rangé seulement par extrait (Canal+) ou pas du tout : reste dans « Plus ».
        assertFalse(Sections.covers("FR| FRANCE ⱽᴵᴾ ᴿᴬᵂ"))
        assertFalse(Sections.covers("AR| TUNISIA +6H USA ⎋"))
        assertFalse(Sections.covers("AFR| CANAL+ VIP HD/4K"))
        assertFalse(Sections.covers("UK| SPORTS"))
    }

    @Test fun keepsOneVersionPerChannelBestQualityFirstPlace() {
        val cats = listOf(Category("a", "AR| BEIN SPORTS ᴮᴱ ⚽"), Category("b", "AR| BEIN SPORTS ⁸ᴷ & ᴴᴰ ⚽"))
        val sd = ch("BE: beIN SPORTS 1 SD", "a")
        val other = ch("BE: beIN SPORTS 2 HD", "a")
        val k4 = ch("8K: beIN SPORTS 1 4K", "b")
        val hevc = ch("8K: beIN SPORTS 1 4K HEVC", "b")
        val rows = Sections.build(section("s_ar_sport"), cats, mapOf("a" to listOf(sd, other), "b" to listOf(k4, hevc)), emptySet())
        assertEquals(listOf(k4, other), rows)
    }

    @Test fun groupQualityCountsWhenNameHasNone() {
        val cats = listOf(Category("lq", "AR| NEWS LQ ▼"), Category("hq", "AR| NEWS 4K ▶"))
        val low = ch("AR: AL ARABIYA", "lq")
        val high = ch("AR: AL ARABIYA", "hq")
        val rows = Sections.build(section("s_ar_news"), cats, mapOf("lq" to listOf(low), "hq" to listOf(high)), emptySet())
        assertEquals(listOf(high), rows)
    }

    @Test fun hiddenWholeGroupsAreSkippedButExtractsAreNot() {
        val cats = listOf(Category("g", "FR| GÉNÉRAL HD/4K"), Category("v", "FR| FRANCE ⱽᴵᴾ ᴿᴬᵂ"))
        val tf1 = ch("FR: TF1 HD", "g")
        val canalG = ch("FR: CANAL+ HD", "g")
        val canalV = ch("VIP: CANAL+ SPORT 360", "v")
        val m6 = ch("VIP: M6", "v")
        val data = mapOf("g" to listOf(tf1, canalG), "v" to listOf(canalV, m6))
        assertEquals(emptyList<Channel>(), Sections.build(section("s_fr_general"), cats, data, setOf("g")))
        assertEquals(listOf(canalG, canalV), Sections.build(section("s_canal"), cats, data, setOf("g", "v")))
    }

    @Test fun tunisiaSkipsTimeShiftedGroup() {
        val cats = listOf(Category("t", "AR| TUNISIA 4K ▶ تونس"), Category("u", "AR| TUNISIA +6H USA ⎋"))
        val hannibal = ch("TN: HANNIBAL TV", "t")
        val late = ch("TN: NESSMA +6H", "u")
        val rows = Sections.build(section("s_tn"), cats, mapOf("t" to listOf(hannibal), "u" to listOf(late)), emptySet())
        assertEquals(listOf(hannibal), rows)
    }

    @Test fun kidsArabPicksSpacetoonFromStc() {
        val cats = listOf(Category("k", "AR| KIDS 4K ▶ أطفال"), Category("s", "AR| STC EXCLUSIVE ᴴᴰ"))
        val toyor = ch("AR: TOYOR AL JANNAH", "k")
        val space = ch("AR: SPACETOON HD", "s")
        val news = ch("AR: SKY NEWS ARABIA", "s")
        val rows = Sections.build(section("s_ar_kids"), cats, mapOf("k" to listOf(toyor), "s" to listOf(space, news)), emptySet())
        assertEquals(listOf(toyor, space), rows)
    }

    @Test fun homeOrderMatchesTheAgreedLayout() {
        assertEquals(
            listOf(
                "Général France", "Sport France", "Enfants France", "Canal+", "Sport arabe", "Tunisie",
                "Enfants arabe", "Films France", "Films arabe", "Info arabe", "Divertissement arabe", "Documentaires",
            ),
            Sections.all.map { it.title },
        )
    }
}
