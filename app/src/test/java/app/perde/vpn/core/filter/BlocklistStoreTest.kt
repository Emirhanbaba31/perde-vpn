package app.perde.vpn.core.filter

import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class BlocklistStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val listSpec = Blocklist(
        tur = 1,
        ad = "test-list",
        adres = "https://example.test/list.txt",
        enAz = 3,
    )

    private fun storeWith(dir: File, handler: (Request) -> Response): BlocklistStore {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()
        return BlocklistStore(
            klasor = dir,
            client = client,
            listeler = { listOf(listSpec) },
        )
    }

    private fun fakeResponse(
        request: Request,
        code: Int,
        body: String = "",
        etag: String? = null,
    ): Response {
        val builder = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(
                when (code) {
                    200 -> "OK"
                    304 -> "Not Modified"
                    else -> "HTTP $code"
                },
            )
            .body(body.toResponseBody("text/plain".toMediaType()))
        if (etag != null) {
            builder.header("ETag", etag)
        }
        return builder.build()
    }

    @Test
    fun updatesListAndPersistsEtagOnHttp200() = runTest {
        val dir = tmp.newFolder("ok-200")
        val content = "# header\na.example\nb.example\nc.example\n"
        val store = storeWith(dir) { req ->
            fakeResponse(req, code = 200, body = content, etag = "\"v1\"")
        }

        val updated = store.guncelle(1)

        assertEquals(1, updated)
        assertTrue(store.hazir(1))
        assertEquals(content, File(dir, "test-list.txt").readText())
        assertEquals("\"v1\"", File(dir, "test-list.etag").readText())
        assertEquals("1:${File(dir, "test-list.txt").absolutePath}", store.tanim(1))
    }

    @Test
    fun sendsIfNoneMatchAndKeepsExistingListOnHttp304() = runTest {
        val dir = tmp.newFolder("not-modified-304")
        val initial = "a.example\nb.example\nc.example\n"
        var seenIfNoneMatch: String? = null
        var step = 0
        val store = storeWith(dir) { req ->
            step++
            if (step == 1) {
                fakeResponse(req, code = 200, body = initial, etag = "\"etag-123\"")
            } else {
                seenIfNoneMatch = req.header("If-None-Match")
                fakeResponse(req, code = 304)
            }
        }

        assertEquals(1, store.guncelle(1))
        val second = store.guncelle(1)

        assertEquals(0, second)
        assertEquals("\"etag-123\"", seenIfNoneMatch)
        assertEquals(initial, File(dir, "test-list.txt").readText())
        assertEquals("\"etag-123\"", File(dir, "test-list.etag").readText())
    }

    @Test
    fun rejectsIncompleteListWithoutOverwritingExistingFileOrEtag() = runTest {
        val dir = tmp.newFolder("incomplete")
        val initial = "a.example\nb.example\nc.example\n"
        var step = 0
        val store = storeWith(dir) { req ->
            step++
            if (step == 1) {
                fakeResponse(req, code = 200, body = initial, etag = "\"good-etag\"")
            } else {
                fakeResponse(req, code = 200, body = "# comment\n<html>\nonly-one.example\n", etag = "\"bad-etag\"")
            }
        }

        assertEquals(1, store.guncelle(1))

        val error = try {
            store.guncelle(1)
            null
        } catch (e: IOException) {
            e
        }

        assertNotNull("Expected IOException for incomplete blocklist", error)
        assertEquals(initial, File(dir, "test-list.txt").readText())
        assertEquals("\"good-etag\"", File(dir, "test-list.etag").readText())
        assertFalse(File(dir, "test-list.yeni").exists())
    }

    @Test
    fun preservesExistingListOnHttp500() = runTest {
        val dir = tmp.newFolder("http-500")
        val initial = "a.example\nb.example\nc.example\n"
        var step = 0
        val store = storeWith(dir) { req ->
            step++
            if (step == 1) {
                fakeResponse(req, code = 200, body = initial, etag = "\"v1\"")
            } else {
                fakeResponse(req, code = 500, body = "server error")
            }
        }

        assertEquals(1, store.guncelle(1))

        val error = try {
            store.guncelle(1)
            null
        } catch (e: IOException) {
            e
        }

        assertNotNull("Expected IOException on HTTP 500", error)
        assertTrue(error!!.message!!.contains("500"))
        assertEquals(initial, File(dir, "test-list.txt").readText())
        assertEquals("\"v1\"", File(dir, "test-list.etag").readText())
    }
}
