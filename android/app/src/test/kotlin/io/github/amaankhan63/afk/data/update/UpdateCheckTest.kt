package io.github.amaankhan63.afk.data.update

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UpdateCheckTest {
    private val server = MockWebServer()

    @Before fun setUp() = server.start()

    @After fun tearDown() = server.close()

    private fun check(current: String = "1.0.0") = UpdateCheck(
        OkHttpClient(),
        CoroutineScope(Dispatchers.Unconfined),
        current,
        server.url("/latest").toString()
    )

    private fun answer(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test fun aNewerReleaseIsFound() {
        answer("""{"tag_name":"v1.1.0","html_url":"https://example.test/r","extra":1}""")
        assertEquals(NewRelease("1.1.0", "https://example.test/r"), check().latest())
    }

    @Test fun theSameReleaseIsNothing() {
        answer("""{"tag_name":"v1.0.0","html_url":"https://example.test/r"}""")
        assertNull(check().latest())
    }

    @Test fun aPrereleaseIsNothing() {
        answer("""{"tag_name":"v2.0.0","html_url":"u","prerelease":true}""")
        assertNull(check().latest())
    }

    @Test fun anErrorOrNonsenseIsNothing() {
        answer("{}", code = 404)
        assertNull(check().latest())
        answer("not json")
        assertNull(check().latest())
    }

    @Test fun versionsCompareByNumber() {
        assertTrue(isNewer("1.10.0", "1.9.3"))
        assertTrue(isNewer("2.0.0", "1.99.99"))
        assertFalse(isNewer("1.0.0", "1.0.0"))
        assertFalse(isNewer("0.9.0", "1.0.0"))
        assertFalse(isNewer("next", "1.0.0"))
    }
}
