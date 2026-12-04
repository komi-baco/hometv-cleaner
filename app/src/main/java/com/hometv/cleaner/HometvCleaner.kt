package com.hometv.cleaner

import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Логика чистки. Главное отличие от исходного варианта: «домашний экран»
 * определяется через resolve-activity (кто реально откроется по кнопке HOME),
 * а не через query-activities (список всех кандидатов). Иначе приложение
 * считало бы Projectivy главным уже тогда, когда прошивка его перекрывает.
 */
class HometvCleaner(
    private val adb: AdbManager,
    private val cacheDir: File,
    private val onLog: (String) -> Unit
) {
    private fun log(msg: String) = onLog(msg)

    private val component = Regex("([A-Za-z0-9_.]+)/([A-Za-z0-9_.]+)")

    /** Все активности, объявившие категорию HOME (защищены автоматически). */
    fun homeComponents(): List<String> {
        val out = adb.shellText(
            "cmd package query-activities -a android.intent.action.MAIN -c android.intent.category.HOME"
        )
        return component.findAll(out).map { it.value }.distinct().toList()
    }

    /** Кто фактически откроется по кнопке HOME. null — HOME не разрешается. */
    fun homeWinner(): String? {
        var out = adb.shellText(
            "cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME"
        )
        var last = component.findAll(out).lastOrNull()?.value
        if (last == null) {
            out = adb.shellText(
                "cmd package resolve-activity -a android.intent.action.MAIN -c android.intent.category.HOME"
            )
            last = component.findAll(out).lastOrNull()?.value
        }
        return last?.substringBefore('/')
    }

    fun homeIsProjectivy(): Boolean = homeWinner() == Constants.LAUNCHER_PKG

    private fun packages(cmd: String): Set<String> =
        adb.shellText(cmd)
            .lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:").trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    private fun installedPackages() = packages("pm list packages")
    private fun disabledPackages() = packages("pm list packages -d")
    private fun homePackages() = homeComponents().map { it.substringBefore('/') }.toSet()

    // ------------------------------------------------------------------ отчёт
    fun report() {
        log("=== Отчёт ===")
        log("Android: " + adb.shellText("getprop ro.build.version.release").trim() +
            " (sdk " + adb.shellText("getprop ro.build.version.sdk").trim() + ")")
        log("Сборка:  " + adb.shellText("getprop ro.build.display.id").trim())
        log("Модель:  " + adb.shellText("getprop ro.product.model").trim())

        val winner = homeWinner()
        log("")
        log("HOME фактически: " + (winner ?: "НИКТО"))
        log("HOME-кандидаты (защищены автоматически):")
        val comps = homeComponents()
        if (comps.isEmpty()) log("  (список пуст — это уже аварийное состояние)") else comps.forEach { log("  $it") }

        val disabled = disabledPackages()
        log("")
        log("Уже отключено до нас: ${disabled.size}")
        disabled.sorted().forEach { log("  $it") }

        val installed = installedPackages()
        val home = homePackages()
        log("")
        log("Кандидаты на чистку:")
        for (p in Constants.CAND) {
            when {
                p !in installed -> log("  нет:     $p")
                p in disabled -> log("  уже off: $p")
                p in home -> log("  HOME:    $p  (не трогаем)")
                p in Constants.DENY -> log("  защищён: $p")
                else -> log("  можно:   $p")
            }
        }

        log("")
        if (winner == null) {
            log("ВЫВОД: HOME не разрешается. Ничего не отключать, сначала лечить загрузку.")
        } else {
            log("ВЫВОД: HOME разрешается ($winner) — можно ставить лаунчер и чистить.")
        }
    }

    // ---------------------------------------------------------------- лаунчер
    fun applyLauncher(disabledNow: MutableList<String>) {
        log("=== Лаунчер: Projectivy ===")

        val installed = installedPackages()
        if (Constants.LAUNCHER_PKG !in installed) {
            log("Скачиваю APK с GitHub…")
            val apk = downloadLatestApk()
                ?: throw RuntimeException("не удалось скачать APK Projectivy")
            log("Устанавливаю на ТВ (${apk.length() / 1024} КБ)…")
            val res = adb.installApk(apk)
            log(res.trim().take(400))
            if (!res.contains("Success", ignoreCase = true)) {
                throw RuntimeException("pm install не вернул Success")
            }
        } else {
            log("Projectivy уже установлен")
        }

        val act = launcherComponent() ?: Constants.LAUNCHER_ACT
        log("Назначаю домашним: $act")
        log(adb.shellText("cmd package set-home-activity $act").trim())
        Thread.sleep(2000)

        val w = homeWinner()
        if (w == Constants.LAUNCHER_PKG) {
            log("OK: HOME = Projectivy (в этой сессии)")
            log("Теперь перезагрузите ТВ, включите «Отладку по сети»,")
            log("подключитесь снова и нажмите «Проверить HOME после ребута».")
        } else {
            log("Внимание: HOME = ${w ?: "НИКТО"}, Projectivy не стал главным.")
            log("Похоже, правило прошивки сильнее пользовательского выбора.")
            log("Отключать штатный лаунчер автоматически нельзя — это и есть кирпич.")
        }
    }

    private fun launcherComponent(): String? =
        homeComponents().firstOrNull { it.startsWith(Constants.LAUNCHER_PKG + "/") }

    fun verify(): Boolean {
        log("=== Проверка HOME после перезагрузки ===")
        val w = homeWinner()
        if (w == Constants.LAUNCHER_PKG) {
            log("OK: Projectivy остаётся HOME после ребута.")
            return true
        }
        log("!!! Projectivy НЕ стал HOME. HOME = ${w ?: "НИКТО"}")
        log("Прошивка вернула свой лаунчер. Отключать штатный нельзя — будет бутлуп.")
        log("HOME-кандидаты:")
        homeComponents().forEach { log("  $it") }
        return false
    }

    // ----------------------------------------------------------------- чистка
    fun clean(disabledNow: MutableList<String>) {
        log("=== Чистка ===")
        val base = homeWinner()
        if (base != Constants.LAUNCHER_PKG) {
            log("СТОП: HOME не Projectivy (${base ?: "НИКТО"}) — чистку не запускаю.")
            return
        }

        val installed = installedPackages()
        val disabled = disabledPackages()
        val home = homePackages()

        disabledNow.clear()
        for (p in Constants.CAND) {
            when {
                p !in installed -> { log("нет: $p"); continue }
                p in disabled -> { log("уже off: $p"); continue }
                p in Constants.DENY -> { log("защищён: $p"); continue }
                p in home -> { log("HOME-провайдер, пропуск: $p"); continue }
            }

            log("Отключаю: $p")
            val out = adb.shellText("pm disable-user --user 0 $p")
            if (!out.contains("disabled", ignoreCase = true)) {
                log("  не удалось: ${out.trim().take(200)}")
                continue
            }
            disabledNow.add(p)
            Thread.sleep(1500)

            val w = homeWinner()
            if (w == base) {
                log("  OK")
            } else {
                log("  !!! HOME изменился ($base -> ${w ?: "НЕТ"}) — откат $p")
                adb.shellText("pm enable $p")
                disabledNow.remove(p)
                Thread.sleep(1500)
                if (homeWinner() != base) {
                    log("  КРИТИЧНО: HOME не восстановился. Останов. Не перезагружайте ТВ.")
                    return
                }
                log("  откат удался")
            }
        }
        log("Готово. Отключено в этой сессии: ${disabledNow.size}")
    }

    fun restore(disabledNow: List<String>) {
        log("=== Откат ===")
        if (disabledNow.isEmpty()) {
            log("нечего восстанавливать")
            return
        }
        for (p in disabledNow) {
            log("Включаю: $p")
            log(adb.shellText("pm enable $p").trim().take(200))
        }
        log("HOME: " + (homeWinner() ?: "НИКТО"))
        log("Готово.")
    }

    // ------------------------------------------------------------ скачивание
    private fun downloadLatestApk(): File? {
        try {
            val conn = URL(Constants.LAUNCHER_RELEASE_API).openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", "HomeTVCleaner")
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.connectTimeout = 15000
            conn.readTimeout = 15000
            val json = conn.inputStream.bufferedReader().readText()

            val regex = Regex("\"browser_download_url\"\\s*:\\s*\"(https://[^\"]+\\.apk)\"")
            val url = regex.find(json)?.groupValues?.get(1)
            if (url == null) {
                log("В релизе не нашлось .apk")
                return null
            }
            log("URL: $url")

            val apkConn = URL(url).openConnection() as HttpURLConnection
            apkConn.setRequestProperty("User-Agent", "HomeTVCleaner")
            apkConn.connectTimeout = 30000
            apkConn.readTimeout = 60000
            val file = File(cacheDir, "Projectivy.apk")
            apkConn.inputStream.use { input -> file.outputStream().use { it.write(input.readBytes()) } }
            return file
        } catch (e: Exception) {
            log("Ошибка загрузки: ${e.message}")
            return null
        }
    }
}
