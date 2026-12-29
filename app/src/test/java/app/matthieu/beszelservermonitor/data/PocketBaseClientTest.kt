package app.matthieu.beszelservermonitor.data

import app.matthieu.beszelservermonitor.data.model.AuthResponse
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.data.remote.HubException
import app.matthieu.beszelservermonitor.data.remote.PocketBaseClient
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class PocketBaseClientTest {
    private lateinit var server: MockWebServer
    private lateinit var pb: PocketBaseClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        pb = PocketBaseClient(OkHttpClient())
        pb.setBaseUrl(server.url("/beszel/").toString())
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun normalizesHubUrls() {
        assertEquals("https://beszel.lan:8090/", PocketBaseClient.normalizeHubUrl("beszel.lan:8090").toString())
        assertEquals("http://10.0.0.2:8090/", PocketBaseClient.normalizeHubUrl(" http://10.0.0.2:8090 ").toString())
        assertEquals("https://example.com/beszel/", PocketBaseClient.normalizeHubUrl("https://example.com/beszel").toString())
        assertEquals("https://example.com/beszel/", PocketBaseClient.normalizeHubUrl("https://example.com/beszel/?x=1#top").toString())
    }

    @Test
    fun quotesFilterValues() {
        assertEquals("'abc'", PocketBaseClient.quote("abc"))
        assertEquals("'it\\'s'", PocketBaseClient.quote("it's"))
    }

    @Test
    fun authWithPasswordPostsIdentityAndParsesToken() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"token":"tok123","record":{"id":"u1","email":"me@example.com","role":"admin","extra":1}}""",
            ),
        )
        val auth = pb.post(
            "api/collections/users/auth-with-password",
            JsonObject(mapOf("identity" to JsonPrimitive("me@example.com"), "password" to JsonPrimitive("pw"))),
            AuthResponse.serializer(),
        )
        assertEquals("tok123", auth.token)
        assertEquals("admin", auth.record.role)
        val request = server.takeRequest()
        assertEquals("/beszel/api/collections/users/auth-with-password", request.path)
        assertTrue(request.body.readUtf8().contains("\"identity\":\"me@example.com\""))
    }

    @Test
    fun fullListSendsTokenFilterAndFollowsPages() = runTest {
        pb.token = "tok"
        server.enqueue(MockResponse().setBody("""{"page":1,"perPage":2,"items":[{"id":"a","name":"A"},{"id":"b","name":"B"}]}"""))
        server.enqueue(MockResponse().setBody("""{"page":2,"perPage":2,"items":[{"id":"c","name":"C","status":"down"}]}"""))
        val systems = pb.fullList("systems", SystemRecord.serializer(), filter = "status='up'", sort = "+name", batch = 2)
        assertEquals(listOf("a", "b", "c"), systems.map { it.id })
        val first = server.takeRequest()
        assertEquals("tok", first.getHeader("Authorization"))
        assertEquals("status='up'", first.requestUrl!!.queryParameter("filter"))
        assertEquals("1", first.requestUrl!!.queryParameter("page"))
        assertEquals("2", server.takeRequest().requestUrl!!.queryParameter("page"))
    }

    @Test
    fun collectionMissingOnOlderHubsReadsAsEmptyOnlyWhenOptional() = runTest {
        val missing = """{"message":"Missing collection context."}"""
        server.enqueue(MockResponse().setResponseCode(404).setBody(missing))
        assertTrue(pb.fullList("pve_guests", SystemRecord.serializer(), optional = true).isEmpty())
        // Any other failure still shows.
        server.enqueue(MockResponse().setResponseCode(500).setBody(missing))
        server.enqueue(MockResponse().setResponseCode(404).setBody(missing))
        listOf(true to 500, false to 404).forEach { (optional, status) ->
            try {
                pb.fullList("pve_guests", SystemRecord.serializer(), optional = optional)
                fail("expected HubException")
            } catch (e: HubException) {
                assertEquals(status, e.status)
            }
        }
    }

    @Test
    fun unauthorizedResponseRaisesAndSignals() = runTest {
        pb.token = "expired"
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"The request requires valid record authorization token."}"""))
        val signal = async { pb.unauthorized.first() }
        yield()
        try {
            pb.list("systems", SystemRecord.serializer())
            fail("expected HubException")
        } catch (e: HubException) {
            assertEquals(401, e.status)
            assertTrue(e.message!!.contains("authorization"))
        }
        signal.await()
    }

    @Test
    fun sendDeleteCarriesJsonBodyAndToken() = runTest {
        server.enqueue(MockResponse().setBody("""{"success":true,"count":2}"""))
        pb.token = "tok"
        pb.send(
            "DELETE",
            "api/beszel/user-alerts",
            JsonObject(mapOf("name" to JsonPrimitive("CPU"), "systems" to kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive("s1"))))),
        )
        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/beszel/api/beszel/user-alerts", request.path)
        assertEquals("tok", request.getHeader("Authorization"))
        assertEquals("""{"name":"CPU","systems":["s1"]}""", request.body.readUtf8())
    }

    @Test
    fun sendRaisesHubErrors() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"message":"The requested resource wasn't found."}"""))
        try {
            pb.send("POST", "api/beszel/user-alerts", JsonObject(emptyMap()))
            fail("expected HubException")
        } catch (e: HubException) {
            assertEquals(404, e.status)
        }
    }
}
