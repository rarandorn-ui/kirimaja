package com.rarandorn.kirimaja

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private enum class Screen { HOME, PICK, DEVICES, TRANSFERS, RECEIVE, SETTINGS }

    private var screen = Screen.HOME
    private val picked = ArrayList<SendItem>()
    private var transferListBox: LinearLayout? = null
    private var recvProgressBox: LinearLayout? = null
    private var newestFirst = true
    private var paused = false

    companion object {
        const val REQ_DOC = 11
        const val REQ_SEND_TREE = 12
        const val REQ_DEST_TREE = 13

        val C_NAVY = 0xFF1A1E3A.toInt()
        val C_NAVY_DK = 0xFF141733.toInt()
        val C_LINE = 0xFF2B3052.toInt()
        val C_CYAN = 0xFF00D0E8.toInt()
        val C_WHITE = 0xFFFFFFFF.toInt()
        val C_GREY = 0xFF9DA3B8.toInt()
        val C_PURPLE = 0xFFC95BF0.toInt()
        val C_TRACK = 0xFF343A5E.toInt()
        val C_RED = 0xFFFF6B6B.toInt()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Engine.init(applicationContext)
        Engine.onChange = { runOnUiThread { if (!isFinishing && !isDestroyed) onEngineChange() } }
        render()
    }

    override fun onStart() {
        super.onStart()
        // Baru v0.3.0: penerima selalu siaga otomatis selama layar KirimAja terbuka.
        paused = false
        if (!Engine.startReceive()) {
            toast(Engine.lastError ?: "Gagal mengaktifkan mode terima")
        }
        render()
    }

    override fun onStop() {
        super.onStop()
        // Batas aman: port ditutup begitu aplikasi ditinggal.
        Engine.stopReceive()
    }

    override fun onDestroy() {
        Engine.onChange = null
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when (screen) {
            Screen.HOME -> super.onBackPressed()
            Screen.PICK -> { screen = Screen.HOME; render() }
            Screen.DEVICES -> { screen = Screen.PICK; render() }
            else -> { screen = Screen.HOME; render() }
        }
    }

    private fun onEngineChange() {
        // File masuk saat pengguna masih di Home -> pindah otomatis ke daftar transfer.
        if (screen == Screen.HOME && Engine.active.any { it.dir == "IN" }) {
            screen = Screen.TRANSFERS
            render()
            return
        }
        if (screen == Screen.TRANSFERS && transferListBox != null) {
            fillTransfers()
            return
        }
        if (screen == Screen.RECEIVE && recvProgressBox != null && Engine.receiving) {
            fillReceiveProgress()
            return
        }
        render()
    }

    private fun render() {
        transferListBox = null
        recvProgressBox = null
        val v: View = when (screen) {
            Screen.HOME -> buildHome()
            Screen.PICK -> buildPick()
            Screen.DEVICES -> buildDevices()
            Screen.TRANSFERS -> buildTransfers()
            Screen.RECEIVE -> buildReceive()
            Screen.SETTINGS -> buildSettings()
        }
        setContentView(v)
    }

    // ---------- HOME: layar pecah SEND / RECEIVE ----------

    private fun buildHome(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(C_NAVY)
        val tv = Engine.isTv
        val topCyan = !tv
        val sendBg = if (topCyan) C_CYAN else C_NAVY
        val sendFg = if (topCyan) C_NAVY else C_CYAN
        val recvBg = if (topCyan) C_NAVY else C_CYAN
        val recvFg = if (topCyan) C_CYAN else C_NAVY
        val send = sendHalf(sendBg, sendFg, if (tv) 92f else 58f)
        val recv = receiveHalf(recvBg, recvFg, if (tv) 70f else 42f)
        root.addView(send, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(recv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun sendHalf(bg: Int, fg: Int, size: Float): FrameLayout {
        val fl = FrameLayout(this)
        fl.setBackgroundColor(bg)
        val t = txt("SEND", size, fg, true, true)
        t.gravity = Gravity.CENTER
        t.letterSpacing = 0.03f
        fl.addView(t, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val gear = ImageButton(this)
        gear.setImageResource(R.drawable.ic_settings)
        gear.setColorFilter(fg)
        gear.background = null
        gear.setPadding(dp(10), dp(10), dp(10), dp(10))
        gear.contentDescription = "Setelan"
        gear.setOnClickListener { screen = Screen.SETTINGS; render() }
        val glp = FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END or Gravity.TOP)
        glp.topMargin = dp(8)
        glp.rightMargin = dp(8)
        fl.addView(gear, glp)
        fl.isFocusable = true
        fl.isClickable = true
        fl.setOnClickListener { onSendClicked() }
        fl.setOnFocusChangeListener { _, has -> fl.setForeground(if (has) focusBorder() else null) }
        return fl
    }

    private fun receiveHalf(bg: Int, fg: Int, size: Float): FrameLayout {
        val fl = FrameLayout(this)
        fl.setBackgroundColor(bg)
        val tv = Engine.isTv
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        val label = txt("RECEIVE", size, fg, true, true)
        label.gravity = Gravity.CENTER
        label.letterSpacing = 0.03f
        box.addView(label)

        val ip = Engine.localIp()
        val addr = if (ip.isEmpty()) "" else ip + ":" + Proto.HTTP_PORT
        val errColor = if (tv) C_NAVY else C_RED
        val chipText: String
        val chipColor: Int
        val showDot: Boolean
        val subText: String
        val subColor: Int
        if (paused) {
            chipText = "DIJEDA SEMENTARA"
            chipColor = fg
            showDot = false
            subText = "Ketuk untuk menerima lagi"
            subColor = fg
        } else if (Engine.receiving) {
            chipText = "SIAP MENERIMA · OTOMATIS"
            chipColor = fg
            showDot = true
            subText = if (addr.isEmpty()) "Tidak ada Wi-Fi" else addr
            subColor = fg
        } else {
            chipText = Engine.lastError ?: "TIDAK AKTIF"
            chipColor = errColor
            showDot = false
            subText = "Ketuk untuk mencoba lagi"
            subColor = errColor
        }
        val chip = statusChip(chipText, chipColor, showDot, if (tv) 15f else 11f)
        val clp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        clp.topMargin = dp(if (tv) 10 else 8)
        box.addView(chip, clp)
        val sub = txt(subText, if (tv) 14f else 11f, subColor)
        sub.gravity = Gravity.CENTER
        val slp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        slp.topMargin = dp(if (tv) 8 else 6)
        box.addView(sub, slp)

        fl.addView(box, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        fl.isFocusable = true
        fl.isClickable = true
        fl.setOnClickListener { onReceiveClicked() }
        fl.setOnFocusChangeListener { _, has -> fl.setForeground(if (has) focusBorder() else null) }
        return fl
    }

    private fun statusChip(label: String, color: Int, dot: Boolean, textSize: Float): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.HORIZONTAL
        c.gravity = Gravity.CENTER_VERTICAL
        c.setPadding(dp(12), dp(5), dp(12), dp(5))
        c.background = rounded(0x00000000, color, 1, 20)
        if (dot) {
            val d = View(this)
            d.background = rounded(color, color, 0, 4)
            val dlp = LinearLayout.LayoutParams(dp(8), dp(8))
            dlp.marginEnd = dp(7)
            c.addView(d, dlp)
        }
        val t = txt(label, textSize, color, true)
        t.isSingleLine = true
        if (textSize >= 14f) t.letterSpacing = 0.04f
        c.addView(t)
        return c
    }

    private fun focusBorder(): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.setColor(0x00000000)
        d.setStroke(dp(4), C_WHITE)
        return d
    }

    private fun onSendClicked() {
        picked.clear()
        screen = Screen.PICK
        render()
    }

    private fun onReceiveClicked() {
        paused = false
        if (!Engine.startReceive()) {
            toast(Engine.lastError ?: "Gagal mengaktifkan mode terima")
            render()
            return
        }
        screen = Screen.RECEIVE
        render()
    }

    private fun pauseReceive() {
        paused = true
        Engine.stopReceive()
        render()
    }

    private fun resumeReceive() {
        paused = false
        if (!Engine.startReceive()) toast(Engine.lastError ?: "Gagal mengaktifkan mode terima")
        render()
    }

    // ---------- SELECT FILE ----------

    private fun buildPick(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(C_NAVY)
        root.addView(topBar("Select file", { screen = Screen.HOME; render() }))
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setBackgroundColor(C_NAVY)
        col.addView(optionRow(R.drawable.ic_file, "File", "Pilih satu atau banyak file", "Multi") { pickDoc("*/*", null) })
        col.addView(optionRow(R.drawable.ic_folder, "Folder", "Kirim semua isi folder", "1 folder") { pickFolderSend() })
        col.addView(optionRow(R.drawable.ic_android, "APK", "Pasang di TV (sideload)", ".apk") { pickDoc("*/*", arrayOf("application/vnd.android.package-archive", "application/octet-stream", "application/zip")) })
        col.addView(optionRow(R.drawable.ic_image, "Image", "Foto & screenshot", "image") { pickDoc("image/*", null) })
        col.addView(optionRow(R.drawable.ic_video, "Video", "Film & rekaman", "video") { pickDoc("video/*", null) })
        col.addView(optionRow(R.drawable.ic_music, "Audio", "Musik & suara", "audio") { pickDoc("audio/*", null) })
        val sv = ScrollView(this)
        sv.setBackgroundColor(C_NAVY)
        sv.isFillViewport = true
        sv.addView(col)
        root.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    // ---------- PILIH PERANGKAT TUJUAN ----------

    private fun buildDevices(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(C_NAVY)
        root.addView(topBar("Send with KirimAja", { screen = Screen.PICK; render() }))
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(8), dp(16), dp(16))
        col.addView(txt("Select a device from the list below to receive the transfer:", 15f, C_CYAN), widthWithTop(0))
        var total = 0L
        for (i in picked) if (i.size > 0) total += i.size
        val sum = txt(picked.size.toString() + " file dipilih  -  " + fmtBytes(total), 12f, C_GREY)
        col.addView(sum, widthWithTop(dp(6)))
        val now = System.currentTimeMillis()
        val list = Engine.devices.values
            .filter { now - it.lastSeen <= Proto.DEVICE_TIMEOUT_MS }
            .sortedWith(compareByDescending<Device> { it.ready }.thenBy { it.name.lowercase() })
        if (list.isEmpty()) {
            val empty = txt("Tidak ada perangkat ditemukan.\nBuka KirimAja di HP/TV tujuan dan pastikan Wi-Fi-nya sama. Penerimaan di perangkat tujuan aktif otomatis selama aplikasinya terbuka.", 13f, C_GREY)
            empty.setPadding(0, dp(40), 0, 0)
            col.addView(empty, widthWithTop(dp(10)))
        }
        for (d in list) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(0, dp(12), 0, dp(12))
            val iconRes = when (d.type) {
                "tv" -> R.drawable.ic_device_tv
                "desktop" -> R.drawable.ic_device_laptop
                else -> R.drawable.ic_device_phone
            }
            val ic = icon(iconRes, 36, if (d.ready) C_CYAN else C_GREY)
            (ic.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(16)
            row.addView(ic)
            val c = LinearLayout(this)
            c.orientation = LinearLayout.VERTICAL
            c.addView(txt(d.name, 16f, if (d.ready) C_WHITE else C_GREY, true))
            c.addView(txt(d.ip + (if (d.ready) "" else "  -  belum aktif"), 13f, C_GREY))
            row.addView(c, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.isClickable = true
            row.isFocusable = true
            row.setOnClickListener {
                if (!d.ready) toast("Buka KirimAja di " + d.name + " dulu. Penerimaan otomatis aktif begitu aplikasinya terbuka.")
                else sendTo(d)
            }
            col.addView(row)
            col.addView(divider())
        }
        if (list.isNotEmpty()) {
            val hint = txt("Di perangkat tujuan cukup buka KirimAja, penerimaan aktif otomatis tanpa menekan RECEIVE.", 12f, C_GREY)
            hint.setPadding(0, dp(16), 0, 0)
            col.addView(hint, widthWithTop(0))
        }
        val sv = ScrollView(this)
        sv.setBackgroundColor(C_NAVY)
        sv.isFillViewport = true
        sv.addView(col)
        root.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun sendTo(d: Device) {
        val items = ArrayList(picked)
        if (items.isEmpty()) { toast("Belum ada file dipilih"); return }
        picked.clear()
        toast("Mengirim " + items.size + " file ke " + d.name)
        Engine.sendTo(d, items)
        screen = Screen.TRANSFERS
        render()
    }

    // ---------- DAFTAR TRANSFER ----------

    private fun buildTransfers(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(C_NAVY)
        root.addView(topBar("KirimAja", { screen = Screen.HOME; render() }, R.drawable.ic_sort, C_WHITE) { newestFirst = !newestFirst; render() })
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val sv = ScrollView(this)
        sv.setBackgroundColor(C_NAVY)
        sv.isFillViewport = true
        sv.addView(box)
        root.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        transferListBox = box
        fillTransfers()
        return root
    }

    private fun fillTransfers() {
        val box = transferListBox ?: return
        box.removeAllViews()
        for (t in Engine.active.toList()) {
            val pct = if (t.total > 0) ((t.done * 100) / t.total).toInt().coerceIn(0, 100) else 0
            val isOut = t.dir == "OUT"
            val title = (if (isOut) "To " else "From ") + t.peer + " : " + t.name
            val status = when (t.status) {
                "mengirim", "menerima" -> "Transferring: " + pct + "%"
                "menyambung" -> "Connecting..."
                "menunggu" -> "Waiting..."
                else -> t.status
            }
            box.addView(transferRow(if (isOut) R.drawable.ic_upload else R.drawable.ic_download, title, status, C_GREY, pct, fmtBytes(t.done) + " / " + fmtBytes(t.total)))
        }
        val hist = Engine.history.toList()
        val sorted = if (newestFirst) hist.sortedByDescending { it.time } else hist.sortedBy { it.time }
        for (h in sorted) {
            val isOut = h.dir == "OUT"
            val title = (if (isOut) "To " else "From ") + h.peer + " : " + h.name
            val ok = h.status == "selesai"
            box.addView(transferRow(if (isOut) R.drawable.ic_upload else R.drawable.ic_download, title, if (ok) "Completed" else h.status, if (ok) C_PURPLE else C_RED, if (ok) 100 else 0, fmtBytes(h.size)))
        }
        if (Engine.active.isEmpty() && sorted.isEmpty()) {
            val t = txt("No transfers in progress", 14f, C_GREY)
            t.gravity = Gravity.CENTER
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(140)
            box.addView(t, lp)
        }
    }

    private fun transferRow(iconRes: Int, title: String, status: String, statusColor: Int, pct: Int, sizeText: String): View {
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL
        val row = LinearLayout(this)
        row.orientation = LinearLayout.VERTICAL
        row.setPadding(dp(16), dp(14), dp(16), dp(12))
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        val ic = icon(iconRes, 30, C_CYAN)
        (ic.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(14)
        top.addView(ic)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(txt(title, 15f, C_WHITE, true))
        col.addView(txt(status, 13f, statusColor))
        top.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(top)
        val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        pb.max = 1000
        pb.progress = pct * 10
        pb.progressTintList = ColorStateList.valueOf(C_CYAN)
        pb.progressBackgroundTintList = ColorStateList.valueOf(C_TRACK)
        val plp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4))
        plp.topMargin = dp(10)
        row.addView(pb, plp)
        val slp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        slp.topMargin = dp(6)
        row.addView(txt(sizeText, 12f, C_GREY), slp)
        wrap.addView(row)
        wrap.addView(divider())
        return wrap
    }

    // ---------- LAYAR RECEIVE ----------

    private fun buildReceive(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(C_NAVY)
        root.addView(topBar("Receive", { screen = Screen.HOME; render() }))
        val on = Engine.receiving
        val ip = Engine.localIp()
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(dp(24), dp(16), dp(24), dp(24))
        col.addView(icon(R.drawable.ic_download, 84, C_CYAN), topMarginLp(dp(24)))
        val titleText = when {
            paused -> "Receive is paused"
            on -> "Waiting for files..."
            else -> "Receive is off"
        }
        val title = txt(titleText, 28f, C_CYAN, true, true)
        title.gravity = Gravity.CENTER
        col.addView(title, topMarginLp(dp(10)))
        val name = txt(Engine.selfName, 18f, C_WHITE, true)
        name.gravity = Gravity.CENTER
        col.addView(name, topMarginLp(dp(14)))
        val sub = txt((if (ip.isEmpty()) "Tidak ada Wi-Fi" else ip) + "  -  " + Engine.selfTypeLabel, 13f, C_GREY)
        col.addView(sub, topMarginLp(dp(2)))
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(dp(14), dp(12), dp(14), dp(12))
        card.background = rounded(C_NAVY_DK, C_CYAN, 1, 6)
        val r1 = LinearLayout(this)
        r1.orientation = LinearLayout.HORIZONTAL
        r1.gravity = Gravity.CENTER_VERTICAL
        val fIc = icon(R.drawable.ic_folder, 28, C_CYAN)
        (fIc.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(12)
        r1.addView(fIc)
        val c1 = LinearLayout(this)
        c1.orientation = LinearLayout.VERTICAL
        c1.addView(txt("SAVE TO", 11f, C_GREY, true))
        c1.addView(txt(Engine.storage.folderLabel(), 14f, C_CYAN, true))
        r1.addView(c1, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(r1)
        card.setOnClickListener { pickDestTree() }
        col.addView(card, widthWithTop(dp(26)))
        val url = "http://" + ip + ":" + Proto.HTTP_PORT
        val card2 = LinearLayout(this)
        card2.orientation = LinearLayout.HORIZONTAL
        card2.gravity = Gravity.CENTER_VERTICAL
        card2.setPadding(dp(14), dp(12), dp(14), dp(12))
        card2.background = rounded(C_NAVY_DK, C_CYAN, 1, 6)
        val gIc = icon(R.drawable.ic_globe, 28, C_CYAN)
        (gIc.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(12)
        card2.addView(gIc)
        val c2 = LinearLayout(this)
        c2.orientation = LinearLayout.VERTICAL
        c2.addView(txt("FROM COMPUTER", 11f, C_GREY, true))
        c2.addView(txt(if (ip.isEmpty()) "Sambungkan ke Wi-Fi" else url, 14f, C_CYAN, true))
        card2.addView(c2, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card2.setOnClickListener { if (ip.isNotEmpty()) copyText(url) }
        col.addView(card2, widthWithTop(dp(12)))

        // Kartu progres file yang sedang masuk (baru v0.3.0).
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        col.addView(box, widthWithTop(dp(4)))
        recvProgressBox = box
        fillReceiveProgress()

        // Pengganti tombol Start/Stop: penanda status + tombol jeda sementara.
        val chipLabel = when {
            paused -> "DIJEDA SEMENTARA"
            on -> "AKTIF OTOMATIS SELAMA DI LAYAR"
            else -> Engine.lastError ?: "TIDAK AKTIF"
        }
        val chip = statusChip(chipLabel, if (paused || on) C_CYAN else C_RED, on, 11f)
        val chipWrap = LinearLayout(this)
        chipWrap.orientation = LinearLayout.HORIZONTAL
        chipWrap.gravity = Gravity.CENTER_HORIZONTAL
        chipWrap.addView(chip)
        col.addView(chipWrap, widthWithTop(dp(18)))

        val ghostLabel = if (paused) "Lanjutkan" else "Jeda sementara"
        val ghostActive = paused || on
        val ghost = txt(ghostLabel, 13f, if (ghostActive) C_GREY else C_TRACK, false)
        ghost.gravity = Gravity.CENTER
        ghost.setPadding(dp(18), dp(8), dp(18), dp(8))
        ghost.background = rounded(0x00000000, C_LINE, 1, 20)
        ghost.isFocusable = true
        ghost.isClickable = ghostActive
        ghost.setOnClickListener {
            if (paused) resumeReceive()
            else if (Engine.receiving) pauseReceive()
        }
        val ghostWrap = LinearLayout(this)
        ghostWrap.orientation = LinearLayout.HORIZONTAL
        ghostWrap.gravity = Gravity.CENTER_HORIZONTAL
        ghostWrap.addView(ghost)
        col.addView(ghostWrap, widthWithTop(dp(12)))

        val note = txt("File disimpan otomatis tanpa konfirmasi dan tanpa PIN.\nPenerimaan aktif selama layar KirimAja terbuka.", 12f, C_GREY)
        note.gravity = Gravity.CENTER
        col.addView(note, topMarginLp(dp(14)))
        val sv = ScrollView(this)
        sv.setBackgroundColor(C_NAVY)
        sv.isFillViewport = true
        sv.addView(col)
        root.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun fillReceiveProgress() {
        val box = recvProgressBox ?: return
        box.removeAllViews()
        val incoming = Engine.active.filter { it.dir == "IN" }
        for (t in incoming) {
            val pct = if (t.total > 0) ((t.done * 100) / t.total).toInt().coerceIn(0, 100) else 0
            val card = LinearLayout(this)
            card.orientation = LinearLayout.VERTICAL
            card.setPadding(dp(14), dp(12), dp(14), dp(10))
            card.background = rounded(C_NAVY_DK, C_CYAN, 1, 8)
            val top = LinearLayout(this)
            top.orientation = LinearLayout.HORIZONTAL
            top.gravity = Gravity.CENTER_VERTICAL
            val ic = icon(R.drawable.ic_download, 26, C_CYAN)
            (ic.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(12)
            top.addView(ic)
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            col.addView(txt("From " + t.peer + " : " + t.name, 14f, C_WHITE, true))
            col.addView(txt("Transferring: " + pct + "%", 12.5f, C_GREY))
            top.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(top)
            val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
            pb.max = 1000
            pb.progress = pct * 10
            pb.progressTintList = ColorStateList.valueOf(C_CYAN)
            pb.progressBackgroundTintList = ColorStateList.valueOf(C_TRACK)
            val plp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4))
            plp.topMargin = dp(9)
            card.addView(pb, plp)
            val slp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            slp.topMargin = dp(6)
            card.addView(txt(fmtBytes(t.done) + " / " + fmtBytes(t.total), 11.5f, C_GREY), slp)
            box.addView(card, widthWithTop(dp(10)))
        }
    }

    // ---------- SETELAN ----------

    private fun buildSettings(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(C_NAVY)
        root.addView(topBar("Settings", { screen = Screen.HOME; render() }))
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(optionRow(R.drawable.ic_folder, "Save to", Engine.storage.folderLabel(), "") { pickDestTree() })
        col.addView(optionRow(R.drawable.ic_device_phone, "Device name", Engine.selfName, "") { renameDialog() })
        val ip = Engine.localIp()
        val url = "http://" + ip + ":" + Proto.HTTP_PORT
        col.addView(optionRow(R.drawable.ic_globe, "Web sender", url, "Copy") { copyText(url) })
        col.addView(optionRow(R.drawable.ic_history, "Clear history", Engine.history.size.toString() + " items", "") {
            Engine.clearHistory()
            toast("Riwayat dihapus")
            render()
        })
        col.addView(optionRow(R.drawable.ic_android, "About", "", "") { toast("KirimAja 0.3.0") })
        val sv = ScrollView(this)
        sv.setBackgroundColor(C_NAVY)
        sv.isFillViewport = true
        sv.addView(col)
        root.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun renameDialog() {
        val edit = EditText(this)
        edit.setSingleLine(true)
        edit.inputType = InputType.TYPE_CLASS_TEXT
        edit.setText(Engine.selfName)
        edit.setSelection(edit.text.length)
        val box = FrameLayout(this)
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(edit)
        AlertDialog.Builder(this)
            .setTitle("Device name")
            .setView(box)
            .setPositiveButton("Simpan") { _, _ ->
                val n = edit.text.toString().trim()
                if (n.isNotEmpty()) {
                    Engine.setSelfName(n)
                    toast("Nama perangkat: " + Engine.selfName)
                    render()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // ---------- FUNGSI BANTU UI ----------

    private fun topBar(title: String, onBack: () -> Unit, actionIcon: Int = 0, actionTint: Int = C_WHITE, onAction: (() -> Unit)? = null): LinearLayout {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(C_NAVY)
        bar.setPadding(dp(4), 0, dp(4), 0)
        val back = ImageButton(this)
        back.setImageResource(R.drawable.ic_back)
        back.setColorFilter(C_WHITE)
        back.background = null
        back.setPadding(dp(12), dp(12), dp(12), dp(12))
        back.contentDescription = "Back"
        back.setOnClickListener { onBack() }
        bar.addView(back, LinearLayout.LayoutParams(dp(48), dp(48)))
        val tv = txt(title, 20f, C_WHITE, true)
        tv.isSingleLine = true
        tv.ellipsize = TextUtils.TruncateAt.END
        tv.setPadding(dp(6), 0, 0, 0)
        bar.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (actionIcon != 0 && onAction != null) {
            val b = ImageButton(this)
            b.setImageResource(actionIcon)
            b.setColorFilter(actionTint)
            b.background = null
            b.setPadding(dp(12), dp(12), dp(12), dp(12))
            b.setOnClickListener { onAction() }
            bar.addView(b, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        return bar
    }

    private fun optionRow(iconRes: Int, title: String, sub: String, right: String, onClick: () -> Unit): View {
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(16), dp(12), dp(16), dp(12))
        val ic = icon(iconRes, 34, C_CYAN)
        (ic.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(16)
        row.addView(ic)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(txt(title, 16f, C_CYAN, true))
        if (sub.isNotEmpty()) col.addView(txt(sub, 12.5f, C_WHITE))
        row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (right.isNotEmpty()) {
            val r = txt(right, 12f, C_GREY)
            val rlp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            rlp.marginStart = dp(8)
            row.addView(r, rlp)
        }
        row.isClickable = true
        row.isFocusable = true
        row.setOnClickListener { onClick() }
        wrap.addView(row)
        wrap.addView(divider())
        return wrap
    }

    private fun txt(t: String, sp: Float, color: Int, bold: Boolean = false, condensed: Boolean = false): TextView {
        val v = TextView(this)
        v.text = t
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        v.setTextColor(color)
        if (condensed) v.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        else if (bold) v.typeface = Typeface.DEFAULT_BOLD
        v.setLineSpacing(0f, 1.1f)
        return v
    }

    private fun icon(res: Int, sizeDp: Int, tint: Int): ImageView {
        val v = ImageView(this)
        v.setImageResource(res)
        v.setColorFilter(tint)
        v.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        return v
    }

    private fun divider(): View {
        val v = View(this)
        v.setBackgroundColor(C_LINE)
        v.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
        return v
    }

    private fun rounded(bg: Int, stroke: Int, strokeDp: Int, radiusDp: Int): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.setColor(bg)
        d.cornerRadius = dp(radiusDp).toFloat()
        if (strokeDp > 0) d.setStroke(dp(strokeDp), stroke)
        return d
    }

    private fun topMarginLp(top: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.topMargin = top
        return lp
    }

    private fun widthWithTop(top: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.topMargin = top
        return lp
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun copyText(s: String) {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("KirimAja", s))
            toast("Disalin: " + s)
        } catch (_: Exception) {
            toast(s)
        }
    }

    // ---------- PEMILIH FILE ----------

    private fun pickDestTree() {
        try {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            startActivityForResult(i, REQ_DEST_TREE)
        } catch (e: Exception) {
            toast("Pemilih folder tidak tersedia: " + e.message)
        }
    }

    private fun pickFolderSend() {
        try {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivityForResult(i, REQ_SEND_TREE)
        } catch (e: Exception) {
            toast("Pemilih folder tidak tersedia")
        }
    }

    private fun pickDoc(mime: String, extra: Array<String>?) {
        try {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = mime
            if (extra != null) i.putExtra(Intent.EXTRA_MIME_TYPES, extra)
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivityForResult(i, REQ_DOC)
        } catch (e: Exception) {
            toast("Tidak bisa membuka pemilih file")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            REQ_DOC -> {
                val items = ArrayList<SendItem>()
                val clip = data.clipData
                if (clip != null) {
                    for (i in 0 until clip.itemCount) {
                        val u = clip.getItemAt(i).uri ?: continue
                        items.add(SendItem(u, SafUtil.nameOf(this, u), SafUtil.sizeOf(this, u)))
                    }
                } else {
                    val u = data.data
                    if (u != null) items.add(SendItem(u, SafUtil.nameOf(this, u), SafUtil.sizeOf(this, u)))
                }
                if (items.isEmpty()) { toast("Tidak ada file dipilih"); return }
                picked.clear()
                picked.addAll(items)
                screen = Screen.DEVICES
                render()
            }
            REQ_SEND_TREE -> {
                val tree = data.data ?: return
                try { contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
                val items = SafUtil.listTree(this, tree)
                if (items.isEmpty()) { toast("Folder kosong atau tidak bisa dibaca"); return }
                picked.clear()
                picked.addAll(items)
                screen = Screen.DEVICES
                render()
            }
            REQ_DEST_TREE -> {
                val tree = data.data ?: return
                try { contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_: Exception) { }
                Engine.storage.setTree(tree)
                toast("Folder tujuan disimpan: " + Engine.storage.folderLabel())
                render()
            }
        }
    }
}
