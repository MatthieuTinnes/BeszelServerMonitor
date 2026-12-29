package app.matthieu.beszelservermonitor.data.remote

import app.matthieu.beszelservermonitor.data.model.ListResult
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** An error answered by the hub, or a network failure ([status] 0). */
class HubException(val status: Int, message: String) : IOException(message)

val BeszelJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    isLenient = true
}

/**
 * Minimal PocketBase REST client: the subset of the JS SDK the Beszel web UI uses
 * (auth with password, auth refresh, list records, custom /api/beszel routes).
 */
class PocketBaseClient(
    val http: OkHttpClient,
    val json: Json = BeszelJson,
) {
    @Volatile var baseUrl: HttpUrl? = null
        private set
    @Volatile var token: String? = null

    private val _unauthorized = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Emits when the hub rejects the stored token: the UI goes back to the login screen. */
    val unauthorized: SharedFlow<Unit> = _unauthorized.asSharedFlow()

    fun setBaseUrl(url: String) {
        baseUrl = normalizeHubUrl(url)
    }

    fun url(path: String, query: Map<String, String?> = emptyMap()): HttpUrl {
        val base = baseUrl ?: throw HubException(0, "No hub configured")
        val builder = base.newBuilder()
        path.trim('/').split('/').filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
        query.forEach { (k, v) -> if (v != null) builder.addQueryParameter(k, v) }
        return builder.build()
    }

    suspend fun <T> get(path: String, deserializer: KSerializer<T>, query: Map<String, String?> = emptyMap()): T {
        val request = Request.Builder().url(url(path, query)).get().authorized().build()
        return execute(request, deserializer)
    }

    suspend fun <T> post(path: String, body: JsonElement, deserializer: KSerializer<T>): T {
        val request = Request.Builder()
            .url(url(path))
            .post(json.encodeToString(JsonElement.serializer(), body).toRequestBody(JSON_TYPE))
            .authorized()
            .build()
        return execute(request, deserializer)
    }

    suspend fun postNoContent(path: String, body: JsonElement) {
        send("POST", path, body)
    }

    /** Sends [body] as JSON with [method] (POST, PATCH, DELETE…) and ignores the answer's body. */
    suspend fun send(method: String, path: String, body: JsonElement) {
        val request = Request.Builder()
            .url(url(path))
            .method(method, json.encodeToString(JsonElement.serializer(), body).toRequestBody(JSON_TYPE))
            .authorized()
            .build()
        val response = http.newCall(request).await()
        if (!response.isSuccessful) throw errorFrom(response)
    }

    suspend fun <T> list(
        collection: String,
        itemSerializer: KSerializer<T>,
        page: Int = 1,
        perPage: Int = 200,
        filter: String? = null,
        sort: String? = null,
        fields: String? = null,
    ): ListResult<T> = get(
        "api/collections/$collection/records",
        ListResult.serializer(itemSerializer),
        mapOf(
            "page" to page.toString(),
            "perPage" to perPage.toString(),
            "skipTotal" to "1",
            "filter" to filter,
            "sort" to sort,
            "fields" to fields,
        ),
    )

    /**
     * Every record matching [filter], page after page, like the SDK's getFullList. For a
     * collection that older hubs do not have, [optional] turns their 404 into an empty list.
     */
    suspend fun <T> fullList(
        collection: String,
        itemSerializer: KSerializer<T>,
        filter: String? = null,
        sort: String? = null,
        fields: String? = null,
        batch: Int = 500,
        optional: Boolean = false,
    ): List<T> {
        val all = ArrayList<T>()
        var page = 1
        while (true) {
            val result = try {
                list(collection, itemSerializer, page, batch, filter, sort, fields)
            } catch (e: HubException) {
                if (optional && e.status == 404) return emptyList()
                throw e
            }
            all += result.items
            if (result.items.size < batch) return all
            page++
        }
    }

    private fun Request.Builder.authorized(): Request.Builder {
        token?.let { header("Authorization", it) }
        return this
    }

    private suspend fun <T> execute(request: Request, deserializer: KSerializer<T>): T {
        val response = http.newCall(request).await()
        if (!response.isSuccessful) throw errorFrom(response)
        return json.decodeFromString(deserializer, response.body)
    }

    private fun errorFrom(response: HttpResult): HubException {
        val message = runCatching {
            json.parseToJsonElement(response.body).jsonObject["message"]?.jsonPrimitive?.content
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "HTTP ${response.code}"
        if (response.code == 401 && token != null) _unauthorized.tryEmit(Unit)
        return HubException(response.code, message)
    }

    companion object {
        val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

        /** Accepts "beszel.lan:8090", "https://host/beszel/" … and returns a base URL ending in "/". */
        fun normalizeHubUrl(input: String): HttpUrl {
            var text = input.trim()
            if (!text.contains("://")) text = "https://$text"
            val parsed = text.toHttpUrlOrNull() ?: throw HubException(0, "Invalid URL")
            val segments = parsed.pathSegments.filter { it.isNotEmpty() }
            val builder = parsed.newBuilder().query(null).fragment(null).encodedPath("/")
            segments.forEach { builder.addPathSegment(it) }
            if (segments.isNotEmpty()) builder.addPathSegment("")
            return builder.build()
        }

        /** Escapes a value for a PocketBase filter string literal. */
        fun quote(value: String): String = "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'"
    }
}

/** Status and body of a finished call; the body is read on OkHttp's thread, never the caller's. */
class HttpResult(val code: Int, val body: String) {
    val isSuccessful: Boolean get() = code in 200..299
}

suspend fun Call.await(): HttpResult = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(HubException(0, e.message ?: e.javaClass.simpleName))
        }

        override fun onResponse(call: Call, response: Response) {
            val result = try {
                response.use { HttpResult(it.code, it.body?.string().orEmpty()) }
            } catch (e: IOException) {
                if (!cont.isCancelled) cont.resumeWithException(HubException(0, e.message ?: e.javaClass.simpleName))
                return
            }
            cont.resume(result)
        }
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}
