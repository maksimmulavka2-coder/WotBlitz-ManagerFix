package com.blitzmanager

import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import org.json.JSONObject
import rikka.shizuku.Shizuku

class MainActivity : Activity() {
    private val bg = Color.parseColor("#0B0D12")
    private val accent = Color.parseColor("#F5A623")
    private val green = Color.parseColor("#2ECC71")
    private val red = Color.parseColor("#EF4444")
    private val neutral = Color.parseColor("#262C3A")
    private val cardC = Color.parseColor("#151922")
    private val lineC = Color.parseColor("#222834")
    private val mutedC = Color.parseColor("#8B93A5")

    private val mgr = Mgr { s -> log(s) }
    private val prefs by lazy { getSharedPreferences("bm", MODE_PRIVATE) }

    private lateinit var root: ScrollView
    private lateinit var busyView: FrameLayout
    private lateinit var status: TextView
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var spGame: Spinner
    private lateinit var edPath: EditText
    private lateinit var presetBox: LinearLayout
    private var pkgs: List<String> = listOf()

    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { refreshAll() } }
    private val binderListener = Shizuku.OnBinderReceivedListener { runOnUiThread { refreshAll() } }

    // ---------- вспомогательное ----------
    private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, r: Int, stroke: Int = 0) = android.graphics.drawable.GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(r).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }

    private fun log(s: String) = runOnUiThread {
        logView.append("> $s\n")
        logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun muted(t: String) = TextView(this).apply {
        text = t; textSize = 12f; setTextColor(mutedC)
    }

    private fun btn(text: String, color: Int, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 15f
        setTypeface(null, Typeface.BOLD)
        setTextColor(if (color == accent) bg else Color.WHITE)
        background = rounded(color, 26)
        minHeight = dp(52)
        minimumHeight = dp(52)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
    }

    private fun card(head: String?, hint: String?): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cardC, 18, lineC)
            setPadding(dp(16), dp(14), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) }
        }
        if (head != null) c.addView(TextView(this).apply {
            text = head; textSize = 16f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
        })
        if (hint != null) c.addView(muted(hint).apply { setPadding(0, dp(3), 0, dp(6)) })
        return c
    }

    private fun ready(): Boolean {
        if (!Shizuku.pingBinder()) { warn("Shizuku не запущен"); return false }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            warn("Нет доступа: нажми «Дать доступ Shizuku»"); return false
        }
        return true
    }

    private fun warn(s: String) {
        log(s)
        runOnUiThread { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }
    }

    private fun curPkg() = pkgs.getOrNull(spGame.selectedItemPosition) ?: "net.wargaming.wot.blitz"
    private fun loadState() = JSONObject(prefs.getString("state", "{}")!!)
    private fun pkgState(all: JSONObject, pkg: String): JSONObject =
        all.optJSONObject(pkg) ?: JSONObject().also { all.put(pkg, it) }

    // затемнение и размытие на время работы
    private fun busy(on: Boolean) {
        if (!::busyView.isInitialized) return
        busyView.visibility = if (on) View.VISIBLE else View.GONE
        if (Build.VERSION.SDK_INT >= 31) {
            root.setRenderEffect(
                if (on) android.graphics.RenderEffect.createBlurEffect(18f, 18f, android.graphics.Shader.TileMode.CLAMP)
                else null
            )
        }
    }

    private fun work(body: () -> Unit) {
        if (!ready()) return
        busy(true)
        Thread {
            try {
                mgr.init()
                body()
            } catch (e: Exception) {
                log("Ошибка: ${e.message}")
            }
            runOnUiThread { busy(false); refreshAll() }
        }.start()
    }

    private fun refreshStatus() {
        val ok = Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        status.text = when {
            !Shizuku.pingBinder() -> "Shizuku не запущен"
            !ok -> "Нет доступа к Shizuku"
            else -> "Shizuku подключён"
        }
        status.setTextColor(if (ok) green else Color.parseColor("#C9CEDA"))
        status.background = rounded(Color.parseColor(if (ok) "#12301F" else "#1B2130"), 14)
    }

    private fun refreshAll() {
        refreshStatus()
        refreshPresets()
    }

    // ---------- наборы ----------
    private fun refreshPresets() {
        if (!::presetBox.isInitialized) return
        if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return
        val pkg = curPkg()
        Thread {
            try {
                mgr.init()
                val names = mgr.presets()
                val counts = names.map { mgr.files(it).size }
                val st = pkgState(loadState(), pkg)
                runOnUiThread { drawPresets(pkg, names, counts, st) }
            } catch (e: Exception) {
                log("Ошибка списка наборов: ${e.message}")
            }
        }.start()
    }

    private fun drawPresets(pkg: String, names: List<String>, counts: List<Int>, st: JSONObject) {
        presetBox.removeAllViews()
        if (names.isEmpty()) {
            presetBox.addView(muted("Наборов пока нет. Создай папку в /sdcard/BlitzManager/presets/ и положи в неё файлы."))
            return
        }
        names.forEachIndexed { i, n ->
            val on = st.has(n)
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
            }
            val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            tx.addView(TextView(this).apply {
                text = n; textSize = 16f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
            })
            tx.addView(muted("${counts[i]} файлов, " + (if (on) "включён" else "выключен")))
            row.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Button(this).apply {
                text = if (on) "Выключить" else "Включить"
                isAllCaps = false
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (on) Color.WHITE else bg)
                background = rounded(if (on) neutral else accent, 22)
                setOnClickListener { toggle(pkg, n, on) }
            }, LinearLayout.LayoutParams(dp(124), dp(44)))
            presetBox.addView(row)
        }
    }

    private fun toggle(pkg: String, name: String, on: Boolean) = work {
        val all = loadState()
        val st = pkgState(all, pkg)
        if (on) mgr.disable(pkg, name, st) else mgr.enable(pkg, name, st)
        prefs.edit().putString("state", all.toString()).apply()
    }

    private fun restoreAll() = work {
        val pkg = curPkg()
        val all = loadState()
        val st = pkgState(all, pkg)
        val names = ArrayList<String>()
        st.keys().forEach { names.add(it) }
        if (names.isEmpty()) log("Нет включённых наборов")
        names.forEach { mgr.disable(pkg, it, st) }
        prefs.edit().putString("state", all.toString()).apply()
    }

    private fun relPath(): String? {
        val r = edPath.text.toString().trim().trim('/')
        if (r.contains("..")) { warn("В пути нельзя использовать «..»"); return null }
        return r
    }

    // ---------- экран ----------
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pkgs = packageManager.getInstalledPackages(0).map { it.packageName }
            .filter { it.contains("blitz", true) && it != packageName }
            .ifEmpty { listOf("net.wargaming.wot.blitz") }

        status = TextView(this).apply {
            textSize = 14f; gravity = Gravity.CENTER; setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) }
        }
        logView = TextView(this).apply {
            setTextColor(green); typeface = Typeface.MONOSPACE; textSize = 12f; setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        logScroll = ScrollView(this).apply {
            background = rounded(Color.parseColor("#0A0C10"), 12)
            addView(logView)
            layoutParams = LinearLayout.LayoutParams(-1, dp(240))
        }
        spGame = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, pkgs)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { refreshPresets() }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }
        presetBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        edPath = EditText(this).apply {
            hint = "например 3d/tanks/german"
            setHintTextColor(mutedC); setTextColor(Color.WHITE); textSize = 14f
            isSingleLine = true
            background = rounded(Color.parseColor("#0A0C10"), 12, lineC)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(36), dp(16), dp(28))
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(this).apply {
            text = "🗂"; textSize = 24f; gravity = Gravity.CENTER
            background = rounded(Color.parseColor("#33260F"), 16)
        }, LinearLayout.LayoutParams(dp(52), dp(52)))
        val ht = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        ht.addView(TextView(this).apply {
            text = "Blitz Manager"; textSize = 26f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
        })
        ht.addView(muted("Наборы файлов, копии и распаковка .dvpl"))
        head.addView(ht)
        col.addView(head)
        col.addView(status)

        val sc = card("Shizuku", "Нужен для доступа к папке игры в Android/data.")
        sc.addView(btn("Открыть Shizuku", neutral) {
            val i = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
            if (i != null) startActivity(i) else log("Shizuku не установлен")
        })
        sc.addView(btn("Дать доступ Shizuku", neutral) {
            if (!Shizuku.pingBinder()) log("Сначала запусти Shizuku")
            else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) log("Доступ уже есть")
            else Shizuku.requestPermission(1)
        })
        col.addView(sc)

        val gc = card("Игра", "Выбери установленную версию Blitz.")
        gc.addView(spGame)
        gc.addView(btn("Проверить доступ к папке игры", neutral) { val p = curPkg(); work { mgr.peek(p) } })
        col.addView(gc)

        val pc = card("Наборы файлов", "Папка набора лежит в /sdcard/BlitzManager/presets/имя/. Внутри повторяй структуру папки Data игры, например 3d/tanks/... Оригиналы сохраняются автоматически.")
        pc.addView(presetBox)
        pc.addView(btn("Обновить список", neutral) { refreshPresets() })
        pc.addView(btn("Вернуть оригиналы (все наборы)", red) { restoreAll() })
        col.addView(pc)

        val fc = card("Папка внутри Data", "Путь относительно Data игры. Пусто означает всю папку Data (она может весить гигабайты).")
        fc.addView(edPath)
        fc.addView(btn("Сделать копию папки", accent) {
            val p = curPkg(); val r = relPath()
            if (r != null) work { mgr.backupFolder(p, r) }
        })
        fc.addView(btn("Восстановить папку из копии", neutral) {
            val p = curPkg(); val r = relPath()
            if (r != null) work { mgr.restoreFolder(p, r) }
        })
        fc.addView(btn("Распаковать .dvpl в обычные файлы", neutral) {
            val p = curPkg(); val r = relPath()
            if (r != null) work { mgr.unpack(p, r) }
        })
        col.addView(fc)

        col.addView(card("Важно", "Wargaming не поддерживает моды в Blitz, поэтому аккаунт можно потерять. Лучше пробовать на запасном аккаунте и менять только внешний вид, без преимуществ в бою. Если игра не принимает файлы, написанные приложением, пришли текст журнала."))

        val lc = card("Журнал", null)
        lc.addView(logScroll)
        col.addView(lc)

        root = ScrollView(this).apply { setBackgroundColor(bg) }
        root.addView(col, ViewGroup.LayoutParams(-1, -2))
        busyView = FrameLayout(this).apply {
            visibility = View.GONE
            isClickable = true
            setBackgroundColor(Color.parseColor("#99080A0F"))
            val box = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = rounded(Color.parseColor("#E61A1F2B"), 22, Color.parseColor("#2A3142"))
                setPadding(dp(32), dp(26), dp(32), dp(26))
                addView(ProgressBar(context))
                addView(TextView(context).apply {
                    text = "Работаю с файлами…"
                    gravity = Gravity.CENTER; textSize = 14f; setTextColor(Color.WHITE)
                    setPadding(0, dp(14), 0, 0)
                })
            }
            addView(box, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        val frame = FrameLayout(this).apply {
            setBackgroundColor(bg)
            addView(root, FrameLayout.LayoutParams(-1, -1))
            addView(busyView, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(frame)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        Shizuku.addRequestPermissionResultListener(permListener)
        Shizuku.addBinderReceivedListenerSticky(binderListener)
        refreshAll()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permListener)
        Shizuku.removeBinderReceivedListener(binderListener)
        super.onDestroy()
    }
}
