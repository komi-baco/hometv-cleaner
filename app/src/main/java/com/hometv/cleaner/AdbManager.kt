package com.hometv.cleaner

import dadb.AdbKeyPair
import dadb.AdbShellResponse
import dadb.Dadb
import java.io.File

/**
 * Подключение к телевизору по ADB (TCP, порт 5555) без adb-сервера.
 *
 * Сопряжения по коду («беспроводная отладка» с 6-значным кодом) здесь нет:
 * в библиотеке dadb нет такого API ни в 1.2.x, ни в 2.0.0 — класса
 * AdbPairingConnection не существует. Поэтому используется классический путь:
 * на ТВ «Отладка по сети», порт 5555, на экране ТВ подтвердить запрос.
 */
class AdbManager(private val cacheDir: File) {

    private var dadb: Dadb? = null
    private val privKey = File(cacheDir, "adbkey")
    private val pubKey = File(cacheDir, "adbkey.pub")

    private fun keyPair(): AdbKeyPair {
        if (!privKey.exists() || !pubKey.exists()) {
            AdbKeyPair.generate(privKey, pubKey)
        }
        return AdbKeyPair.read(privKey, pubKey)
    }

    fun connect(host: String, port: Int) {
        close()
        val d = Dadb.create(host, port, keyPair(), 8000, 0, false)
        // Первое обращение к устройству: здесь всплывёт отказ или запрос на ТВ.
        d.supportsFeature("shell_v2")
        dadb = d
    }

    fun close() {
        try { dadb?.close() } catch (_: Throwable) { }
        dadb = null
    }

    fun isConnected(): Boolean = try {
        shell("echo ok").output.contains("ok")
    } catch (_: Throwable) {
        false
    }

    fun shell(cmd: String): AdbShellResponse {
        val d = dadb ?: throw IllegalStateException("Нет подключения к ТВ")
        return d.shell(cmd)
    }

    /** stdout + stderr одной строкой — как отдаёт adb shell в консоли. */
    fun shellText(cmd: String): String {
        val r = shell(cmd)
        return r.output + r.errorOutput
    }

    /**
     * Установка APK на ТВ. Основной путь — поток в `cmd package install`;
     * если сборка dadb уйдёт в путь через push и упрётся в неподдерживаемый
     * unix:mode, делаем копирование сами с явными правами.
     */
    fun installApk(file: File): String {
        val d = dadb ?: throw IllegalStateException("Нет подключения к ТВ")
        return try {
            d.install(file, "-r")
            "Success"
        } catch (_: UnsupportedOperationException) {
            val remote = "/data/local/tmp/hometv_install.apk"
            d.push(file, remote, 420, System.currentTimeMillis())
            val out = shellText("pm install -r \"$remote\"")
            shellText("rm -f \"$remote\"")
            out
        }
    }
}
