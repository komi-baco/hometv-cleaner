package com.hometv.cleaner

object Constants {
    /**
     * Ссылка «угостить автора». Пустая строка — кнопка в приложении скрыта.
     * Подставляется на этапе сборки, чтобы не тащить в код ничего лишнего.
     */
    const val SUPPORT_URL = "https://yoomoney.ru/to/4100119702753232"

    /** Projectivy Launcher (открытый GitHub-репозиторий, скачивается по желанию пользователя). */
    const val LAUNCHER_PKG = "com.spocky.projengmenu"
    const val LAUNCHER_ACT = "$LAUNCHER_PKG/com.spocky.projengmenu.ui.home.MainActivity"
    const val LAUNCHER_RELEASE_API = "https://api.github.com/repos/spocky/miproja1/releases/latest"

    /**
     * Не отключаем никогда: это HOME-кандидаты из прошивки. Отключить их без
     * рабочего домашнего экрана = вечная заставка, лечится только прошивкой с USB.
     */
    val DENY = setOf(
        "com.google.android.apps.tv.launcherx",
        "com.google.android.tvlauncher",
        "com.google.android.tungsten.setupwraith",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.vending",
        "com.android.systemui",
        "com.android.settings",
        "com.android.tv",
        "com.android.tv.settings",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.webview",
        "com.android.providers.tv",
        "com.google.android.apps.mediashell",
        // MiTV: это домашний экран и его полки на Xiaomi — трогать нельзя
        "com.mitv.tvhome",
        "com.mitv.tvhome.atv",
        "com.mitv.tvhome.mitvplus",
        "com.mitv.tvhome.michannel",
        LAUNCHER_PKG
    )

    /** Кандидаты на чистку: реклама, телеметрия, неиспользуемое. */
    val CAND = listOf(
        // Xiaomi / MiTV
        "com.miui.systemAdSolution",
        "com.miui.tv.analytics",
        "com.xiaomi.mitv.advertise",
        "com.xiaomi.statistic",
        "com.xiaomi.mitv.updateservice",
        "com.xiaomi.mitv.tvmanager",
        "com.xiaomi.mitv.payment",
        "com.xiaomi.tweather",
        "com.xiaomi.dlnatvservice",
        "com.xiaomi.mitv.assistant.manual",
        "com.mitv.screensaver",
        "com.mitv.dream",
        // Google TV / Android TV
        "com.google.android.tvrecommendations",
        "com.google.android.feedback",
        "com.google.android.partnersetup",
        "com.google.android.videos",
        "com.google.android.music",
        "com.google.android.play.games",
        "com.google.android.leanbacklauncher.recommendations",
        "com.android.printspooler",
        "com.google.android.apps.youtube.music"
        // "com.google.android.youtube.tv" — раскомментируйте, если YouTube не нужен
    )
}
