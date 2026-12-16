package io.github.drtomasito.doodleden

import android.content.Context
import android.util.Log
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy

// M13: how the messages go from one tablet to the other: Google's Nearby Connections (Bluetooth,
// Bluetooth LE or Wi-Fi, chosen by Play services; encrypted; no internet), or a loopback for a
// practice game on one tablet.

/** Sends a game's messages to the other side, in order. */
interface GameLink {
    fun send(bytes: ByteArray)
}

/** A practice game's link: what one seat sends goes straight to the other seat's [deliver]. */
class LoopbackLink : GameLink {
    var deliver: (ByteArray) -> Unit = {}

    override fun send(bytes: ByteArray) = deliver(bytes.copyOf())

    companion object {
        /** Two ends: what one sends, the other's [deliver] gets. */
        fun pair(toFirst: (ByteArray) -> Unit, toSecond: (ByteArray) -> Unit): Pair<LoopbackLink, LoopbackLink> {
            val first = LoopbackLink().apply { deliver = toSecond }
            val second = LoopbackLink().apply { deliver = toFirst }
            return first to second
        }
    }
}

/**
 * The name a tablet shows the other through Nearby: the game's number (so a tablet dropped finds
 * the same game again) and the player's name. Plain, tested.
 */
object GameEndpointName {
    fun make(gameId: Long, name: String): String = java.lang.Long.toHexString(gameId) + "|" + GameWire.cleanName(name)

    /** The game's number and the name in [endpoint] (none if it isn't a game's). */
    fun read(endpoint: String): Pair<Long, String>? {
        val bar = endpoint.indexOf('|')
        if (bar <= 0) return null
        val id = java.lang.Long.parseUnsignedLong(endpoint.substring(0, bar).takeIf { it.length <= 16 } ?: return null, 16)
        return id to GameWire.cleanName(endpoint.substring(bar + 1))
    }

    /** [read], or null for anything that can't be read. */
    fun readOrNull(endpoint: String): Pair<Long, String>? = runCatching { read(endpoint) }.getOrNull()
}

/**
 * The two tablets through Google Nearby Connections, point to point. One starts a game
 * ([advertise]), the other looks for it ([discover]) and asks to join ([connect]); both are then
 * told the four digits to compare ([Events.asking]) and say yes ([accept]) or no ([reject]).
 * Every callback comes on the main thread.
 */
class NearbyGame(context: Context, private val events: Events) : GameLink {
    interface Events {
        fun found(endpointId: String, name: String)
        fun lost(endpointId: String)
        fun asking(endpointId: String, name: String, digits: String, incoming: Boolean)
        fun connected(endpointId: String)
        fun refused(endpointId: String)
        fun disconnected(endpointId: String)
        fun received(bytes: ByteArray)
        fun failed(what: String)
    }

    private val client: ConnectionsClient? = runCatching { Nearby.getConnectionsClient(context.applicationContext) }.getOrNull()

    /** The tablet connected to now, if any. */
    var endpoint: String? = null
        private set

    /** Nearby can't be used here (no Google Play services). */
    val unavailable: Boolean get() = client == null

    private val strategy = Strategy.P2P_POINT_TO_POINT

    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            events.received(bytes)
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) = Unit
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            events.asking(endpointId, info.endpointName, info.authenticationDigits, info.isIncomingConnection)
        }

        override fun onConnectionResult(endpointId: String, resolution: ConnectionResolution) {
            if (resolution.status.isSuccess) {
                endpoint = endpointId
                events.connected(endpointId)
            } else {
                events.refused(endpointId)
            }
        }

        override fun onDisconnected(endpointId: String) {
            if (endpoint == endpointId) endpoint = null
            events.disconnected(endpointId)
        }
    }

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (info.serviceId == SERVICE_ID) events.found(endpointId, info.endpointName)
        }

        override fun onEndpointLost(endpointId: String) = events.lost(endpointId)
    }

    /** Starts a game others can find, under [endpointName]. */
    fun advertise(endpointName: String) {
        val c = client ?: return events.failed(NO_PLAY_SERVICES)
        c.startAdvertising(endpointName, SERVICE_ID, lifecycle, AdvertisingOptions.Builder().setStrategy(strategy).build())
            .addOnFailureListener { e -> if (!already(e)) fail("advertising", e) }
    }

    /** Looks for games nearby. */
    fun discover() {
        val c = client ?: return events.failed(NO_PLAY_SERVICES)
        c.startDiscovery(SERVICE_ID, discovery, DiscoveryOptions.Builder().setStrategy(strategy).build())
            .addOnFailureListener { e -> if (!already(e)) fail("discovery", e) }
    }

    /** Asks the game [endpointId] to connect, as [endpointName]. */
    fun connect(endpointId: String, endpointName: String) {
        val c = client ?: return events.failed(NO_PLAY_SERVICES)
        c.requestConnection(endpointName, endpointId, lifecycle)
            .addOnFailureListener { e -> if (!already(e)) fail("connecting", e) }
    }

    fun accept(endpointId: String) {
        client?.acceptConnection(endpointId, payloads)?.addOnFailureListener { e -> fail("accepting", e) }
    }

    fun reject(endpointId: String) {
        client?.rejectConnection(endpointId)
    }

    /** No longer found by others, nor looking (once connected). */
    fun quiet() {
        runCatching {
            client?.stopAdvertising()
            client?.stopDiscovery()
        }
    }

    override fun send(bytes: ByteArray) {
        val to = endpoint ?: return
        client?.sendPayload(to, Payload.fromBytes(bytes))?.addOnFailureListener { e -> Log.w(TAG, "a message wasn't sent: ${e.message}") }
    }

    /** Everything stopped: no game offered, none looked for, none connected. */
    fun stop() {
        runCatching {
            client?.stopAdvertising()
            client?.stopDiscovery()
            client?.stopAllEndpoints()
        }
        endpoint = null
    }

    private fun already(e: Exception): Boolean {
        val code = (e as? com.google.android.gms.common.api.ApiException)?.statusCode
        return code == ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING ||
            code == ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING ||
            code == ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT
    }

    private fun fail(what: String, e: Exception) {
        Log.w(TAG, "Nearby $what failed: ${e.message}")
        events.failed(what)
    }

    companion object {
        /** The same on both tablets: only this app's games are found. */
        const val SERVICE_ID = "io.github.drtomasito.doodleden.game"
        const val NO_PLAY_SERVICES = "no Play services"
        private const val TAG = "kid-game"
    }
}
