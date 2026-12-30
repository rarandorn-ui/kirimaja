import org.json.JSONObject
import java.awt.BorderLayout
import java.awt.Font
import java.awt.GridLayout
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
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
import javax.swing.DefaultListModel
import javax.swing.JButton
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JTextArea
import javax.swing.ListSelectionModel
import javax.swing.SwingUtilities
import javax.swing.Timer
import javax.swing.WindowConstants

const val UDP_PORT = 47820
const val TCP_PORT = 47821
const val MAGIC = "KIRIMAJA/1"

data class Device(val id: String, val name: String, val type: String, val ip: String, val port: Int, var lastSeen: Long)

class MainFrame : JFrame("KirimAja Desktop") {
    val selfId = UUID.randomUUID().toString()
    val selfName = "Laptop " + (System.getProperty("user.name") ?: "")
    val devices = ConcurrentHashMap<String, Device>()
    val logLines = CopyOnWriteArrayList<String>()

    @Volatile var receiving = false
    @Volatile var server: ServerSocket? = null
    var destDir: File = File(File(System.getProperty("user.home") ?: "."), "Downloads/KirimAja")

    val status = JLabel("Terima: MATI")
    val destLabel = JLabel("Folder tujuan: " + destDir.absolutePath)
    val devModel = DefaultListModel<String>()
    val devList = JList<String>(devModel)
    val histArea = JTextArea(10, 50)
    var shown: List<Device> = emptyList()

    init {
        defaultCloseOperation = WindowConstants.EXIT_ON_CLOSE
        layout = BorderLayout()

        val top = JPanel(GridLayout(2, 1))
        status.font = Font("SansSerif", Font.BOLD, 16)
        top.add(status)
        top.add(destLabel)
        add(top, BorderLayout.NORTH)

        devList.selectionMode = ListSelectionModel.SINGLE_SELECTION
        val center = JPanel(BorderLayout())
        center.add(JScrollPane(devList), BorderLayout.CENTER)

        val btns = JPanel(GridLayout(1, 4))
        val bRecv = JButton("Aktifkan Terima")
        val bSendF = JButton("Kirim File")
        val bSendD = JButton("Kirim Folder")
        val bDest = JButton("Folder Tujuan")
        btns.add(bRecv)
        btns.add(bSendF)
        btns.add(bSendD)
        btns.add(bDest)
        center.add(btns, BorderLayout.SOUTH)
        add(center, BorderLayout.CENTER)

        histArea.isEditable = false
        add(JScrollPane(histArea), BorderLayout.SOUTH)

        bRecv.addActionListener { toggleReceive(bRecv) }
        bSendF.addActionListener { sendPicked(false) }
        bSendD.addActionListener { sendPicked(true) }
        bDest.addActionListener { chooseDest() }

        startUdp()
        startAnnouncer()
        Timer(1500) { refreshDevices() }.start()

        setSize(780, 640)
        setLocationRelativeTo(null)
    }

    fun log(s: String) {
        SwingUtilities.invokeLater {
            logLines.add(0, s)
            histArea.text = logLines.joinToString("\n")
        }
    }

    fun refreshDevices() {
        val now = System.currentTimeMillis()
        val alive = devices.values.filter { now - it.lastSeen <= 6000 }.sortedBy { it.name }
        if (alive.map { it.id } == shown.map { it.id }) return
        shown = alive
        val sel = devList.selectedIndex
        devModel.clear()
        for (d in alive) devModel.addElement(d.name + "  -  " + d.type + "  -  " + d.ip)
        if (sel in 0 until devModel.size()) devList.selectedIndex = sel
    }

