package app.matthieu.beszelservermonitor.storescreenshots

import app.matthieu.beszelservermonitor.data.demo.DemoHub
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

/**
 * The app's [DemoHub] on a [MockWebServer]: the same answers every run, except timestamps, which
 * follow the clock so the app's "last 1 h" filters keep matching.
 * Realtime is not served (404): the app then simply keeps the data it loaded.
 */
class FakeHub : AutoCloseable {

    private val hub = DemoHub(live = false)

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl
                if (url == null || url.encodedPath == "/api/realtime") return MockResponse().setResponseCode(404)
                val answer = hub.answer(request.method.orEmpty(), url, request.body.readUtf8())
                return MockResponse().setResponseCode(answer.code).setHeader("Content-Type", "application/json").setBody(answer.body)
            }
        }
        start()
    }

    /** Base URL to point the app's PocketBase client at. */
    val url: String get() = server.url("/").toString()

    override fun close() = server.shutdown()
}
