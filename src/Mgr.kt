package com.blitzmanager

import org.json.JSONArray
import org.json.JSONObject

class Mgr(private val log: (String) -> Unit) {
    val root = "/sdcard/BlitzManager"

    private fun q(s: String) = Shell.q(s)
    private fun sh(c: String) = Shell.run(c)
    private fun exists(p: String) = sh("[ -e " + q(p) + " ] && echo 1 || echo 0") == "1"
    private fun parent(p: String) = p.substringBeforeLast('/')
    fun dataDir(pkg: String) = "/sdcard/Android/data/$pkg/files/Data"

    fun init() {
        sh("mkdir -p " + q("$root/presets") + " " + q("$root/backup") + " " + q("$root/full") + " " + q("$root/unpacked"))
    }

    fun presets(): List<String> =
        sh("ls -1 " + q("$root/presets") + " 2>/dev/null").lines().map { it.trim() }.filter { it.isNotEmpty() }

    fun files(preset: String): List<String> =
        sh("cd " + q("$root/presets/$preset") + " && find . -type f 2>/dev/null").lines()
            .map { it.trim().removePrefix("./") }.filter { it.isNotEmpty() }

    fun peek(pkg: String) {
        val d = dataDir(pkg)
        if (!exists(d)) {
            log("Папка недоступна: $d. Проверь, что игра установлена и запускалась, а Shizuku работает.")
            return
        }
        log("Папка игры найдена: $d")
        log(sh("ls " + q(d) + " | head -12").replace("\n", ", "))
        log("Свободно: " + sh("df -h /sdcard | tail -1"))
    }

    // ---------- наборы файлов ----------
    fun enable(pkg: String, preset: String, state: JSONObject): Boolean {
        val data = dataDir(pkg)
        if (!exists(data)) { log("Папка игры не найдена или нет доступа: $data"); return false }
        val bk = "$root/backup/$pkg"
        val own = sh("stat -c %u:%g " + q(data) + " 2>/dev/null")
        val rels = files(preset)
        if (rels.isEmpty()) { log("В наборе «$preset» нет файлов"); return false }
        val used = HashSet<String>()
        state.keys().forEach { k ->
            if (k != preset) {
                val a = state.getJSONArray(k)
                for (i in 0 until a.length()) used.add(a.getJSONObject(i).getString("t"))
            }
        }
        val done = JSONArray()
        var fail = 0
        for (r in rels) {
            try {
                val src = "$root/presets/$preset/$r"
                val base = r.removeSuffix(".dvpl")
                val dvT = "$data/$base.dvpl"
                val plT = "$data/$base"
                val pack: Boolean
                val target: String
                if (r.endsWith(".dvpl")) { target = "$data/$r"; pack = false }
                else if (exists(dvT)) { target = dvT; pack = true }
                else if (exists(plT)) { target = plT; pack = false }
                else { target = dvT; pack = true }
                val rel = target.removePrefix("$data/")
                if (rel in used) { log("Пропуск $rel: файл уже изменён другим набором"); continue }
                val had = exists(target)
                val bkf = "$bk/$rel"
                if (had && !exists(bkf)) sh("mkdir -p " + q(parent(bkf)) + " && cp " + q(target) + " " + q(bkf))
                if (had && !exists(bkf)) { log("Нет резервной копии для $rel, пропуск"); fail++; continue }
                sh("mkdir -p " + q(parent(target)))
                if (pack) {
                    if (!Shell.writeBytes(target, Dvpl.encode(Shell.readBytes(src)))) throw Exception("запись не удалась")
                } else sh("cp " + q(src) + " " + q(target))
                if (own.isNotEmpty()) sh("chown $own " + q(target) + " 2>/dev/null")
                if (!exists(target)) throw Exception("файл не появился")
                done.put(JSONObject().put("t", rel).put("had", had))
            } catch (e: Exception) {
                fail++
                log("Ошибка $r: ${e.message}")
            }
        }
        if (done.length() > 0) state.put(preset, done)
        log("Набор «$preset»: применено ${done.length()} из ${rels.size}" + (if (fail > 0) ", ошибок: $fail" else ""))
        return done.length() > 0
    }

