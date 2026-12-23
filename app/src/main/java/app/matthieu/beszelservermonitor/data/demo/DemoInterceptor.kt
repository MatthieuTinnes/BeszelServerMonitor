package app.matthieu.beszelservermonitor.data.demo

import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import java.io.IOException

/**
 * Hands the requests for [DemoHub.HOST] to an in-app [DemoHub]: they never reach the network.
 * Requests for any other host go through untouched.
 */
class DemoInterceptor(private val hub: DemoHub = DemoHub()) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != DemoHub.HOST) return chain.proceed(request)

        val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
        if (request.method == "GET" && request.url.encodedPath == "/api/realtime") {
            return response.code(200).message("OK")
                .body(EventStream(hub, chain.call()).buffer().asResponseBody("text/event-stream".toMediaType()))
                .build()
        }
        val body = Buffer().also { request.body?.writeTo(it) }.readUtf8()
        val answer = hub.answer(request.method, request.url, body)
        return response.code(answer.code).message("")
            .body(answer.body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    /**
     * PocketBase's event stream: a PB_CONNECT, then the hub's updates every few seconds until
     * [call] is cancelled. Reads block, as they would on a socket.
     */
    private class EventStream(private val hub: DemoHub, private val call: Call) : Source {
        private val pending = Buffer().writeUtf8("event:PB_CONNECT\ndata:{\"clientId\":\"demo\"}\n\n")
        private var nextUpdate = System.nanoTime() + PERIOD_NS

        override fun read(sink: Buffer, byteCount: Long): Long {
            while (pending.exhausted()) {
                if (call.isCanceled()) throw IOException("Canceled")
                if (System.nanoTime() - nextUpdate >= 0) {
                    hub.updates().forEach { (topic, data) -> pending.writeUtf8("event:$topic\ndata:$data\n\n") }
                    nextUpdate = System.nanoTime() + PERIOD_NS
                } else {
                    Thread.sleep(POLL_MS)
                }
            }
            return pending.read(sink, byteCount)
        }

        override fun timeout(): Timeout = Timeout.NONE

        override fun close() = pending.clear()
    }

    private companion object {
        const val PERIOD_NS = DemoData.TICK_SECONDS * 1_000_000_000L
        const val POLL_MS = 200L
    }
}
