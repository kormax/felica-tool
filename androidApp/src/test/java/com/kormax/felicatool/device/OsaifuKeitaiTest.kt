package com.kormax.felicatool.device

import com.kormax.felicatool.device.android.BuildInfo
import com.kormax.felicatool.device.android.OmapiInfo
import com.kormax.felicatool.device.android.SecureElementReader
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OsaifuKeitaiTest {
    private val firstReader = OmapiInfo.Available(listOf(SecureElementReader("eSE1", null)))

    @Test
    fun pixelModelCodeRestrictions() = runBlocking {
        val configuration = "00000011,eSE1\n00000014,content://provider"
        val pixel = buildInfo("Google", model = "Pixel 9a", sku = "GTF7P")
        suspend fun detect(build: BuildInfo, ese: Boolean = true) =
            fakeAndroid(
                    build,
                    eseDeclared = ese,
                    felicaConfiguration = configuration,
                    states = flowOf(firstReader),
                )
                .detectDevice()
                .single()

        val blocked = detect(pixel)
        assertEquals(OsaifuKeitaiStatus.BLOCKED_MODEL_CODE, blocked.osaifuKeitai.status)
        assertEquals("GTF7P", blocked.modelCode)
        val generic = detect(buildInfo())
        assertEquals(OsaifuKeitaiStatus.SUPPORTED, generic.osaifuKeitai.status)
        assertNull(generic.modelCode)
        val fallback = detect(pixel.copy(sku = "unknown", odmSku = "G020N"))
        assertEquals("G020N", fallback.modelCode)
        assertEquals(OsaifuKeitaiStatus.SUPPORTED, fallback.osaifuKeitai.status)
        val preferred = detect(pixel.copy(odmSku = "G020N"))
        assertEquals("GTF7P", preferred.modelCode)
        assertEquals(OsaifuKeitaiStatus.BLOCKED_MODEL_CODE, preferred.osaifuKeitai.status)
    }

    @Test
    fun pixelConfigurationWithoutLocationCheck() = runBlocking {
        val pixel = buildInfo("Google", model = "Pixel 9a", sku = "GTF7P")
        val device =
            fakeAndroid(pixel, felicaConfiguration = "00000011,eSE1", states = flowOf(firstReader))
                .detectDevice()
                .single()
        assertEquals(OsaifuKeitaiStatus.SUPPORTED, device.osaifuKeitai.status)
        assertEquals("GTF7P", device.modelCode)
    }

    @Test
    fun firstCommonConfigWithValidEntries() {
        fun configuration(vararg files: Pair<String, String?>) =
            OsaifuKeitai.configuration(
                files.associate { (path, text) -> path to text?.encodeToByteArray() },
            )

        assertNull(configuration())
        assertEquals(emptyMap<String, String>(), configuration("/etc/felica/mfm.cfg" to "1,2"))
        assertEquals(emptyMap<String, String>(), configuration("/etc/felica/common.cfg" to null))
        assertEquals(
            mapOf("00000011" to "eSE1"),
            configuration(
                "/product/etc/felica/common.cfg" to "# empty",
                "/vendor/etc/felica/common.cfg" to "00000011, eSE1\n",
                "/etc/felica/common.cfg" to "00000011,SIM1",
            ),
        )
    }
}
