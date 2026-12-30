package com.rarandorn.kirimaja

import android.content.Context
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

class WebServer(private val ctx: Context) {
    private var server: ServerSocket? = null
    @Volatile private var running = false

    fun start(): Boolean {
        return try {
            val s = ServerSocket()
            s.reuseAddress = true
            s.bind(InetSocketAddress(Proto.HTTP_PORT))
            server = s
            running = true
            Thread {
                while (running) {
                    val c = try { s.accept() } catch (e: Exception) { break }
                    Thread { handle(c) }.start()
                }
            }.start()
            true
        } catch (e: Exception) {
            false
        }
    }

    fun stop() {
        running = false
        try { server?.close() } catch (_: Exception) { }
        server = null
    }

    private fun handle(sock: Socket) {
        try {
            sock.soTimeout = 30000
            val input = BufferedInputStream(sock.getInputStream(), 1 shl 16)
            val out = sock.getOutputStream()
            val req = readLine(input) ?: return
            val parts = req.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val target = parts[1]
            val headers = HashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
            val path = target.substringBefore('?')
            val query = target.substringAfter('?', "")
            when {
                method == "GET" && (path == "/" || path == "/index.html") -> respond(out, 200, "text/html; charset=utf-8", PAGE.toByteArray(Charsets.UTF_8))
                method == "GET" && path == "/api/info" -> {
                    val j = JSONObject().put("name", Engine.selfName).put("type", Engine.selfType).put("folder", Engine.storage.folderLabel())
                    respond(out, 200, "application/json; charset=utf-8", j.toString().toByteArray(Charsets.UTF_8))
                }
                method == "PUT" && path == "/upload" -> upload(input, out, headers, parseQuery(query))
                else -> respond(out, 404, "text/plain; charset=utf-8", "Tidak ditemukan".toByteArray(Charsets.UTF_8))
            }
        } catch (_: Exception) {
        } finally {
            try { sock.close() } catch (_: Exception) { }
        }
    }

    private fun upload(input: InputStream, out: OutputStream, headers: Map<String, String>, q: Map<String, String>) {
        val name = sanitizeName(q["name"] ?: "file.bin")
        val len = headers["content-length"]?.toLongOrNull() ?: -1L
        val os = Engine.storage.open(name)
        if (os == null) {
            respond(out, 500, "text/plain", "Gagal menyimpan".toByteArray())
            return
        }
        val task = Task(name, len, "IN", "Web laptop")
        task.status = "menerima"
        Engine.active.add(task)
        Engine.notifyChange()
        var ok = false
        var err: String? = null
        try {
            os.use { o ->
                val buf = ByteArray(1 shl 16)
                var remaining = len
                var lastTick = System.currentTimeMillis()
                var lastBytes = 0L
                while (remaining != 0L) {
                    val want = if (remaining > 0) minOf(buf.size.toLong(), remaining).toInt() else buf.size
                    val r = input.read(buf, 0, want)
                    if (r < 0) break
                    o.write(buf, 0, r)
                    if (remaining > 0) remaining -= r
                    task.done += r
                    val now = System.currentTimeMillis()
                    if (now - lastTick >= 500) {
                        task.speed = (task.done - lastBytes) * 1000 / (now - lastTick)
                        lastTick = now
                        lastBytes = task.done
                        Engine.notifyChange()
                    }
                }
                o.flush()
                ok = remaining <= 0
                if (!ok) err = "terputus"
            }
        } catch (e: Exception) {
            err = e.message ?: "error"
        }
        Engine.active.remove(task)
        Engine.addHistory(HistItem(name, task.done, System.currentTimeMillis(), "IN", "Web laptop", if (ok) "selesai" else "gagal: " + (err ?: "terputus")))
        if (ok) respond(out, 200, "application/json", "{\"ok\":true}".toByteArray())
        else respond(out, 500, "application/json", "{\"ok\":false}".toByteArray())
    }

    private fun parseQuery(q: String): Map<String, String> {
        val m = HashMap<String, String>()
        if (q.isEmpty()) return m
        for (p in q.split("&")) {
            val i = p.indexOf('=')
            if (i <= 0) continue
            val k = URLDecoder.decode(p.substring(0, i), "UTF-8")
            val v = URLDecoder.decode(p.substring(i + 1), "UTF-8")
            m[k] = v
        }
        return m
    }

    private fun respond(out: OutputStream, code: Int, type: String, body: ByteArray) {
        val reason = if (code == 200) "OK" else "ERROR"
        val head = "HTTP/1.1 " + code + " " + reason + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.size + "\r\nCache-Control: no-store\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.US_ASCII))
        out.write(body)
        out.flush()
    }

