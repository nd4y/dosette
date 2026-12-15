package icu.nd4y.dosette.wear.link

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import dagger.hilt.android.qualifiers.ApplicationContext
import icu.nd4y.dosette.link.LinkPaths
import icu.nd4y.dosette.link.WatchAction
import icu.nd4y.dosette.link.WatchActionKind
import icu.nd4y.dosette.link.WatchJson
import icu.nd4y.dosette.link.WatchSnapshot
import icu.nd4y.dosette.wear.tile.DoseTileService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/** The activity and tile must show the same result before the phone acknowledges a tap. */
internal fun List<WatchAction>.latestDoseActions(): Map<String, WatchActionKind> =
    sortedBy { it.actedAt }.mapNotNull { action -> action.doseId?.let { it to action.kind } }.toMap()

/** The watch's end of the Wearable Data Layer; faked in tests, Play services in the app. */
interface WearLink {
    /** The phone's latest picture of the day, null until a phone has ever published one. Re-emits on every change. */
    val snapshot: Flow<WatchSnapshot?>

    /** Taps queued on this watch that the phone has not acknowledged yet. */
    val pendingActions: Flow<List<WatchAction>>

    /** Queues a tap for the phone; false only when Play services refused it outright. */
    suspend fun send(action: WatchAction): Boolean

    /** Whether a phone running Dosette is reachable right now. */
    suspend fun phoneReachable(): Boolean
}

/**
 * Play services implementation. The Data Layer keeps the last item of each
 * path on the watch itself, so the day is readable with the phone out of
 * reach, and a queued tap is delivered once it is back.
 */
@Singleton
class GmsWearLink
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : WearLink {
        private val dataClient: DataClient by lazy { Wearable.getDataClient(context) }
        private val capabilityClient: CapabilityClient by lazy { Wearable.getCapabilityClient(context) }

        override val snapshot: Flow<WatchSnapshot?> =
            items(Uri.parse(ANY_NODE + LinkPaths.TODAY), DataClient.FILTER_LITERAL)
                .map { payloads -> payloads.firstNotNullOfOrNull(WatchJson::decodeSnapshot) }

        override val pendingActions: Flow<List<WatchAction>> =
            items(Uri.parse(ANY_NODE + LinkPaths.ACTIONS), DataClient.FILTER_PREFIX)
                .map { payloads -> payloads.mapNotNull(WatchJson::decodeAction) }

        override suspend fun send(action: WatchAction): Boolean {
            val request =
                PutDataMapRequest
                    .create(LinkPaths.actionPath(action.id))
                    .apply { dataMap.putString(LinkPaths.KEY_JSON, WatchJson.encode(action)) }
                    .asPutDataRequest()
                    .setUrgent()
            val accepted =
                runCatching { dataClient.putDataItem(request).await() }
                    .onFailure { Log.w(TAG, "send failed", it) }
                    .isSuccess
            if (accepted && action.doseId != null) {
                // Local writes may not trigger the remote Data Layer listener.
                // A tile refresh failure must never turn an accepted tap into a retry.
                runCatching { TileService.getUpdater(context).requestUpdate(DoseTileService::class.java) }
                    .onFailure { Log.w(TAG, "tile update failed", it) }
            }
            return accepted
        }

        override suspend fun phoneReachable(): Boolean =
            runCatching {
                capabilityClient
                    .getCapability(LinkPaths.PHONE_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
                    .await()
                    .nodes
                    .isNotEmpty()
            }.onFailure { Log.w(TAG, "capability query failed", it) }
                .getOrDefault(false)

        /** JSON payloads of the items under [uri], re-read after every change while collected. */
        private fun items(
            uri: Uri,
            filterType: Int,
        ): Flow<List<String>> =
            callbackFlow {
                val refreshMutex = Mutex()
                var hasRead = false

                suspend fun refresh() {
                    // Concurrent reads can otherwise deliver an older queue
                    // after its acknowledgement and resurrect an in-flight tap.
                    refreshMutex.withLock {
                        val payloads = readAll(uri, filterType)
                        if (payloads != null) {
                            hasRead = true
                            trySend(payloads)
                        } else if (!hasRead) {
                            trySend(emptyList())
                        }
                    }
                }
                val listener = DataClient.OnDataChangedListener { launch { refresh() } }
                runCatching { dataClient.addListener(listener, uri, filterType).await() }
                    .onFailure { Log.w(TAG, "listener registration failed", it) }
                refresh()
                awaitClose { dataClient.removeListener(listener) }
            }

        private suspend fun readAll(
            uri: Uri,
            filterType: Int,
        ): List<String>? =
            runCatching {
                val buffer = dataClient.getDataItems(uri, filterType).await()
                try {
                    buffer.mapNotNull { item ->
                        runCatching {
                            DataMapItem.fromDataItem(item).dataMap.getString(LinkPaths.KEY_JSON)
                        }.getOrNull()
                    }
                } finally {
                    buffer.release()
                }
            }.onFailure {
                if (it is CancellationException) throw it
                Log.w(TAG, "read failed", it)
            }.getOrNull()

        private companion object {
            const val TAG = "WearLink"
            const val ANY_NODE = "wear://*"
        }
    }
