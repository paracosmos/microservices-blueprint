package com.matoo.board.adapter.out.search

import com.matoo.board.application.model.PostView
import com.matoo.board.application.port.out.PostSearchPort
import com.matoo.board.application.port.out.SearchUnavailableException
import com.matoo.board.infrastructure.search.SearchBreaker
import com.matoo.board.infrastructure.search.SearchProperties
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.SearchText
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import kotlinx.coroutines.reactor.awaitSingle
import org.slf4j.LoggerFactory
import org.springframework.core.io.buffer.DataBufferLimitException
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientException
import reactor.netty.http.client.HttpClientRequest
import tools.jackson.databind.JsonNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * OpenSearch over its REST API; the same calls work on Elasticsearch 7.10+ and on Amazon OpenSearch
 * Service with fine-grained access control (basic auth). Searches read the alias `<index>`, writes go
 * to `<index>-write`: a rebuild moves writes to a new index first, backfills it, then moves searches,
 * so no change is lost. Documents hold only what is searched and sorted on.
 *
 * [webClient] carries the base URL and the credentials; it follows no redirects. [breaker] guards [search] only:
 * the indexer and the rebuild have their own retries.
 */
class OpenSearchAdapter(
    private val webClient: WebClient,
    props: SearchProperties,
    private val breaker: SearchBreaker? = null,
) : PostSearchPort {
    private val log = LoggerFactory.getLogger(javaClass)
    private val mapper = jacksonObjectMapper()
    private val readAlias = props.index
    private val writeAlias = "${props.index}-write"
    private val analyzer = props.analyzer
    private val timeout = Duration.ofMillis(props.timeoutMs)
    private val ready = AtomicBoolean(false)

    private class Answer(
        val status: HttpStatusCode,
        val json: JsonNode?,
    )

    private suspend fun call(
        method: HttpMethod,
        path: String,
        body: String? = null,
        contentType: MediaType = MediaType.APPLICATION_JSON,
    ): Answer {
        val (status, raw) = exchange(method, path, body, contentType)
        val json = raw.takeIf { it.isNotBlank() }?.let { runCatching { mapper.readTree(it) }.getOrNull() }
        if (status.is2xxSuccessful && raw.isNotBlank() && json == null) {
            throw SearchUnavailableException("search engine answered $status without JSON; check APP__SEARCH__URL", failure = false)
        }
        return Answer(status, json)
    }

    /** Status and body text; no answer at all is an error. */
    private suspend fun exchange(
        method: HttpMethod,
        path: String,
        body: String?,
        contentType: MediaType,
    ): Pair<HttpStatusCode, String> {
        // A bulk request carries up to a rebuild batch of posts: it gets longer than a search to upload and analyze.
        val deadline = if (contentType == NDJSON) maxOf(timeout, BULK_TIMEOUT) else timeout
        return runCatching {
            webClient
                .method(method)
                .uri(path)
                .httpRequest { it.getNativeRequest<HttpClientRequest>().responseTimeout(deadline) }
                .apply { if (body != null) contentType(contentType).bodyValue(body) }
                .exchangeToMono { resp -> resp.bodyToMono(String::class.java).defaultIfEmpty("").map { resp.statusCode() to it } }
                // A whole-call deadline: the client's response timeout only limits each wait for bytes.
                .timeout(deadline)
                .awaitSingle()
        }.getOrElse { e ->
            throw when (e) {
                is WebClientException -> SearchUnavailableException("search engine did not answer: ${e.javaClass.simpleName}", true, e)

                is TimeoutException -> SearchUnavailableException("search engine did not answer in time", true, e)

                // A connection closed while the answer was read, such as reactor-netty's PrematureCloseException.
                is IOException -> SearchUnavailableException("search engine answer cut: ${e.javaClass.simpleName}", true, e)

                is DataBufferLimitException -> SearchUnavailableException("search engine answer too large", false, e)

                else -> e
            }
        }
    }

    /** Like [call], but any status other than 2xx is an error. */
    private suspend fun ok(
        method: HttpMethod,
        path: String,
        body: String? = null,
        contentType: MediaType = MediaType.APPLICATION_JSON,
    ): JsonNode {
        val answer = call(method, path, body, contentType)
        if (!answer.status.is2xxSuccessful) {
            throw unavailable(answer.status, "search engine answered ${answer.status}: ${reason(answer.json)}")
        }
        return answer.json ?: mapper.createObjectNode()
    }

    private fun json(value: Any): String = mapper.writeValueAsString(value)

    /** Creates the first index with both aliases unless the read alias exists, and puts back a missing write alias. */
    suspend fun ensureReady() {
        if (ready.get()) return
        ensureReadAlias()
        ensureWriteAlias()
        ready.set(true)
    }

    private suspend fun ensureReadAlias() {
        val read = call(HttpMethod.HEAD, "_alias/$readAlias")
        if (read.status.is2xxSuccessful) return
        if (read.status.value() != NOT_FOUND) throw unavailable(read.status, "search engine answered ${read.status}")
        val first = "$readAlias-1"
        val created = call(HttpMethod.PUT, first, json(indexBody(mapOf(readAlias to emptyMap<String, Any>(), writeAlias to WRITE))))
        val raced =
            created.json
                ?.path("error")
                ?.path("type")
                ?.asString() == "resource_already_exists_exception"
        if (!created.status.is2xxSuccessful && !raced) {
            throw unavailable(created.status, "creating $first: ${created.status}: ${reason(created.json)}")
        }
    }

    private suspend fun ensureWriteAlias() {
        val write = call(HttpMethod.HEAD, "_alias/$writeAlias")
        if (write.status.is2xxSuccessful) return
        if (write.status.value() != NOT_FOUND) throw unavailable(write.status, "search engine answered ${write.status}")
        val index =
            indexesOf(readAlias).singleOrNull()
                ?: throw SearchUnavailableException("$readAlias has no single index to write to", failure = false)
        log.warn("search write alias was missing; put back on {}", index)
        moveWriteAlias(index)
    }

    private fun indexBody(aliases: Map<String, Any>): Map<String, Any> =
        mapOf("settings" to settings(analyzer), "mappings" to MAPPINGS, "aliases" to aliases)

    private suspend fun indexesOf(alias: String): List<String> = ok(HttpMethod.GET, "_alias/$alias").propertyNames().toList()

    /** Points the write alias at [index] alone, in one atomic step. */
    private suspend fun moveWriteAlias(index: String) {
        val current = call(HttpMethod.GET, "_alias/$writeAlias")
        val old =
            if (current.status.is2xxSuccessful) {
                current.json
                    ?.propertyNames()
                    ?.toList()
                    .orEmpty()
            } else {
                emptyList()
            }
        val actions =
            old.map { mapOf("remove" to mapOf("index" to it, "alias" to writeAlias)) } +
                mapOf("add" to mapOf("index" to index, "alias" to writeAlias, "is_write_index" to true))
        ok(HttpMethod.POST, "_aliases", json(mapOf("actions" to actions)))
    }

    /** Sends `_bulk` to the write alias; [op] is index, create or delete, and create skips documents that exist. */
    private suspend fun bulk(
        op: String,
        lines: List<Pair<String, Map<String, Any>?>>,
    ) {
        if (lines.isEmpty()) return
        ensureReady()
        val body =
            buildString {
                for ((id, doc) in lines) {
                    append(json(mapOf(op to mapOf("_index" to writeAlias, "_id" to id)))).append('\n')
                    if (doc != null) append(json(doc)).append('\n')
                }
            }
        val res = ok(HttpMethod.POST, "_bulk?require_alias=true", body, NDJSON)
        val errors = res.path("errors")
        if (!errors.isBoolean) throw SearchUnavailableException("bulk answer without errors flag", failure = false)
        if (!errors.asBoolean()) return
        val failed =
            res.path("items").firstNotNullOfOrNull { item ->
                item.path(op).takeIf { r ->
                    val status = r.path("status").asInt(SERVER_ERROR)
                    status >= REDIRECT && !(status == CONFLICT && op == "create") && !(status == NOT_FOUND && op == "delete")
                }
            }
        if (failed != null) throw SearchUnavailableException("bulk $op failed: ${reason(failed)}", failure = false)
    }

    override suspend fun upsert(posts: List<PostView>) = bulk("index", posts.map { it.id to source(it) })

    override suspend fun remove(ids: List<String>) = bulk("delete", ids.map { it to null })

    override suspend fun search(
        text: SearchText,
        page: PageQuery,
        createdAt: DateRange,
    ): Pair<List<String>, Long> =
        breaker.guard {
            ensureReady()
            val match = mapOf("query" to text.value, "fields" to listOf("title^2", "text"), "operator" to "and")
            val created =
                buildMap {
                    createdAt.startInclusive?.let { put("gte", it.toEpochMilli()) }
                    createdAt.endExclusive?.let { put("lt", it.toEpochMilli()) }
                }
            val query =
                mapOf(
                    "from" to page.offset,
                    "size" to page.limit,
                    // Counting stops here: exact totals beyond it cost the engine.
                    "track_total_hits" to TOTAL_HITS_CAP,
                    "query" to
                        mapOf(
                            "bool" to
                                mapOf(
                                    "must" to mapOf("multi_match" to match),
                                    // A filter does not change the score; without bounds it matches all.
                                    "filter" to mapOf("range" to mapOf("createdAt" to created)),
                                ),
                        ),
                    "sort" to listOf("_score", mapOf("createdAt" to "desc"), mapOf("id" to "asc")),
                    "_source" to false,
                )
            val res = ok(HttpMethod.POST, "$readAlias/_search", json(query))
            val total = res.path("hits").path("total").path("value")
            if (!total.isNumber) throw SearchUnavailableException("search answer without a total", failure = false)
            val ids = res.path("hits").path("hits").mapNotNull { it.path("_id").takeIf { id -> id.isString }?.asString() }
            ids to total.asLong()
        }

    override suspend fun beginRebuild(): String {
        ensureReady()
        val index = "$readAlias-${Instant.now().toEpochMilli()}"
        ok(HttpMethod.PUT, index, json(indexBody(emptyMap())))
        moveWriteAlias(index)
        return index
    }

    override suspend fun backfill(posts: List<PostView>) = bulk("create", posts.map { it.id to source(it) })

    override suspend fun finishRebuild(index: String) {
        val old = indexesOf(readAlias)
        val actions =
            old.map { mapOf("remove" to mapOf("index" to it, "alias" to readAlias)) } +
                mapOf("add" to mapOf("index" to index, "alias" to readAlias))
        ok(HttpMethod.POST, "_aliases", json(mapOf("actions" to actions)))
        // The rebuild took effect; a leftover index is only space.
        runCatching { deleteStale(index) }.onFailure { log.warn("old search indexes were not deleted: {}", it.message) }
    }

    override suspend fun abortRebuild(index: String) {
        val read = indexesOf(readAlias)
        read.singleOrNull()?.let { moveWriteAlias(it) }
        if (ownedIndex(readAlias, index) && index !in read) ok(HttpMethod.DELETE, index)
    }

    /** Deletes this adapter's indexes (`<index>-<digits>`) other than [keep] that no alias points at. */
    private suspend fun deleteStale(keep: String) {
        val all = ok(HttpMethod.GET, "$readAlias-*?expand_wildcards=open,closed")
        val stale =
            all.propertyNames().filter { name ->
                name != keep && ownedIndex(readAlias, name) && all.path(name).path("aliases").isEmpty
            }
        for (name in stale) ok(HttpMethod.DELETE, name)
    }

    companion object {
        /** Why a search is refused while the circuit is open. */
        const val CIRCUIT_OPEN = "search circuit open"

        private val NDJSON = MediaType.parseMediaType("application/x-ndjson")
        private val BULK_TIMEOUT = Duration.ofSeconds(60)
        private val WRITE = mapOf("is_write_index" to true)
        private const val NOT_FOUND = 404
        private const val CONFLICT = 409
        private const val REDIRECT = 300
        private const val SERVER_ERROR = 500
        private const val TOO_MANY_REQUESTS = 429
        private const val TOTAL_HITS_CAP = 10_000

        private val MAPPINGS =
            mapOf(
                "dynamic" to "strict",
                "properties" to
                    mapOf(
                        "id" to mapOf("type" to "keyword"),
                        "title" to mapOf("type" to "text", "analyzer" to "korean"),
                        "text" to mapOf("type" to "text", "analyzer" to "korean"),
                        "createdAt" to mapOf("type" to "date", "format" to "epoch_millis"),
                    ),
            )

        /** Index settings that define the `korean` analyzer; one shard, replicas follow the node count. */
        fun settings(analyzer: SearchProperties.Analyzer): Map<String, Any> {
            val (tokenizer, filters) =
                when (analyzer) {
                    SearchProperties.Analyzer.NORI -> {
                        mapOf("type" to "nori_tokenizer", "decompound_mode" to "mixed") to
                            listOf("nori_part_of_speech", "nori_readingform", "lowercase")
                    }

                    SearchProperties.Analyzer.ICU -> {
                        mapOf("type" to "icu_tokenizer") to listOf("icu_folding")
                    }

                    SearchProperties.Analyzer.STANDARD -> {
                        mapOf("type" to "standard") to listOf("cjk_width", "lowercase", "cjk_bigram")
                    }
                }
            return mapOf(
                "number_of_shards" to 1,
                "auto_expand_replicas" to "0-1",
                "analysis" to
                    mapOf(
                        "tokenizer" to mapOf("korean" to tokenizer),
                        "analyzer" to mapOf("korean" to mapOf("type" to "custom", "tokenizer" to "korean", "filter" to filters)),
                    ),
            )
        }

        /** `<alias>-<digits>`: an index this adapter created. */
        fun ownedIndex(
            alias: String,
            name: String,
        ): Boolean {
            val suffix = name.removePrefix("$alias-")
            return suffix != name && suffix.isNotEmpty() && suffix.all { it.isDigit() }
        }

        /** The searchable text of Markdown: link and image targets (`](url)`, no spaces) dropped, their labels kept. */
        fun searchableText(markdown: String): String {
            val out = StringBuilder(markdown.length)
            var rest = markdown
            while (true) {
                val start = rest.indexOf("](")
                if (start < 0) break
                out.append(rest, 0, start)
                val after = rest.substring(start + 2)
                val end = after.indexOfFirst { it == ')' || it.isWhitespace() }
                if (end >= 0 && after[end] == ')') {
                    rest = after.substring(end + 1)
                } else {
                    out.append(' ')
                    rest = after
                }
            }
            out.append(rest)
            return out.toString().map { if (it in "[]!#*_`>") ' ' else it }.joinToString("")
        }

        private fun source(post: PostView): Map<String, Any> =
            mapOf(
                "id" to post.id,
                "title" to post.title,
                "text" to searchableText(post.content),
                "createdAt" to post.createdAt.toEpochMilli(),
            )

        /** A non-2xx answer; a 5xx or a 429 counts as a failure, another 4xx does not. */
        private fun unavailable(
            status: HttpStatusCode,
            message: String,
        ) = SearchUnavailableException(message, status.is5xxServerError || status.value() == TOO_MANY_REQUESTS)

        private fun reason(json: JsonNode?): String {
            val error = json?.path("error") ?: return "no reason given"
            return listOf(error.path("reason"), error.path("type"), error)
                .firstOrNull { it.isString }
                ?.asString() ?: "no reason given"
        }
    }
}

/** Runs [block] under the breaker, when there is one; a refusal is no failure and carries how long the circuit refuses. */
private suspend fun <T> SearchBreaker?.guard(block: suspend () -> T): T {
    val cb = this?.circuitBreaker ?: return block()
    try {
        cb.acquirePermission()
    } catch (e: CallNotPermittedException) {
        val wait = this.retryHint() ?: SearchBreaker.HALF_OPEN_RETRY
        throw SearchUnavailableException(OpenSearchAdapter.CIRCUIT_OPEN, failure = false, cause = e, retryAfter = wait)
    }
    return cb.recorded(block)
}

/** Records [block]'s outcome on a permitted call; anything that is no failure gives the permission back. */
private suspend fun <T> CircuitBreaker.recorded(block: suspend () -> T): T {
    val start = currentTimestamp
    // Released unless recorded: a cancelled call or a non-failure says nothing about the engine's health.
    var recorded = false
    try {
        val result = block()
        onSuccess(currentTimestamp - start, timestampUnit)
        recorded = true
        return result
    } catch (e: SearchUnavailableException) {
        if (e.failure) {
            onError(currentTimestamp - start, timestampUnit, e)
            recorded = true
        }
        throw e
    } finally {
        if (!recorded) releasePermission()
    }
}
