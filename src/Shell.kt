package com.blitzmanager

import rikka.shizuku.Shizuku

object Shell {
    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    private fun proc(cmd: String): Process {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
        )
        m.isAccessible = true
        return m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
    }

    fun run(cmd: String): String {
        val p = proc(cmd)
        val out = p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()
        p.waitFor()
        return out.trim()
    }

    fun readBytes(path: String): ByteArray {
        val p = proc("cat " + q(path))
        val b = p.inputStream.readBytes()
        p.waitFor()
        return b
    }

    fun writeBytes(path: String, data: ByteArray): Boolean {
        val p = proc("cat > " + q(path))
        p.outputStream.use { it.write(data) }
        return p.waitFor() == 0
    }
}