    fun disable(pkg: String, preset: String, state: JSONObject) {
        val data = dataDir(pkg)
        val bk = "$root/backup/$pkg"
        val a = state.optJSONArray(preset) ?: return
        var ok = 0
        var bad = 0
        for (i in 0 until a.length()) {
            val e = a.getJSONObject(i)
            val rel = e.getString("t")
            val target = "$data/$rel"
            val bkf = "$bk/$rel"
            if (e.getBoolean("had")) {
                if (exists(bkf)) { sh("cp " + q(bkf) + " " + q(target)); ok++ }
                else { bad++; log("Нет копии для $rel") }
            } else { sh("rm -f " + q(target)); ok++ }
        }
        if (bad == 0) state.remove(preset)
        log("Набор «$preset» выключен: возвращено $ok" + (if (bad > 0) ", без копии: $bad (набор остаётся в списке)" else ""))
    }

    // ---------- копия папки ----------
    fun backupFolder(pkg: String, rel: String) {
        val src = dataDir(pkg) + (if (rel.isEmpty()) "" else "/$rel")
        val dst = "$root/full/$pkg" + (if (rel.isEmpty()) "" else "/$rel")
        if (!exists(src)) { log("Папки нет: $src"); return }
        val size = sh("du -sk " + q(src) + " | cut -f1").toLongOrNull() ?: 0L
        val free = sh("df -k /sdcard | tail -1 | tr -s ' ' | cut -d' ' -f4").toLongOrNull() ?: 0L
        if (free > 0 && free < size + 200000) {
            log("Мало места: нужно около ${size / 1024} МБ, свободно ${free / 1024} МБ")
            return
        }
        sh("mkdir -p " + q(dst) + " && cp -r " + q(src) + "/. " + q(dst))
        log("Копия готова: ${size / 1024} МБ → $dst")
    }

    fun restoreFolder(pkg: String, rel: String) {
        val dst = dataDir(pkg) + (if (rel.isEmpty()) "" else "/$rel")
        val src = "$root/full/$pkg" + (if (rel.isEmpty()) "" else "/$rel")
        if (!exists(src)) { log("Копии нет: $src"); return }
        sh("mkdir -p " + q(dst) + " && cp -r " + q(src) + "/. " + q(dst))
        log("Папка восстановлена из копии: $rel")
    }

    // ---------- распаковка .dvpl ----------
    fun unpack(pkg: String, rel: String) {
        val data = dataDir(pkg)
        val start = if (rel.isEmpty()) data else "$data/$rel"
        val list = sh("find " + q(start) + " -name '*.dvpl' -type f 2>/dev/null | head -300")
            .lines().map { it.trim() }.filter { it.endsWith(".dvpl") }
        if (list.isEmpty()) { log("Файлов .dvpl не найдено в $start"); return }
        var ok = 0
        var bad = 0
        for (f in list) {
            try {
                val size = sh("stat -c %s " + q(f)).toLongOrNull() ?: 0L
                if (size > 40_000_000L) { log("Пропуск (больше 40 МБ): ${f.substringAfterLast('/')}"); continue }
                val raw = Dvpl.decode(Shell.readBytes(f))
                val out = "$root/unpacked/$pkg/" + f.removePrefix("$data/").removeSuffix(".dvpl")
                sh("mkdir -p " + q(parent(out)))
                if (!Shell.writeBytes(out, raw)) throw Exception("запись не удалась")
                ok++
            } catch (e: Exception) {
                bad++
                log("Ошибка ${f.substringAfterLast('/')}: ${e.message}")
            }
        }
        log("Распаковано: $ok, ошибок: $bad → $root/unpacked/$pkg/")
    }
}
