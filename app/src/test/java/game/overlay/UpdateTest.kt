package game.overlay

import java.net.URL
import org.junit.Assert.*
import org.junit.Test

class UpdateTest {
    private val tag = "v0.1.10"
    private val name = "Statix-0.1.10.apk"
    private val address = "$GITHUB_URL/releases/download/$tag/$name"
    private val digest = "sha256:" + "ab".repeat(32)

    private fun reject(call: () -> Unit) {
        assertThrows(IllegalArgumentException::class.java) { call() }
    }

    @Test
    fun numericVersionOrder() {
        assertTrue(compareVersions("v0.1.10", "0.1.9") > 0)
        assertTrue(compareVersions("0.9.30", "1.0.0") < 0)
        assertEquals(0, compareVersions("v0.1.5", "0.1.5"))
        assertTrue(compareVersions("0.1.4", "0.1.5") < 0)
    }

    @Test
    fun rejectUnstableOrMalformedVersions() {
        for (v in
            listOf(
                "0.1.6-beta",
                "master",
                "v0.1.7/other",
                "0.1",
                "0.2.1+build",
                "0.02.1",
                "0.9999999999.1",
            )) {
            reject { compareVersions(v, "0.1.5") }
        }
    }

    @Test
    fun stableApkOnly() {
        val item = releaseAsset(tag, name, address, 100, digest, 42)
        assertEquals("0.1.10", item.version)
        assertEquals(100L, item.bytes)
        assertEquals(digest.drop(7), item.sha)
        reject { releaseAsset(tag, name, address.replace("xttai", "fork"), 100, digest, 42) }
        reject { releaseAsset(tag, name, address + "?next=x", 100, digest, 42) }
        reject { releaseAsset(tag, name + "x", address, 100, digest, 42) }
        reject { releaseAsset("v0.1.11", name, address, 100, digest, 42) }
        reject { releaseAsset(tag, name, address, 0, digest, 42) }
        reject { releaseAsset(tag, name, address, MAX_APK + 1, digest, 42) }
        reject { releaseAsset(tag, name, address, 100, "", 42) }
        reject { releaseAsset(tag, name, address, 100, digest.dropLast(1), 42) }
    }

    @Test
    fun onlyAllowTrustedHttpsRedirects() {
        for (u in
            listOf(
                "http://github.com/",
                "https://github.com.example.org/",
                "https://github.com:444/a",
                "https://example.org@github.com/file",
                "file:///tmp/foo",
                "https://anything.githubusercontent.com/",
            )) assertFalse(allowedAssetUrl(URL(u)))
        assertTrue(allowedAssetUrl(URL(address)))
        assertTrue(
            allowedAssetUrl(URL("https://release-assets.githubusercontent.com/a?signature=x"))
        )
    }

    @Test
    fun shellLayerArgumentIsSingleDataArgument() {
        assertFalse(validLayer("--list"))
        assertFalse(validLayer("x\nother"))
        assertFalse(validLayer("x".repeat(1025)))
        assertTrue(validLayer("SurfaceView[com.example/.Game](BLAST)#128"))
    }

    @Test
    fun preventDowngradeAndSubstitution() {
        fun valid(
            name: String = "game.overlay",
            version: String = "0.1.6",
            code: Long = 10,
            signed: Boolean = true,
            expected: String = "0.1.6",
        ) = validUpgrade("game.overlay", "0.1.5", 9, expected, name, version, code, signed)
        assertTrue(valid())
        assertFalse(valid(signed = false))
        assertFalse(valid(name = "other.package"))
        assertFalse(valid(code = 9))
        assertFalse(valid(code = 8))
        assertFalse(valid(version = "0.1.7"))
        assertFalse(valid(version = "0.1.4", expected = "0.1.4"))
    }
}