    companion object {
        val PAGE = """<!doctype html>
<html lang="id"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>KirimAja - Kirim dari Laptop</title>
<style>
*{box-sizing:border-box}
body{margin:0;background:#0f1219;color:#eef1f8;font-family:system-ui,Segoe UI,Roboto,sans-serif}
.wrap{max-width:780px;margin:0 auto;padding:28px 20px}
h1{font-size:28px;margin:0 0 4px}
.info{color:#98a2b8;margin:0 0 18px;font-size:14px}
.drop{border:2px dashed #3a4258;border-radius:18px;padding:34px 20px;text-align:center;background:#141926;transition:.15s}
.drop.over{border-color:#7c8cff;background:#1a2136}
.big{font-size:22px;font-weight:700;margin-bottom:4px}
.sub{color:#98a2b8;font-size:14px;margin-bottom:18px}
.row{display:flex;gap:12px;justify-content:center;flex-wrap:wrap}
.btn{display:inline-block;background:#4f46e5;color:#fff;padding:12px 20px;border-radius:12px;font-weight:600;cursor:pointer}
.btn.alt{background:#232a3d}
.item{background:#141926;border-radius:12px;padding:12px 14px;margin-top:10px}
.item .nm{font-size:14px;margin-bottom:8px;word-break:break-all}
.bar{height:8px;background:#232a3d;border-radius:6px;overflow:hidden}
.bar i{display:block;height:100%;width:0;background:#7c8cff;transition:width .15s}
.item .st{font-size:12px;color:#98a2b8;margin-top:6px}
.item.ok .st{color:#6ee7b7}
.item.bad .st{color:#fca5a5}
</style></head>
<body><div class="wrap">
<h1>KirimAja</h1>
<p class="info" id="info">Menghubungkan...</p>
<div class="drop" id="drop">
<div class="big">Tarik file ke sini</div>
<div class="sub">atau pilih dari laptop - langsung masuk ke perangkat tujuan</div>
<div class="row">
<label class="btn">Pilih File<input id="files" type="file" multiple hidden></label>
<label class="btn alt">Pilih Folder<input id="folder" type="file" webkitdirectory hidden></label>
</div>
</div>
<div id="list"></div>
</div>
<script>
var info=document.getElementById('info');
fetch('/api/info').then(function(r){return r.json();}).then(function(j){info.textContent='Tujuan: '+j.name+' ('+j.type+') - disimpan ke '+j.folder;}).catch(function(){info.textContent='Tidak bisa membaca info perangkat';});
var queue=[],busy=false;
function addFiles(fs){for(var i=0;i<fs.length;i++){queue.push(fs[i]);}pump();}
document.getElementById('files').addEventListener('change',function(e){addFiles(e.target.files);e.target.value='';});
document.getElementById('folder').addEventListener('change',function(e){addFiles(e.target.files);e.target.value='';});
var drop=document.getElementById('drop');
drop.addEventListener('dragover',function(e){e.preventDefault();drop.classList.add('over');});
drop.addEventListener('dragleave',function(){drop.classList.remove('over');});
drop.addEventListener('drop',function(e){e.preventDefault();drop.classList.remove('over');if(e.dataTransfer&&e.dataTransfer.files){addFiles(e.dataTransfer.files);}});
function fmt(n){if(n<1024){return n+' B';}if(n<1048576){return (n/1024).toFixed(1)+' KB';}if(n<1073741824){return (n/1048576).toFixed(1)+' MB';}return (n/1073741824).toFixed(2)+' GB';}
function pump(){if(busy||queue.length===0){return;}busy=true;var f=queue.shift();send(f,function(){busy=false;pump();});}
function send(f,done){
var el=document.createElement('div');el.className='item';
var nm=document.createElement('div');nm.className='nm';nm.textContent=f.name;
var bar=document.createElement('div');bar.className='bar';var fill=document.createElement('i');bar.appendChild(fill);
var st=document.createElement('div');st.className='st';st.textContent='0%';
el.appendChild(nm);el.appendChild(bar);el.appendChild(st);document.getElementById('list').appendChild(el);
var xhr=new XMLHttpRequest();
xhr.open('PUT','/upload?name='+encodeURIComponent(f.name));
xhr.upload.onprogress=function(e){if(e.lengthComputable){var p=Math.round(e.loaded*100/e.total);fill.style.width=p+'%';st.textContent=p+'% - '+fmt(e.loaded)+' / '+fmt(e.total);}};
xhr.onload=function(){if(xhr.status===200){st.textContent='Selesai - '+fmt(f.size);fill.style.width='100%';el.className='item ok';}else{st.textContent='Gagal (HTTP '+xhr.status+')';el.className='item bad';}done();};
xhr.onerror=function(){st.textContent='Gagal terhubung';el.className='item bad';done();};
xhr.send(f);
}
</script></body></html>"""
    }
}
