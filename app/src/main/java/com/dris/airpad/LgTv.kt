package com.dris.airpad

import android.content.Context
import android.net.wifi.WifiManager
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Talks to an LG webOS TV over WiFi (SSAP WebSocket, port 3001 wss / 3000 ws)
 * so text can be typed into the TV's on-screen keyboard fields.
 * First connection shows a pairing request on the TV: accept it with the TV remote.
 */
class LgTv(private val ctx: Context, private val onState: (String, Boolean) -> Unit) {

    private val prefs = ctx.getSharedPreferences("airpad", Context.MODE_PRIVATE)

    @Volatile var host: String = prefs.getString("tv_host", "") ?: ""
    @Volatile private var key: String = prefs.getString("tv_key", "") ?: ""
    @Volatile var connected = false
    @Volatile private var connecting = false
    @Volatile private var epoch = 0

    private var ws: WebSocket? = null
    private var counter = 0
    private val client: OkHttpClient = buildClient()

    // ------------------------------------------------------------ connection
    @Synchronized
    fun connect() {
        if (host.isEmpty()) {
            onState("Tap here and enter the TV IP address", false)
            return
        }
        if (connected || connecting) return
        connecting = true
        epoch++
        openSocket(true, epoch)
    }

    fun useHost(h: String) {
        val nh = h.trim()
        if (nh != host) {
            key = ""
            prefs.edit().remove("tv_key").apply()
        }
        host = nh
        prefs.edit().putString("tv_host", nh).apply()
        close()
        connect()
    }

    fun close() {
        epoch++
        try {
            ws?.close(1000, null)
        } catch (_: Exception) {
        }
        ws = null
        connected = false
        connecting = false
    }

    private fun openSocket(tls: Boolean, myEpoch: Int) {
        onState(
            if (key.isEmpty()) "Connecting... accept the request on the TV screen" else "Connecting to TV...",
            false
        )
        val url = if (tls) "wss://$host:3001" else "ws://$host:3000"
        var opened = false
        val req = Request.Builder().url(url).build()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                opened = true
                register(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handle(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (myEpoch != epoch) return
                connected = false
                if (tls && !opened) {
                    openSocket(false, myEpoch)
                } else {
                    connecting = false
                    onState("TV not reachable (" + (t.message ?: "error") + ")", false)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (myEpoch != epoch) return
                connected = false
                connecting = false
                onState("TV disconnected - tap here to reconnect", false)
            }
        })
    }

    private fun register(w: WebSocket) {
        val perms = JSONArray()
            .put("CONTROL_INPUT_TEXT")
            .put("CONTROL_MOUSE_AND_KEYBOARD")
        // unsigned manifest: accepted by old and new (webOS 26) firmware
        val manifest = JSONObject()
            .put("manifestVersion", 1)
            .put("appVersion", "1.1")
            .put("permissions", perms)
        val payload = JSONObject()
            .put("forcePairing", false)
            .put("pairingType", "PROMPT")
            .put("manifest", manifest)
        if (key.isNotEmpty()) payload.put("client-key", key)
        w.send(
            JSONObject()
                .put("type", "register")
                .put("id", "register_0")
                .put("payload", payload)
                .toString()
        )
    }

    private fun handle(text: String) {
        try {
            val m = JSONObject(text)
            val type = m.optString("type")
            val id = m.optString("id")
            val p = m.optJSONObject("payload")
            when (type) {
                "response" -> {
                    if (id == "register_0" && p?.optString("pairingType") == "PROMPT") {
                        onState("Accept the pairing request on the TV (use the TV remote)", false)
                    } else if (id.startsWith("t_") && p?.optBoolean("returnValue", false) == true) {
                        onState("TV connected", true)
                    }
                }
                "registered" -> {
                    val k = p?.optString("client-key") ?: ""
                    if (k.isNotEmpty()) {
                        key = k
                        prefs.edit().putString("tv_key", k).apply()
                    }
                    connected = true
                    connecting = false
                    onState("TV connected", true)
                }
                "error" -> {
                    val err = m.optString("error")
                    if (id == "register_0") {
                        connecting = false
                        if (key.isNotEmpty()) {
                            key = ""
                            prefs.edit().remove("tv_key").apply()
                        }
                        onState("Pairing failed: $err", false)
                    } else if (id.startsWith("t_")) {
                        onState("TV: open a text box on the TV first ($err)", true)
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------------ commands
    private fun request(uri: String, payload: JSONObject) {
        val w = ws
        if (!connected || w == null) {
            connect()
            onState("TV not connected yet - try again in a moment", false)
            return
        }
        counter++
        w.send(
            JSONObject()
                .put("type", "request")
                .put("id", "t_$counter")
                .put("uri", uri)
                .put("payload", payload)
                .toString()
        )
    }

    /** Replaces the whole text of the TV's focused text field (keyboard must be open on the TV). */
    fun setText(text: String) =
        request("ssap://com.webos.service.ime/insertText", JSONObject().put("text", text).put("replace", true))

    fun enter() = request("ssap://com.webos.service.ime/sendEnterKey", JSONObject())

    fun deleteChars(n: Int) =
        request("ssap://com.webos.service.ime/deleteCharacters", JSONObject().put("count", n))

    // ------------------------------------------------------------ find the TV (SSDP)
    fun discover(done: (List<String>) -> Unit) {
        Thread {
            val found = LinkedHashSet<String>()
            var lock: WifiManager.MulticastLock? = null
            try {
                val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                lock = wm.createMulticastLock("airpad")
                lock.setReferenceCounted(false)
                lock.acquire()
                val s = DatagramSocket()
                s.soTimeout = 800
                val msg = ("M-SEARCH * HTTP/1.1\r\n" +
                    "HOST: 239.255.255.250:1900\r\n" +
                    "MAN: \"ssdp:discover\"\r\n" +
                    "MX: 2\r\n" +
                    "ST: urn:lge-com:service:webos-second-screen:1\r\n\r\n").toByteArray()
                val group = InetAddress.getByName("239.255.255.250")
                s.send(DatagramPacket(msg, msg.size, group, 1900))
                val end = System.currentTimeMillis() + 4000
                var resent = false
                val buf = ByteArray(2048)
                while (System.currentTimeMillis() < end) {
                    if (!resent && System.currentTimeMillis() > end - 2500) {
                        s.send(DatagramPacket(msg, msg.size, group, 1900))
                        resent = true
                    }
                    try {
                        val p = DatagramPacket(buf, buf.size)
                        s.receive(p)
                        val ip = p.address.hostAddress
                        if (ip != null) found.add(ip)
                    } catch (_: SocketTimeoutException) {
                    }
                }
                s.close()
            } catch (_: Exception) {
            } finally {
                try {
                    lock?.release()
                } catch (_: Exception) {
                }
            }
            done(found.toList())
        }.start()
    }

    // ------------------------------------------------------------ TLS (the TV uses a self-signed certificate)
    private fun buildClient(): OkHttpClient {
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val sc = SSLContext.getInstance("TLS")
        sc.init(null, arrayOf<TrustManager>(tm), SecureRandom())
        return OkHttpClient.Builder()
            .sslSocketFactory(sc.socketFactory, tm)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(5, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }
}
