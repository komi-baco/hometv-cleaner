package com.hometv.cleaner

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var hostInput: EditText
    private lateinit var mainPortInput: EditText
    private var logView: TextView? = null
    private var buttons: List<Button> = emptyList()

    private var adb: AdbManager? = null
    private var cleaner: HometvCleaner? = null

    private val logBuf = StringBuilder()
    private val disabledNow = mutableListOf<String>()
    private val ui = Handler(Looper.getMainLooper())

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        try {
            setContentView(R.layout.activity_main)
            hostInput = findViewById(R.id.hostInput) as EditText
            mainPortInput = findViewById(R.id.mainPortInput) as EditText
            logView = findViewById(R.id.logView) as TextView

            val prefs = getSharedPreferences("hometv", MODE_PRIVATE)
            hostInput.setText(prefs.getString("host", "192.168.0.195"))
            mainPortInput.setText(prefs.getString("mainPort", "5555"))

            val connect = findViewById(R.id.connectButton) as Button
            val report = findViewById(R.id.reportButton) as Button
            val install = findViewById(R.id.installButton) as Button
            val verify = findViewById(R.id.verifyButton) as Button
            val clean = findViewById(R.id.cleanButton) as Button
            val restore = findViewById(R.id.restoreButton) as Button
            buttons = listOf(connect, report, install, verify, clean, restore)

            connect.setOnClickListener { doConnect() }
            report.setOnClickListener { job { cleaner!!.report() } }
            install.setOnClickListener { job { cleaner!!.applyLauncher(disabledNow) } }
            verify.setOnClickListener {
                job {
                    if (cleaner!!.verify()) {
                        prefs.edit().putBoolean("verified", true).apply()
                        log("Флаг проверки установлен — теперь можно «Чистить».")
                    }
                }
            }
            clean.setOnClickListener {
                if (!prefs.getBoolean("verified", false)) {
                    log("СТОП: сначала «Проверить HOME после ребута».")
                    return@setOnClickListener
                }
                job { cleaner!!.clean(disabledNow) }
            }
            restore.setOnClickListener { job { cleaner!!.restore(disabledNow.toList()) } }

            val support = findViewById(R.id.supportButton) as Button
            if (Constants.SUPPORT_URL.isEmpty()) {
                support.visibility = View.GONE
            } else {
                support.setOnClickListener {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Constants.SUPPORT_URL)))
                    } catch (e: Throwable) {
                        log("не удалось открыть ссылку: ${e.message}")
                    }
                }
            }

            log("HomeTV Cleaner")
            log("Порядок: Подключиться → Отчёт → Установить Projectivy → перезагрузка ТВ → Проверить HOME → Чистить.")
            log("Отключение системных лаунчеров не делается никогда: это и есть кирпич.")
        } catch (t: Throwable) {
            logView?.text = "Не удалось построить экран: $t"
        }
    }

    // ------------------------------------------------------------- подключение
    private fun doConnect() {
        val host = hostInput.text.toString().trim()
        val port = mainPortInput.text.toString().trim().toIntOrNull() ?: 5555
        if (host.isEmpty()) {
            log("Укажите IP телевизора")
            return
        }
        getSharedPreferences("hometv", MODE_PRIVATE).edit()
            .putString("host", host).putString("mainPort", port.toString()).apply()

        log("Подключение к $host:$port …")
        setBusy(true)
        Thread {
            try {
                val mgr = AdbManager(cacheDir)
                mgr.connect(host, port)
                if (!mgr.isConnected()) throw RuntimeException("echo-тест не прошёл")
                adb?.close()
                adb = mgr
                cleaner = HometvCleaner(mgr, cacheDir) { msg -> log(msg) }
                log("OK: подключено к ТВ")
                log("HOME сейчас: " + (cleaner?.homeWinner() ?: "НИКТО"))
            } catch (e: Throwable) {
                log("Ошибка подключения: " + (e.message ?: e.javaClass.simpleName))
                log("Проверьте: ТВ и телефон в одной сети, «Отладка по сети» включена,")
                log("на запрос на экране ТВ нажато «Разрешить».")
            } finally {
                ui.post { setBusy(false) }
            }
        }.start()
    }

    // ---------------------------------------------------------------- запуск
    private fun job(block: () -> Unit) {
        if (cleaner == null) {
            log("Сначала подключитесь")
            return
        }
        setBusy(true)
        Thread {
            try {
                block()
            } catch (e: Throwable) {
                log("Ошибка: " + (e.message ?: e.javaClass.simpleName))
            } finally {
                ui.post { setBusy(false) }
            }
        }.start()
    }

    private fun setBusy(busy: Boolean) {
        ui.post { buttons.forEach { it.isEnabled = !busy } }
    }

    // ------------------------------------------------------------------ журнал
    private fun log(msg: String) {
        ui.post {
            logBuf.append(msg).append('\n')
            val v = logView ?: return@post
            v.text = logBuf.toString()
            (v.parent as? ScrollView)?.fullScroll(View.FOCUS_DOWN)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        adb?.close()
    }
}
