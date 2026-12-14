package com.adsbanner.clean.update

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class ReleaseCatalogTest {
    @Test fun interruptedChecksDoNotRequestTheAlternateSource() {
        val requests = mutableListOf<String>()
        val http = ReleaseHttp({ url ->
            requests += url.host
            Thread.currentThread().interrupt()
            throw IOException("请求已中断")
        })
        try {
            assertThrows(java.io.InterruptedIOException::class.java) {
                ReleaseCatalog(http).check("3.2.5", ReleaseSource.GITEE)
            }
            assertEquals(listOf("gitee.com"), requests)
        } finally {
            Thread.interrupted()
        }
    }

    @Test fun networkCountryTakesPriorityOverCarrierAndTimeZone() {
        assertEquals(ReleaseSource.GITEE, UpdateNetwork.sourceFor("CN", "us", "America/Los_Angeles"))
        assertEquals(ReleaseSource.GITHUB, UpdateNetwork.sourceFor("DE", "cn", "Asia/Shanghai"))
        assertEquals(ReleaseSource.GITHUB, UpdateNetwork.sourceFor("HK", "cn", "Asia/Shanghai"))
        assertEquals(ReleaseSource.GITEE, UpdateNetwork.sourceFor(null, "cn", "UTC"))
        assertEquals(ReleaseSource.GITEE, UpdateNetwork.sourceFor("XX", "", "Asia/Shanghai"))
        assertEquals(ReleaseSource.GITHUB, UpdateNetwork.sourceFor(null, null, "UTC"))
    }

    @Test fun aUsablePreferredReleaseDoesNotContactTheOtherProvider() {
        for (preferred in ReleaseSource.entries) {
            val calls = mutableListOf<String>()
            val http = ReleaseHttp({ url ->
                calls += url.toString()
                FakeReleaseConnection(url, payload = { release("v3.1.9", preferred).byteInputStream() })
            })
            val result = ReleaseCatalog(http).check("3.1.8", preferred) as ReleaseCatalog.Result.New
            assertEquals(listOf("${preferred.api}/releases/latest"), calls)
            assertEquals(preferred, result.asset.source)
            assertEquals("3.1.9", result.version)
            assertEquals(if (preferred == ReleaseSource.GITEE) 0L else 2048L, result.asset.size)
        }
    }

    @Test fun missingReleaseMissingAssetAndOlderMirrorAllFallBackToGithub() {
        for (gitee in listOf(null, release("v3.1.9", ReleaseSource.GITEE, withAsset = false),
            release("v3.1.8", ReleaseSource.GITEE))) {
            val calls = mutableListOf<String>()
            val http = ReleaseHttp({ url ->
                calls += url.host
                if (url.host == "gitee.com" && gitee == null) FakeReleaseConnection(url, 404)
                else FakeReleaseConnection(url, payload = {
                    (if (url.host == "gitee.com") checkNotNull(gitee) else release("v3.1.9", ReleaseSource.GITHUB))
                        .byteInputStream()
                })
            })
            val result = ReleaseCatalog(http).check("3.1.8", ReleaseSource.GITEE) as ReleaseCatalog.Result.New
            assertEquals(ReleaseSource.GITHUB, result.asset.source)
            assertEquals(listOf("gitee.com", "api.github.com"), calls)
        }
    }

    @Test fun aGithubTimeoutFallsBackToGiteeWithoutRetryingMetadataFirst() {
        val calls = mutableListOf<String>()
        val http = ReleaseHttp({ url ->
            calls += url.host
            if (url.host == "api.github.com") throw SocketTimeoutException()
            FakeReleaseConnection(url, payload = { release("v3.1.9", ReleaseSource.GITEE).byteInputStream() })
        })
        val result = ReleaseCatalog(http).check("3.1.8", ReleaseSource.GITHUB) as ReleaseCatalog.Result.New
        assertEquals(ReleaseSource.GITEE, result.asset.source)
        assertEquals(listOf("api.github.com", "gitee.com"), calls)
    }

    @Test fun advertisedButUnavailableUpdatesDoNotReportCurrent() {
        val http = ReleaseHttp({ url ->
            val tag = if (url.host == "gitee.com") "v3.1.9" else "v3.1.8"
            FakeReleaseConnection(url, payload = { release(tag, ReleaseSource.GITEE, withAsset = false).byteInputStream() })
        })
        assertTrue(ReleaseCatalog(http).check("3.1.8", ReleaseSource.GITEE) is ReleaseCatalog.Result.Failed)
    }

    @Test fun aLaggingMirrorAndAnUnavailablePeerCannotConfirmTheLatestVersion() {
        val http = ReleaseHttp({ url ->
            if (url.host == "gitee.com")
                FakeReleaseConnection(url, payload = { release("v3.1.8", ReleaseSource.GITEE).byteInputStream() })
            else throw SocketTimeoutException()
        })
        assertTrue(ReleaseCatalog(http).check("3.1.9", ReleaseSource.GITEE) is ReleaseCatalog.Result.Failed)
    }

    @Test fun twoOlderReleasesDoNotOfferADowngrade() {
        val http = ReleaseHttp({ url ->
            FakeReleaseConnection(url, payload = { release("v3.1.8", ReleaseSource.GITEE).byteInputStream() })
        })
        assertSame(ReleaseCatalog.Result.Current, ReleaseCatalog(http).check("3.1.9", ReleaseSource.GITEE))
    }

    @Test fun reportsTheMissingApkWhenOnlyTheAlternateSourceAdvertisesAnUpdate() {
        val http = ReleaseHttp({ url ->
            if (url.host == "gitee.com") throw SocketTimeoutException()
            FakeReleaseConnection(url, payload = {
                release("v3.1.9", ReleaseSource.GITHUB, withAsset = false).byteInputStream()
            })
        })
        assertEquals(ReleaseCatalog.Result.Failed("该版本没有提供安装包"),
            ReleaseCatalog(http).check("3.1.8", ReleaseSource.GITEE))
    }

    @Test fun aDownloadFallbackRequestsOnlyTheSelectedTag() {
        val requests = mutableListOf<String>()
        val http = ReleaseHttp({ url ->
            requests += url.toString()
            FakeReleaseConnection(url, payload = { release("v3.2.0", ReleaseSource.GITEE).byteInputStream() })
        })
        assertThrows(IOException::class.java) {
            ReleaseCatalog(http).assetForTag(ReleaseSource.GITEE, "v3.1.9", ReleaseHttp.Cancellation())
        }
        assertEquals(listOf("${ReleaseSource.GITEE.api}/releases/tags/v3.1.9"), requests)
    }

    private fun release(tag: String, source: ReleaseSource, withAsset: Boolean = true): String {
        val filename = "AdsBanner-release-v-${tag.removePrefix("v").replace('.', '-')}.apk"
        val asset = JSONObject().put("name", filename)
            .put("browser_download_url", "${source.website}/releases/download/$tag/$filename")
        if (source == ReleaseSource.GITHUB) {
            asset.put("id", 12).put("size", 2048).put("digest", "sha256:${"a".repeat(64)}")
        }
        val assets = JSONArray()
        if (withAsset) assets.put(asset)
        return JSONObject().put("tag_name", tag).put("body", "更新说明").put("assets", assets).toString()
    }
}