    fun startUdp() {
        Thread {
            try {
                val s = DatagramSocket(null)
                s.reuseAddress = true
                s.broadcast = true
                s.bind(InetSocketAddress(UDP_PORT))
                val buf = ByteArray(2048)
                while (true) {
                    val p = DatagramPacket(buf, buf.size)
                    try {
                        s.receive(p)
                    } catch (e: Exception) {
                        continue
                    }
                    try {
                        val j = JSONObject(String(p.data, p.offset, p.length, Charsets.UTF_8))
                        if (j.optString("magic") != MAGIC) continue
                        val id = j.optString("id")
                        if (id.isEmpty() || id == selfId) continue
                        val host = p.address.hostAddress ?: ""
                        devices[id] = Device(id, j.optString("name", "Perangkat"), j.optString("type", "phone"), host, j.optInt("port", TCP_PORT), System.currentTimeMillis())
                    } catch (_: Exception) { }
                }
            } catch (e: Exception) {
                log("UDP gagal: " + e.message)
            }
        }.start()
    }

    fun startAnnouncer() {
        Thread {
            while (true) {
                try {
                    if (receiving) announce()
                } catch (_: Exception) { }
                try {
                    Thread.sleep(2000)
                } catch (_: InterruptedException) { }
            }
        }.start()
    }

    fun announce() {
        val j = JSONObject().put("magic", MAGIC).put("id", selfId).put("name", selfName).put("type", "desktop").put("port", TCP_PORT)
        val data = j.toString().toByteArray(Charsets.UTF_8)
        val addrs = ArrayList<InetAddress>()
        addrs.add(InetAddress.getByName("255.255.255.255"))
        val nis = NetworkInterface.getNetworkInterfaces()
        while (nis.hasMoreElements()) {
            val ni = nis.nextElement()
            if (!ni.isUp || ni.isLoopback) continue
            for (ia in ni.interfaceAddresses) {
                val b = ia.broadcast
                if (b is Inet4Address) addrs.add(b)
            }
        }
        val s = DatagramSocket()
        s.broadcast = true
        for (a in addrs) {
            try {
                s.send(DatagramPacket(data, data.size, a, UDP_PORT))
            } catch (_: Exception) { }
        }
        s.close()
    }

    fun toggleReceive(b: JButton) {
        if (receiving) {
            receiving = false
            try { server?.close() } catch (_: Exception) { }
            server = null
            b.text = "Aktifkan Terima"
            status.text = "Terima: MATI"
            log("Mode terima dimatikan")
        } else {
            try {
                val s = ServerSocket()
                s.reuseAddress = true
                s.bind(InetSocketAddress(TCP_PORT))
                server = s
                receiving = true
                Thread { acceptLoop(s) }.start()
                b.text = "Matikan Terima"
                status.text = "Terima: AKTIF - auto-terima ke " + destDir.absolutePath
                log("Mode terima aktif di port " + TCP_PORT)
            } catch (e: Exception) {
                JOptionPane.showMessageDialog(this, "Tidak bisa membuka port " + TCP_PORT + ": " + e.message)
            }
        }
    }

    fun acceptLoop(s: ServerSocket) {
        while (receiving) {
            val c = try {
                s.accept()
            } catch (e: Exception) {
                break
            }
            Thread { handleIncoming(c) }.start()
        }
    }

    fun handleIncoming(sock: Socket) {
        var name = "?"
        var done = 0L
        try {
            sock.soTimeout = 20000
            val input = BufferedInputStream(sock.getInputStream(), 1 shl 16)
            val out = sock.getOutputStream()
            val magic = readLine(input) ?: return
            if (magic != MAGIC) {
                out.write("ERR\n".toByteArray())
                out.flush()
                return
            }
            val meta = JSONObject(readLine(input) ?: return)
            name = sanitize(meta.optString("name", "file.bin"))
            val size = meta.optLong("size", -1L)
            val from = meta.optString("from", "Perangkat")
            destDir.mkdirs()
            val f = uniqueFile(destDir, name)
            out.write("OK\n".toByteArray())
            out.flush()
            val buf = ByteArray(1 shl 16)
            var remaining = size
            FileOutputStream(f).use { o ->
                while (remaining != 0L) {
                    val want = if (remaining > 0) minOf(buf.size.toLong(), remaining).toInt() else buf.size
                    val r = input.read(buf, 0, want)
                    if (r < 0) break
                    o.write(buf, 0, r)
                    if (remaining > 0) remaining -= r
                    done += r
                }
            }
            log("Diterima: " + f.name + " (" + done + " byte) dari " + from)
        } catch (e: Exception) {
            log("Gagal terima " + name + ": " + e.message)
        } finally {
            try { sock.close() } catch (_: Exception) { }
        }
    }

