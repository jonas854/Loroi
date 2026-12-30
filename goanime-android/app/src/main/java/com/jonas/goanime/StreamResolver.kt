package com.jonas.goanime

import android.content.Context
import android.util.Log
import com.jonas.goanime.source.Sources
import com.jonas.goanime.source.StreamOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val PLAY_NEXT_TAG = "MaouPlayNext"

/** Pedido de resolução de streams de um episódio (chave de cache + fallback). */
data class StreamRequest(
    val sourceId: String,
    val animeTitle: String,
    val animeUrl: String,
    val episodeUrl: String,
    val episodeId: Long,
    val versionKey: String,
    val episodeNumber: String,
)

fun PlayTarget.toStreamRequest(): StreamRequest = StreamRequest(
    sourceId = sourceId,
    animeTitle = animeTitle,
    animeUrl = animeUrl,
    episodeUrl = episodeUrl,
    episodeId = episodeId,
    versionKey = versionKey,
    episodeNumber = episodeNumber,
)

fun ActivePlayback.nextStreamRequest(): StreamRequest? {
    val next = nextEpisode ?: return null
    val nextSource = next.sourceId.ifBlank { target.sourceId }
    val number = if (next.number == next.number.toLong().toDouble()) {
        next.number.toLong().toString()
    } else {
        next.number.toString()
    }
    return StreamRequest(
        sourceId = nextSource,
        animeTitle = target.animeTitle,
        animeUrl = next.animeUrl.ifBlank { target.animeUrl },
        episodeUrl = next.effectiveUrl,
        episodeId = next.id,
        versionKey = target.versionKey,
        episodeNumber = number,
    )
}

/**
 * Resolve streams com:
 * - cache em memória + cache persistente (CacheStore) compartilhados;
 * - deduplicação de requisições em andamento (clicar em Próximo episódio
 *   durante o prefetch reaproveita a mesma resolução);
 * - fallback de fontes em Sources.streamOptionsWithFallback.
 */
object StreamResolver {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class MemEntry(val savedAtMs: Long, val options: List<StreamOption>)

    private val lock = Any()
    private val memory = object : LinkedHashMap<String, MemEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MemEntry>?): Boolean =
            size > 24
    }
    private val inFlightLock = Any()
    private val inFlight = HashMap<String, Deferred<List<StreamOption>>>()

    private fun cacheKey(request: StreamRequest): String =
        "${request.sourceId}|${normalizeAnimeKey(request.animeUrl)}|" +
            "${request.episodeUrl}|${normalizeVariantKey(request.versionKey)}"

    private fun memoryGet(key: String): List<StreamOption>? = synchronized(lock) {
        val entry = memory[key] ?: return null
        if (System.currentTimeMillis() - entry.savedAtMs > CacheStore.STREAMS_TTL_MS) {
            memory.remove(key)
            null
        } else {
            entry.options
        }
    }

    private fun memoryPut(key: String, options: List<StreamOption>) {
        if (options.isEmpty()) return
        synchronized(lock) {
            memory[key] = MemEntry(System.currentTimeMillis(), options)
        }
    }

    suspend fun resolve(
        context: Context,
        request: StreamRequest,
        forceRefresh: Boolean = false,
    ): List<StreamOption> {
        val appContext = context.applicationContext
        val key = cacheKey(request)

        if (!forceRefresh) {
            memoryGet(key)?.let {
                Log.d(
                    PLAY_NEXT_TAG,
                    "resolve_hit memory episode=${request.episodeNumber} source=${request.sourceId}",
                )
                return it
            }
            val disk = withContext(Dispatchers.IO) {
                CacheStore.loadStreams(
                    appContext,
                    request.sourceId,
                    request.animeUrl,
                    request.episodeUrl,
                    request.versionKey,
                )
            }
            if (disk != null && disk.options.isNotEmpty() && disk.isFresh) {
                memoryPut(key, disk.options)
                Log.d(
                    PLAY_NEXT_TAG,
                    "resolve_hit disk episode=${request.episodeNumber} source=${request.sourceId}",
                )
                return disk.options
            }
        }

        // Se já existe uma resolução em andamento (ex.: prefetch), espera por ela.
        val deferred: Deferred<List<StreamOption>> = synchronized(inFlightLock) {
            val existing = inFlight[key]
            if (existing != null && !existing.isCompleted && !existing.isCancelled) {
                Log.d(
                    PLAY_NEXT_TAG,
                    "resolve_join_inflight episode=${request.episodeNumber} source=${request.sourceId}",
                )
                existing
            } else {
                val created = scope.async(start = CoroutineStart.LAZY) {
                    try {
                        Log.d(
                            PLAY_NEXT_TAG,
                            "resolve_fetch_start episode=${request.episodeNumber} source=${request.sourceId}",
                        )
                        val options = Sources.streamOptionsWithFallback(
                            sourceId = request.sourceId,
                            episodeId = request.episodeId,
                            episodeUrl = request.episodeUrl,
                            animeTitle = request.animeTitle,
                            episodeNumber = request.episodeNumber,
                        )
                        if (options.isNotEmpty()) {
                            CacheStore.saveStreams(
                                appContext,
                                request.sourceId,
                                request.animeUrl,
                                request.episodeUrl,
                                request.versionKey,
                                options,
                            )
                            memoryPut(key, options)
                        }
                        options
                    } finally {
                        synchronized(inFlightLock) {
                            inFlight.remove(key)
                        }
                    }
                }
                inFlight[key] = created
                created.start()
                created
            }
        }
        return deferred.await()
    }

    /** Resolve em segundo plano para deixar o próximo episódio pronto no cache. */
    fun prefetch(context: Context, request: StreamRequest) {
        val appContext = context.applicationContext
        scope.launch {
            runCatching { resolve(appContext, request, forceRefresh = false) }
                .onSuccess {
                    Log.d(
                        PLAY_NEXT_TAG,
                        "prefetch_ready episode=${request.episodeNumber} options=${it.size} " +
                            "source=${request.sourceId}",
                    )
                }
                .onFailure {
                    Log.d(
                        PLAY_NEXT_TAG,
                        "prefetch_failed episode=${request.episodeNumber} type=${it.javaClass.simpleName}",
                    )
                }
        }
    }
}
