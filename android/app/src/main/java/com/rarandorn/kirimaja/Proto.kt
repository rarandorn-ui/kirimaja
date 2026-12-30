package com.rarandorn.kirimaja

import java.io.InputStream

object Proto {
    const val UDP_PORT = 47820
    const val TCP_PORT = 47821
    const val HTTP_PORT = 47822
    const val MAGIC = "KIRIMAJA/1"
    const val ANNOUNCE_MS = 2000L
    const val DEVICE_TIMEOUT_MS = 6000L
}

fun readLine(input: InputStream, max: Int = 16384): String? {
    val sb = StringBuilder()
    while (true) {
        val b = input.read()
        if (b < 0) return if (sb.isEmpty()) null else sb.toString()
        if (b == '\n'.code) return sb.toString()
        if (b != '\r'.code) {
            sb.append(b.toChar())
            if (sb.length > max) return null
        }
    }
}

fun sanitizeName(raw: String): String {
    var n = raw.replace('\\', '/')
    n = n.substringAfterLast('/')
    n = n.replace(Regex("[\\x00-\\x1f<>:\"|?*]"), "_").trim().trim('.')
    if (n.isEmpty()) n = "file.bin"
    if (n.length > 140) n = n.take(100) + "_" + Integer.toHexString(n.hashCode()) + n.takeLast(20)
    return n
}

fun fmtBytes(n: Long): String {
    if (n < 0) return "?"
    if (n < 1024) return "$n B"
    val kb = n / 1024.0
    if (kb < 1024) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1f MB", mb)
    return String.format("%.2f GB", mb / 1024.0)
}
