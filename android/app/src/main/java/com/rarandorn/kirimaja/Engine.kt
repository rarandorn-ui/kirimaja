package com.rarandorn.kirimaja

import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

data class Device(val id: String, val name: String, val type: String, val ip: String, val port: Int, val lastSeen: Long, val ready: Boolean = true)

data class SendItem(val uri: Uri, val name: String, val size: Long)

data class HistItem(val name: String, val size: Long, val time: Long, val dir: String, val peer: String, val status: String)

class Task(val name: String, val total: Long, val dir: String, val peer: String) {
    @Volatile var done: Long = 0L
    @Volatile var status: String = "menunggu"
    @Volatile var speed: Long = 0L
}

object Engine {
    lateinit var app: Context

    private val prefs get() = app.getSharedPreferences("kirimaja", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    val selfId: String by lazy {
        prefs.getString("self_id", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("self_id", it).apply() }
    }

    val selfName: String
        get() = prefs.getString("self_name", null)?.takeIf { it.isNotBlank() } ?: (Build.MODEL ?: "Android")

    fun setSelfName(n: String) {
        val clean = n.trim()
        if (clean.isEmpty()) return
        prefs.edit().putString("self_name", clean).apply()
        try { announce() } catch (_: Exception) { }
        notifyChange()
    }

    val isTv: Boolean by lazy {
        (app.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
    }

    val selfTypeLabel: String get() = if (isTv) "Android TV" else "HP"
    val selfType: String get() = if (isTv) "tv" else "phone"

    val storage: Storage by lazy { Storage(app) }

    val devices = ConcurrentHashMap<String, Device>()
    val active = CopyOnWriteArrayList<Task>()
    val history = CopyOnWriteArrayList<HistItem>()

    @Volatile var receiving = false
    @Volatile var lastError: String? = null
    @Volatile var onChange: (() -> Unit)? = null

    private var udp: DatagramSocket? = null
    private val listening = AtomicBoolean(false)
    private var server: ServerSocket? = null
    private var web: WebServer? = null

    fun init(ctx: Context) {
        app = ctx.applicationContext
        loadHistory()
        if (listening.compareAndSet(false, true)) {
            startUdp()
            startAnnouncer()
        }
    }

    fun notifyChange() {
        main.post { onChange?.invoke() }
    }

    fun localIp(): String {
        try {
            val nis = NetworkInterface.getNetworkInterfaces()
            while (nis.hasMoreElements()) {
                val ni = nis.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                val addrs = ni.inetAddresses
                while (addrs.hasMoreElements()) {
                    val a = addrs.nextElement()
                    if (a is Inet4Address && !a.isLoopbackAddress) {
                        val h = a.hostAddress ?: continue
                        if (!h.startsWith("169.254")) return h
                    }
                }
            }
        } catch (_: Exception) { }
        return ""
    }

    private fun broadcastAddresses(): List<InetAddress> {
        val out = ArrayList<InetAddress>()
        try { out.add(InetAddress.getByName("255.255.255.255")) } catch (_: Exception) { }
        try {
            val nis = NetworkInterface.getNetworkInterfaces()
            while (nis.hasMoreElements()) {
                val ni = nis.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) {
                    val b = ia.broadcast
                    if (b is Inet4Address) out.add(b)
                }
            }
        } catch (_: Exception) { }
        return out
    }

    private fun startUdp() {
        Thread {
            try {
                val s = DatagramSocket(null)
                s.reuseAddress = true
                s.broadcast = true
                s.bind(InetSocketAddress(Proto.UDP_PORT))
                udp = s
                val buf = ByteArray(2048)
                while (listening.get()) {
                    val p = DatagramPacket(buf, buf.size)
                    try {
                        s.receive(p)
                    } catch (e: IOException) {
                        if (!listening.get()) break else continue
                    }
                    try {
                        val txt = String(p.data, p.offset, p.length, Charsets.UTF_8)
                        val j = JSONObject(txt)
                        if (j.optString("magic") != Proto.MAGIC) continue
                        val id = j.optString("id")
                        if (id.isEmpty() || id == selfId) continue
                        val host = p.address?.hostAddress ?: ""
                        devices[id] = Device(id, j.optString("name", "Perangkat"), j.optString("type", "phone"), host, j.optInt("port", Proto.TCP_PORT), System.currentTimeMillis(), j.optBoolean("ready", true))
                        notifyChange()
                    } catch (_: Exception) { }
                }
            } catch (_: Exception) { }
        }.start()
    }

    private fun startAnnouncer() {
        Thread {
            while (listening.get()) {
                try {
                    // Selalu mengirim sinyal supaya perangkat sekitar tetap terlihat,
                    // walaupun mode terima belum aktif.
                    announce()
                    val now = System.currentTimeMillis()
                    var changed = false
                    val it = devices.entries.iterator()
                    while (it.hasNext()) {
                        val e = it.next()
                        if (now - e.value.lastSeen > Proto.DEVICE_TIMEOUT_MS) {
                            it.remove()
                            changed = true
                        }
                    }
                    if (changed) notifyChange()
                } catch (_: Exception) { }
                try { Thread.sleep(Proto.ANNOUNCE_MS) } catch (_: InterruptedException) { }
            }
        }.start()
    }

    private fun announce() {
        val s = udp ?: return
        val j = JSONObject().put("magic", Proto.MAGIC).put("id", selfId).put("name", selfName).put("type", selfType).put("port", Proto.TCP_PORT).put("ready", receiving)
        val data = j.toString().toByteArray(Charsets.UTF_8)
        for (addr in broadcastAddresses()) {
            try { s.send(DatagramPacket(data, data.size, addr, Proto.UDP_PORT)) } catch (_: Exception) { }
        }
    }

    fun startReceive(): Boolean {
        if (receiving) return true
        lastError = null
        return try {
            val s = ServerSocket()
            s.reuseAddress = true
            s.bind(InetSocketAddress(Proto.TCP_PORT))
            server = s
            receiving = true
            Thread { acceptLoop(s) }.start()
            val w = WebServer(app)
            if (w.start()) web = w
            try { announce() } catch (_: Exception) { }
            notifyChange()
            true
        } catch (e: Exception) {
            receiving = false
            lastError = "Tidak bisa membuka port ${Proto.TCP_PORT}: ${e.message}"
            try { server?.close() } catch (_: Exception) { }
            server = null
            notifyChange()
            false
        }
    }

    fun stopReceive() {
        if (!receiving) return
        receiving = false
        try { server?.close() } catch (_: Exception) { }
        server = null
        try { web?.stop() } catch (_: Exception) { }
        web = null
        try { announce() } catch (_: Exception) { }
        notifyChange()
    }

    private fun acceptLoop(s: ServerSocket) {
        while (receiving) {
            val c = try { s.accept() } catch (e: Exception) { break }
            Thread { handleIncoming(c) }.start()
        }
    }

    private fun handleIncoming(sock: Socket) {
        var task: Task? = null
        try {
            sock.soTimeout = 20000
            val input = BufferedInputStream(sock.getInputStream(), 1 shl 16)
            val out = sock.getOutputStream()
            val magic = readLine(input) ?: return
            if (magic != Proto.MAGIC) {
                out.write("ERR\n".toByteArray())
                out.flush()
                return
            }
            val meta = readLine(input) ?: return
            val j = JSONObject(meta)
            val name = sanitizeName(j.optString("name", "file.bin"))
            val size = j.optLong("size", -1L)
            val from = j.optString("from", "Perangkat")
            val os = storage.open(name)
            if (os == null) {
                out.write("ERR\n".toByteArray())
                out.flush()
                return
            }
            out.write("OK\n".toByteArray())
            out.flush()
            val t = Task(name, size, "IN", from)
            t.status = "menerima"
            task = t
            active.add(t)
            notifyChange()
            val buf = ByteArray(1 shl 16)
            var remaining = size
            var lastTick = System.currentTimeMillis()
            var lastBytes = 0L
            os.use { o ->
                while (remaining != 0L) {
                    val want = if (remaining > 0) minOf(buf.size.toLong(), remaining).toInt() else buf.size
                    val r = input.read(buf, 0, want)
                    if (r < 0) break
                    o.write(buf, 0, r)
                    if (remaining > 0) remaining -= r
                    t.done += r
                    val now = System.currentTimeMillis()
                    if (now - lastTick >= 500) {
                        t.speed = (t.done - lastBytes) * 1000 / (now - lastTick)
                        lastTick = now
                        lastBytes = t.done
                        notifyChange()
                    }
                }
                o.flush()
            }
            val ok = remaining <= 0
            active.remove(t)
            addHistory(HistItem(name, t.done, System.currentTimeMillis(), "IN", from, if (ok) "selesai" else "terputus"))
        } catch (e: Exception) {
            val t = task
            if (t != null) {
                active.remove(t)
                addHistory(HistItem(t.name, t.done, System.currentTimeMillis(), "IN", t.peer, "gagal: " + (e.message ?: "error")))
            }
        } finally {
            try { sock.close() } catch (_: Exception) { }
        }
    }

    fun sendTo(device: Device, items: List<SendItem>) {
        Thread {
            for (it in items) {
                val t = Task(it.name, it.size, "OUT", device.name)
                t.status = "menyambung"
                active.add(t)
                notifyChange()
                var sock: Socket? = null
                try {
                    sock = Socket()
                    sock.connect(InetSocketAddress(device.ip, device.port), 8000)
                    sock.soTimeout = 30000
                    val out = BufferedOutputStream(sock.getOutputStream(), 1 shl 16)
                    val input = BufferedInputStream(sock.getInputStream())
                    val meta = JSONObject().put("name", it.name).put("size", it.size).put("from", selfName)
                    out.write((Proto.MAGIC + "\n" + meta.toString() + "\n").toByteArray(Charsets.UTF_8))
                    out.flush()
                    val reply = readLine(input)
                    if (reply != "OK") throw IOException("ditolak penerima (" + (reply ?: "tidak ada balasan") + ")")
                    t.status = "mengirim"
                    val ins = app.contentResolver.openInputStream(it.uri) ?: throw IOException("file tidak bisa dibaca")
                    ins.use { i ->
                        val buf = ByteArray(1 shl 16)
                        var lastTick = System.currentTimeMillis()
                        var lastBytes = 0L
                        while (true) {
                            val r = i.read(buf)
                            if (r < 0) break
                            out.write(buf, 0, r)
                            t.done += r
                            val now = System.currentTimeMillis()
                            if (now - lastTick >= 500) {
                                t.speed = (t.done - lastBytes) * 1000 / (now - lastTick)
                                lastTick = now
                                lastBytes = t.done
                                notifyChange()
                            }
                        }
                        out.flush()
                    }
                    active.remove(t)
                    addHistory(HistItem(it.name, it.size, System.currentTimeMillis(), "OUT", device.name, "selesai"))
                } catch (e: Exception) {
                    active.remove(t)
                    addHistory(HistItem(it.name, t.done, System.currentTimeMillis(), "OUT", device.name, "gagal: " + (e.message ?: "error")))
                } finally {
                    try { sock?.close() } catch (_: Exception) { }
                    notifyChange()
                }
            }
        }.start()
    }

    private fun loadHistory() {
        try {
            val raw = prefs.getString("history", null) ?: return
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                history.add(HistItem(o.optString("name"), o.optLong("size"), o.optLong("time"), o.optString("dir"), o.optString("peer"), o.optString("status")))
            }
        } catch (_: Exception) { }
    }

    private fun saveHistory() {
        try {
            val arr = JSONArray()
            for (h in history) {
                arr.put(JSONObject().put("name", h.name).put("size", h.size).put("time", h.time).put("dir", h.dir).put("peer", h.peer).put("status", h.status))
            }
            prefs.edit().putString("history", arr.toString()).apply()
        } catch (_: Exception) { }
    }

    fun addHistory(h: HistItem) {
        history.add(0, h)
        while (history.size > 100) history.removeAt(history.size - 1)
        saveHistory()
        notifyChange()
    }

    fun clearHistory() {
        history.clear()
        saveHistory()
        notifyChange()
    }
}