    fun sendPicked(folder: Boolean) {
        val idx = devList.selectedIndex
        if (idx !in shown.indices) {
            JOptionPane.showMessageDialog(this, "Pilih perangkat dulu dari daftar.")
            return
        }
        val dev = shown[idx]
        val files = ArrayList<File>()
        if (folder) {
            val fc = JFileChooser()
            fc.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return
            val root = fc.selectedFile
            root.walkTopDown().forEach { if (it.isFile) files.add(it) }
        } else {
            val fc = JFileChooser()
            fc.setMultiSelectionEnabled(true)
            if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return
            files.addAll(fc.selectedFiles)
        }
        if (files.isEmpty()) return
        Thread {
            for (f in files) sendOne(dev, f)
        }.start()
    }

    fun sendOne(dev: Device, f: File) {
        var sock: Socket? = null
        try {
            sock = Socket()
            sock.connect(InetSocketAddress(dev.ip, dev.port), 8000)
            sock.soTimeout = 30000
            val out = BufferedOutputStream(sock.getOutputStream(), 1 shl 16)
            val input = BufferedInputStream(sock.getInputStream())
            val meta = JSONObject().put("name", f.name).put("size", f.length()).put("from", selfName)
            out.write((MAGIC + "\n" + meta.toString() + "\n").toByteArray(Charsets.UTF_8))
            out.flush()
            val reply = readLine(input)
            if (reply != "OK") throw RuntimeException("ditolak penerima: " + reply)
            FileInputStream(f).use { i ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val r = i.read(buf)
                    if (r < 0) break
                    out.write(buf, 0, r)
                }
                out.flush()
            }
            log("Terkirim: " + f.name + " -> " + dev.name)
        } catch (e: Exception) {
            log("Gagal kirim " + f.name + ": " + e.message)
        } finally {
            try { sock?.close() } catch (_: Exception) { }
        }
    }

    fun chooseDest() {
        val fc = JFileChooser()
        fc.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            destDir = fc.selectedFile
            destLabel.text = "Folder tujuan: " + destDir.absolutePath
            if (receiving) status.text = "Terima: AKTIF - auto-terima ke " + destDir.absolutePath
        }
    }
}

fun readLine(input: InputStream): String? {
    val sb = StringBuilder()
    while (true) {
        val b = input.read()
        if (b < 0) return if (sb.isEmpty()) null else sb.toString()
        if (b == '\n'.code) return sb.toString()
        if (b != '\r'.code) {
            sb.append(b.toChar())
            if (sb.length > 16384) return null
        }
    }
}

fun sanitize(raw: String): String {
    var n = raw.replace('\\', '/').substringAfterLast('/')
    n = n.replace(Regex("[\\x00-\\x1f<>:\"|?*]"), "_").trim().trim('.')
    if (n.isEmpty()) n = "file.bin"
    return n
}

fun uniqueFile(dir: File, name: String): File {
    var f = File(dir, name)
    var i = 1
    val dot = name.lastIndexOf('.')
    while (f.exists()) {
        f = if (dot > 0) File(dir, name.substring(0, dot) + " (" + i + ")" + name.substring(dot)) else File(dir, name + " (" + i + ")")
        i++
    }
    return f
}

fun main() {
    SwingUtilities.invokeLater { MainFrame().isVisible = true }
}
