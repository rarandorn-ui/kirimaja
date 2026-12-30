package com.rarandorn.kirimaja

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var root: LinearLayout
    private var pendingDevice: Device? = null

    companion object {
        const val REQ_FILES = 11
        const val REQ_SEND_TREE = 12
        const val REQ_DEST_TREE = 13
        const val C_BG = 0xFF0F1219.toInt()
        const val C_TXT = 0xFFEEF1F8.toInt()
        const val C_MUTED = 0xFF98A2B8.toInt()
        const val C_ACCENT = 0xFF4F46E5.toInt()
        const val C_OK = 0xFF12946A.toInt()
        const val C_DARKBTN = 0xFF1B2030.toInt()
        const val C_DARKTXT = 0xFFDBE1F2.toInt()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Engine.init(applicationContext)
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(C_BG)
        scroll.isFillViewport = true
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val p = dp(20)
        root.setPadding(p, p, p, p)
        scroll.addView(root)
        setContentView(scroll)
        Engine.onChange = { runOnUiThread { if (!isFinishing) render() } }
        render()
    }

    override fun onStart() {
        super.onStart()
        if (isAutoReceive()) Engine.startReceive()
    }

    override fun onStop() {
        super.onStop()
        Engine.stopReceive()
    }

    private fun isAutoReceive(): Boolean = getSharedPreferences("kirimaja", MODE_PRIVATE).getBoolean("auto_receive", false)
    private fun setAutoReceive(v: Boolean) { getSharedPreferences("kirimaja", MODE_PRIVATE).edit().putBoolean("auto_receive", v).apply() }

    private fun render() {
        root.removeAllViews()
        buildHeader()
        buildReceive()
        buildFolder()
        buildTransfers()
        buildDevices()
        buildHistory()
    }

    private fun buildHeader() {
        root.addView(label("KirimAja", 28f, true, C_TXT))
        val ip = Engine.localIp()
        val conn = if (ip.isNotEmpty()) " - " + ip else " - tidak terhubung ke Wi-Fi"
        root.addView(label(Engine.selfName + " - " + Engine.selfTypeLabel + conn, 13f, false, C_MUTED, 4))
        root.addView(space(10))
    }

    private fun buildReceive() {
        val on = Engine.receiving
        val b = action(if (on) "\u25CF  TERIMA FILE: AKTIF" else "\u25CB  TERIMA FILE: MATI", if (on) C_OK else C_ACCENT, Color.WHITE) { toggleReceive() }
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        root.addView(b, lp(LinearLayout.LayoutParams.MATCH_PARENT, dp(68)))
        root.addView(space(6))
        val ip = Engine.localIp()
        val msg = if (on) "Auto-terima aktif: file dari HP/TV/laptop langsung disimpan, tanpa konfirmasi dan tanpa PIN.\nWeb pengirim di laptop: buka http://" + ip + ":" + Proto.HTTP_PORT
        else "Ketuk untuk aktifkan penerimaan otomatis. Mode ini hanya menyala selama layar KirimAja terbuka."
        root.addView(label(msg, 14f, false, if (on) 0xFF9FF3D4.toInt() else C_MUTED))
        root.addView(space(14))
        root.addView(divider())
        root.addView(space(10))
    }

    private fun buildFolder() {
        root.addView(label("Folder tujuan", 18f, true, C_TXT))
        root.addView(label(Engine.storage.folderLabel(), 15f, false, C_TXT, 2))
        root.addView(label("File yang diterima otomatis disimpan ke folder ini. Di Android 11+ folder kartu SD dipilih sekali lewat pemilih folder sistem.", 12f, false, C_MUTED, 2))
        val b = action("Ubah folder tujuan", C_DARKBTN, C_DARKTXT) { pickDestTree() }
        root.addView(b, lp(LinearLayout.LayoutParams.WRAP_CONTENT, dp(52), 4))
        root.addView(space(8))
        root.addView(divider())
        root.addView(space(10))
    }

    private fun buildTransfers() {
        val list = Engine.active.toList()
        if (list.isEmpty()) return
        root.addView(label("Transfer berjalan", 18f, true, C_TXT))
        for (t in list) {
            val pct = if (t.total > 0) ((t.done * 100) / t.total).toInt().coerceIn(0, 100) else 0
            val arrow = if (t.dir == "IN") "\u2B07" else "\u2B06"
            val sp = if (t.speed > 0) " - " + fmtBytes(t.speed) + "/dtk" else ""
            root.addView(label(arrow + " " + t.name + "\n" + t.status + " - " + pct + "% dari " + fmtBytes(t.total) + sp + " - " + t.peer, 14f, false, C_TXT, 4))
            val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
            pb.max = 100
            pb.progress = pct
            root.addView(pb, lp(LinearLayout.LayoutParams.MATCH_PARENT, dp(10), 6))
        }
        root.addView(space(6))
        root.addView(divider())
        root.addView(space(10))
    }

    private fun buildDevices() {
        root.addView(label("Perangkat di sekitar", 18f, true, C_TXT))
        val now = System.currentTimeMillis()
        val list = Engine.devices.values.filter { now - it.lastSeen <= Proto.DEVICE_TIMEOUT_MS }.sortedBy { it.name }
        if (list.isEmpty()) {
            root.addView(label("Belum ada perangkat. Pastikan Wi-Fi sama dan status Terima File di perangkat tujuan AKTIF.", 13f, false, C_MUTED, 4))
        } else {
            for (d in list) {
                val row = LinearLayout(this)
                row.orientation = LinearLayout.HORIZONTAL
                row.gravity = Gravity.CENTER_VERTICAL
                val jenis = if (d.type == "tv") "Android TV" else if (d.type == "desktop") "Laptop" else "HP"
                val name = label(d.name + "\n" + jenis + " - " + d.ip, 15f, true, C_TXT)
                name.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                row.addView(name)
                val bf = action("File", C_DARKBTN, C_DARKTXT) { pickFiles(d) }
                bf.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)).apply { marginStart = dp(8) }
                row.addView(bf)
                val bd = action("Folder", C_DARKBTN, C_DARKTXT) { pickFolderSend(d) }
                bd.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)).apply { marginStart = dp(8) }
                row.addView(bd)
                root.addView(row, lp(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 6))
            }
        }
        root.addView(space(8))
        root.addView(divider())
        root.addView(space(10))
    }

    private fun buildHistory() {
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val t = label("Riwayat", 18f, true, C_TXT)
        t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        head.addView(t)
        val clr = action("Hapus", C_DARKBTN, C_DARKTXT) { Engine.clearHistory() }
        clr.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44))
        head.addView(clr)
        root.addView(head, lp(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 4))
        val hm = Engine.history.take(30)
        if (hm.isEmpty()) root.addView(label("Belum ada riwayat transfer.", 13f, false, C_MUTED, 4))
        val fmt = SimpleDateFormat("dd/MM HH:mm", Locale("id", "ID"))
        for (h in hm) {
            val arah = if (h.dir == "IN") "diterima dari" else "dikirim ke"
            val tanda = if (h.status == "selesai") "\u2713" else "\u2715"
            val warna = if (h.status == "selesai") C_TXT else 0xFFFCA5A5.toInt()
            root.addView(label(tanda + " " + h.name + " - " + fmtBytes(h.size) + "\n" + arah + " " + h.peer + " - " + h.status + " - " + fmt.format(Date(h.time)), 13f, false, warna, 3))
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun label(text: String, size: Float, bold: Boolean, color: Int, bottom: Int = 0): TextView {
        val v = TextView(this)
        v.text = text
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        v.setTextColor(color)
        if (bold) v.setTypeface(null, Typeface.BOLD)
        v.setLineSpacing(0f, 1.15f)
        if (bottom > 0) v.setPadding(0, 0, 0, dp(bottom))
        return v
    }

    private fun space(v: Int): View {
        val s = View(this)
        s.layoutParams = LinearLayout.LayoutParams(1, dp(v))
        return s
    }

    private fun divider(): View {
        val s = View(this)
        s.setBackgroundColor(0xFF2A3145.toInt())
        s.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
        return s
    }

    private fun lp(w: Int, h: Int, bottom: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(w, h)
        p.bottomMargin = dp(bottom)
        return p
    }

    private fun action(text: String, bg: Int, fg: Int, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.isAllCaps = false
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        b.setTextColor(fg)
        b.backgroundTintList = ColorStateList.valueOf(bg)
        b.isFocusable = true
        b.isClickable = true
        b.setOnClickListener { onClick() }
        return b
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun toggleReceive() {
        if (Engine.receiving) {
            setAutoReceive(false)
            Engine.stopReceive()
        } else {
            setAutoReceive(true)
            if (!Engine.startReceive()) {
                setAutoReceive(false)
                toast(Engine.lastError ?: "Gagal mengaktifkan mode terima")
            } else if (Engine.storage.treeUri() == null) {
                toast("Tips: pilih folder tujuan (bisa di kartu SD) lewat tombol Ubah folder tujuan")
            }
        }
        render()
    }

    private fun pickDestTree() {
        try {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            startActivityForResult(i, REQ_DEST_TREE)
        } catch (e: Exception) {
            toast("Pemilih folder tidak tersedia: " + e.message)
        }
    }

    private fun pickFiles(d: Device) {
        pendingDevice = d
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivityForResult(i, REQ_FILES)
        } catch (e: Exception) {
            toast("Tidak bisa membuka pemilih file")
        }
    }

    private fun pickFolderSend(d: Device) {
        pendingDevice = d
        try {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivityForResult(i, REQ_SEND_TREE)
        } catch (e: Exception) {
            toast("Pemilih folder tidak tersedia")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            REQ_FILES -> {
                val dev = pendingDevice ?: return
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
                if (items.isEmpty()) toast("Tidak ada file dipilih")
                else {
                    toast("Mengirim " + items.size + " file ke " + dev.name)
                    Engine.sendTo(dev, items)
                }
            }
            REQ_SEND_TREE -> {
                val dev = pendingDevice ?: return
                val tree = data.data ?: return
                try {
                    contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Exception) { }
                val items = SafUtil.listTree(this, tree)
                if (items.isEmpty()) toast("Folder kosong atau tidak bisa dibaca")
                else {
                    toast("Mengirim " + items.size + " file ke " + dev.name)
                    Engine.sendTo(dev, items)
                }
            }
            REQ_DEST_TREE -> {
                val tree = data.data ?: return
                try {
                    contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                } catch (_: Exception) { }
                Engine.storage.setTree(tree)
                toast("Folder tujuan disimpan: " + Engine.storage.folderLabel())
                Engine.notifyChange()
            }
        }
    }
}
