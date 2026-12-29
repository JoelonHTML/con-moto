package nl.joelnieuwkoop.bladmuziek

import org.junit.Assert.*
import org.junit.Test

class UpdaterTest {
    private fun json(url: String, extra: String = "") = """{"tag_name":"v1.3","body":" Nieuw \n","draft":false,"prerelease":false,"assets":[{"name":"notities.txt","browser_download_url":"https://github.com/$REPO/releases/download/v1.3/notities.txt","size":3},{"name":"con-moto-1.3.apk","browser_download_url":"$url","size":1234$extra}]}"""
    private val good = "https://github.com/$REPO/releases/download/v1.3/con-moto-1.3.apk"

    @Test fun `leest de laatste versie`() = assertEquals(Release("1.3", "Nieuw", good, 1234, "abc"), Release.parse(json(good, ""","digest":"sha256:abc"""")))
    @Test fun `zonder controlegetal mag ook`() = assertNull(Release.parse(json(good, ""","digest":null"""))!!.sha256)
    @Test fun `alleen bestanden uit de eigen repo`() {
        assertNull(Release.parse(json("https://example.com/con-moto.apk"))); assertNull(Release.parse(json("http://github.com/$REPO/releases/download/v1.3/a.apk")))
        assertNull(Release.parse(json(good).replace("\"prerelease\":false", "\"prerelease\":true")))
    }
    @Test fun `versies vergelijken op getal`() {
        assertTrue(Release.newer("1.10", "1.9")); assertTrue(Release.newer("2", "1.9.9")); assertTrue(Release.newer("1.2.1", "1.2"))
        assertFalse(Release.newer("1.2", "1.2")); assertFalse(Release.newer("1.2", "1.2.0")); assertFalse(Release.newer("1.1", "1.2")); assertFalse(Release.newer("nieuw", "1.2"))
    }
}
