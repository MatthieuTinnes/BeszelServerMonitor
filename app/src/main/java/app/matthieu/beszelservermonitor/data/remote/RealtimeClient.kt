package app.matthieu.beszelservermonitor.data.remote

import app.matthieu.beszelservermonitor.data.model.RealtimeEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import java.util.concurrent.TimeUnit

/**
 * PocketBase realtime (Server-Sent Events) shared by every screen.
 *
 * Screens call [subscribe] with a topic ("systems", "containers", "alerts", "systems/<id>").
 * One SSE connection serves all topics; it is opened by the first subscriber, its subscription
 * list is pushed to the hub whenever the set of topics changes, and it closes when the last
 * collector stops (screens collect only while visible). Dropped connections reconnect with backoff.
 */
class RealtimeClient(
    private val pb: PocketBaseClient,
    private val scope: CoroutineScope,
) {
    private val sseHttp = pb.http.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).build()
    private val events = MutableSharedFlow<RealtimeEvent>(extraBufferCapacity = 128)

    private val lock = Any()
    private val topics = mutableMapOf<String, Int>()
    private var source: EventSource? = null
    private var clientId: String? = null
    private var reconnectJob: Job? = null
    private var closeJob: Job? = null
    private var attempt = 0

    fun subscribe(topic: String): Flow<RealtimeEvent> = events
        .onSubscription { acquire(topic) }
        .filter { it.topic == topic }
        .onCompletion { release(topic) }

    /** Drops the connection, e.g. on logout or when the hub changes. */
    fun reset() = synchronized(lock) {
        topics.clear()
        disconnectLocked()
    }

    private fun acquire(topic: String) = synchronized(lock) {
        val isNew = (topics[topic] ?: 0) == 0
        topics[topic] = (topics[topic] ?: 0) + 1
        closeJob?.cancel()
        closeJob = null
        if (source == null) connectLocked() else if (isNew) pushSubscriptions()
    }

    private fun release(topic: String) = synchronized(lock) {
        val count = (topics[topic] ?: 1) - 1
        if (count <= 0) topics.remove(topic) else topics[topic] = count
        if (topics.isEmpty()) {
            // Grace period: navigating between screens should not reopen the stream.
            closeJob?.cancel()
            closeJob = scope.launch {
                delay(5_000)
                synchronized(lock) { if (topics.isEmpty()) disconnectLocked() }
            }
        } else if (count <= 0) {
            pushSubscriptions()
        }
    }

    private fun connectLocked() {
        val url = runCatching { pb.url("api/realtime") }.getOrNull() ?: return
        reconnectJob?.cancel()
        clientId = null
        val request = Request.Builder().url(url).header("Accept", "text/event-stream").build()
        source = EventSources.createFactory(sseHttp).newEventSource(request, Listener())
    }

    private fun disconnectLocked() {
        reconnectJob?.cancel()
        reconnectJob = null
        source?.cancel()
        source = null
        clientId = null
    }

    private fun pushSubscriptions() {
        val id = synchronized(lock) { clientId } ?: return
        val subs = synchronized(lock) { topics.keys.toList() }
        scope.launch {
            runCatching {
                pb.postNoContent(
                    "api/realtime",
                    JsonObject(
                        mapOf(
                            "clientId" to JsonPrimitive(id),
                            "subscriptions" to JsonArray(subs.map { JsonPrimitive(it) }),
                        ),
                    ),
                )
            }
        }
    }

    private fun scheduleReconnect(from: EventSource) = synchronized(lock) {
        if (source !== from) return@synchronized
        source = null
        clientId = null
        if (topics.isEmpty()) return@synchronized
        val wait = (1_000L shl attempt.coerceAtMost(5)).coerceAtMost(30_000L)
        attempt++
        reconnectJob = scope.launch {
            delay(wait)
            synchronized(lock) { if (source == null && topics.isNotEmpty()) connectLocked() }
        }
    }

    private inner class Listener : EventSourceListener() {
        override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
            if (type == "PB_CONNECT") {
                val newId = runCatching {
                    pb.json.parseToJsonElement(data).jsonObject["clientId"]?.jsonPrimitive?.content
                }.getOrNull() ?: id
                synchronized(lock) {
                    if (source !== eventSource) return
                    clientId = newId
                    attempt = 0
                }
                pushSubscriptions()
                return
            }
            val topic = type ?: return
            val payload = runCatching { pb.json.parseToJsonElement(data).jsonObject }.getOrNull() ?: return
            val action = payload["action"]?.jsonPrimitive?.content ?: return
            val record = payload["record"] as? JsonObject ?: return
            events.tryEmit(RealtimeEvent(topic, action, record))
        }

        override fun onClosed(eventSource: EventSource) = scheduleReconnect(eventSource)

        override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
            response?.close()
            scheduleReconnect(eventSource)
        }
    }
}
