package io.github.mki002.paritea.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Small GraphQL client for Unraid's own API.
 *
 * Servers run different API versions. A field written as `name?` in a query is optional: when the
 * server answers that it does not know the field, it is left out, remembered, and the query is sent again.
 */
class GraphQl(private val url: String, private val key: String, base: OkHttpClient) {
    private val http = base
    private val slow = base.newBuilder().readTimeout(15, TimeUnit.MINUTES).callTimeout(0, TimeUnit.SECONDS).build()
    private val missing: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun lacks(field: String) = field in missing

    suspend fun run(query: String, vars: JSONObject? = null, long: Boolean = false): JSONObject =
        withContext(Dispatchers.IO) {
            var tries = 0
            while (true) {
                val answer = post(strip(query, missing), vars, if (long) slow else http)
                val unknown = answer.errors.mapNotNull { UNKNOWN.find(it)?.groupValues?.get(1) }.toSet()
                if (unknown.isNotEmpty()) {
                    val optional = unknown.filter { Regex("\\b${Regex.escape(it)}\\?").containsMatchIn(query) }
                    if (optional.size == unknown.size && missing.addAll(optional) && tries++ < 8) continue
                    throw UnsupportedException(unknown.first())
                }
                val data = answer.data
                if (answer.errors.isNotEmpty() && (data == null || data.keys().asSequence().all { data.isNull(it) })) {
                    throw errorFor(answer.errors.first())
                }
                return@withContext data ?: throw ApiException("The server sent an empty answer.")
            }
            @Suppress("UNREACHABLE_CODE") error("unreachable")
        }

    private class Answer(val data: JSONObject?, val errors: List<String>)

    private suspend fun post(query: String, vars: JSONObject?, client: OkHttpClient): Answer {
        val body = JSONObject().put("query", query).apply { if (vars != null) put("variables", vars) }
        val request = Request.Builder().url("$url/graphql")
            .header("x-api-key", key)
            .header("Accept", "application/json")
            .post(body.toString().toRequestBody(JSON))
            .build()
        client.newCall(request).await().use { response ->
            if (response.code == 504) throw TimeoutException()
            if (response.code == 502 || response.code == 503) throw ApiException("The Unraid API is not running on the server.")
            val text = response.body?.string().orEmpty()
            val json = try {
                JSONObject(text)
            } catch (_: JSONException) {
                throw when (response.code) {
                    401 -> AuthException()
                    403 -> ForbiddenException()
                    in 300..399 -> ApiException("The server moved to another address. Add it again.")
                    404 -> ApiException("No Unraid API at this address. It needs Unraid 7.2 or the Unraid Connect plugin.")
                    else -> ApiException("Unexpected answer from the server (${response.code}).")
                }
            }
            if (response.code == 401) throw AuthException()
            val errors = json.optJSONArray("errors")
            return Answer(
                json.optJSONObject("data"),
                if (errors == null) emptyList()
                else (0 until errors.length()).map { errors.optJSONObject(it)?.optString("message").orEmpty() },
            )
        }
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val UNKNOWN = Regex("Cannot query field \"(\\w+)\"")

        internal fun errorFor(message: String): ApiException = when {
            message.contains("api key", true) || message.contains("unauthorized", true) ||
                message.contains("user not found", true) -> AuthException()
            message.contains("forbidden", true) || message.contains("permission", true) -> ForbiddenException()
            message.isBlank() -> ApiException("The server reported an error.")
            else -> ApiException(message.take(200))
        }

        /** Removes unknown optional fields with their arguments and sub-selections, then the `?` marks. */
        internal fun strip(query: String, missing: Set<String>): String {
            var q = query
            for (name in missing) {
                val mark = Regex("\\b${Regex.escape(name)}\\?")
                while (true) {
                    val hit = mark.find(q) ?: break
                    var end = hit.range.last + 1
                    end = skipBlock(q, end, '(', ')')
                    end = skipBlock(q, end, '{', '}')
                    q = q.removeRange(hit.range.first, end)
                }
            }
            return q.replace("?", "")
        }

        private fun skipBlock(q: String, from: Int, open: Char, close: Char): Int {
            var i = from
            while (i < q.length && q[i].isWhitespace()) i++
            if (i >= q.length || q[i] != open) return from
            var depth = 0
            while (i < q.length) {
                if (q[i] == open) depth++
                if (q[i] == close && --depth == 0) return i + 1
                i++
            }
            return q.length
        }
    }
}

/** The server or a proxy in between stopped waiting. The job itself may still be running. */
class TimeoutException : ApiException("The server is still working on it.")

suspend fun Call.await(): Response = suspendCancellableCoroutine { c ->
    c.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (c.isActive) c.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (c.isActive) c.resume(response) else response.close()
        }
    })
}
