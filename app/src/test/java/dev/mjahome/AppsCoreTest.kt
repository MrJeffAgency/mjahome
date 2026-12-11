package dev.mjahome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppsCoreTest {
    @Test fun parsesCatalogSizeLabels() {
        assertEquals(943718400L, AppsCore.sizeBytes("≈ 900 MB"))
        assertEquals(1288490188L, AppsCore.sizeBytes("1.2 GB"))
        assertEquals(524288L, AppsCore.sizeBytes("512 KB"))
        assertEquals(2199023255552L, AppsCore.sizeBytes("2 TB"))
        assertEquals(536870912L, AppsCore.sizeBytes("512 MB"))
        assertEquals(1073741824L, AppsCore.sizeBytes("1024 MB"))
    }

    @Test fun acceptsLowercaseUnitsAndDecimalCommas() {
        assertEquals(943718400L, AppsCore.sizeBytes("900 mb"))
        assertEquals(1610612736L, AppsCore.sizeBytes("1,5 GB"))
        assertEquals(1024L, AppsCore.sizeBytes("1 kb"))
    }

    @Test fun ignoresLabelsWithoutASize() {
        assertNull(AppsCore.sizeBytes(null))
        assertNull(AppsCore.sizeBytes(""))
        assertNull(AppsCore.sizeBytes("Small"))
        assertNull(AppsCore.sizeBytes("900"))
        assertNull(AppsCore.sizeBytes("≈ MB"))
    }

    @Test fun everyCatalogEntryHasAParsableSize() {
        val file = listOf(File("src/main/assets/apps.json"), File("app/src/main/assets/apps.json")).first(File::isFile)
        for (app in Apps.parse(file.readText())) {
            val bytes = app.sizeBytes
            assertTrue("${app.id} has no size in \"${app.size}\"", bytes != null && bytes > 0)
        }
    }

    @Test fun installNeedsHeadroomOverTheSettledSize() {
        val homeAssistant = 900L shl 20
        assertEquals(homeAssistant + homeAssistant / 5, AppsCore.neededFreeBytes(homeAssistant))
        // Small apps are dominated by fixed overhead, so 128 MB is the floor.
        assertEquals((10L shl 20) + (128L shl 20), AppsCore.neededFreeBytes(10L shl 20))
        assertEquals(128L shl 20, AppsCore.neededFreeBytes(0))
    }

    @Test fun refusalMessageNamesTheAppAndBothSizes() {
        val message = AppsCore.notEnoughSpace("Home Assistant", 1080L shl 20, 320L shl 20)
        assertTrue(message, message.contains("Home Assistant"))
        assertTrue(message, message.contains("1.1 GB"))
        assertTrue(message, message.contains("320 MB"))
        assertTrue(message, message.contains("Free up space"))
    }

    @Test fun formatsByteSizesForLogs() {
        assertEquals("999 B", AppsCore.formatBytes(999))
        assertEquals("1 KB", AppsCore.formatBytes(1024))
        assertEquals("512 KB", AppsCore.formatBytes(512L shl 10))
        assertEquals("900 MB", AppsCore.formatBytes(900L shl 20))
        assertEquals("1.0 GB", AppsCore.formatBytes(1L shl 30))
        assertEquals("1.1 GB", AppsCore.formatBytes(1181116006L))
    }

    @Rule @JvmField val tmp = TemporaryFolder()

    @Test fun countsBytesReclaimedByReplacingAVenv() {
        assertEquals(0L, AppsCore.directoryBytes(File(tmp.root, "missing")))
        val venv = tmp.newFolder("venv")
        File(venv, "lib/python3.14").mkdirs()
        File(venv, "lib/python3.14/module.py").writeBytes(ByteArray(4096))
        File(venv, "bin").mkdirs()
        File(venv, "bin/hass").writeBytes(ByteArray(1024))
        assertEquals(5120L, AppsCore.directoryBytes(venv))
    }
}
