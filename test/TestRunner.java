import com.hometv.cleaner.AdbManager;
import com.hometv.cleaner.HometvCleaner;

import kotlin.Unit;
import kotlin.jvm.functions.Function1;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Проверка Kotlin-логики на поддельном ТВ (mock-adb-server.js). */
public class TestRunner {

    static int pass = 0, fail = 0;
    static final StringBuilder log = new StringBuilder();

    static void ok(String m) { pass++; System.out.println("  ок    " + m); }
    static void bad(String m) { fail++; System.out.println("  ПЛОХО " + m); }
    static boolean has(String sub) { return log.toString().contains(sub); }
    static void expect(String sub, String m) { if (has(sub)) ok(m); else bad(m); }

    public static void main(String[] a) throws Exception {
        String host = a[0];
        int port = Integer.parseInt(a[1]);
        File cache = new File(a[2]);
        cache.mkdirs();

        AdbManager adb = new AdbManager(cache);
        adb.connect(host, port);
        if (!adb.isConnected()) { System.out.println("нет связи с макетом"); System.exit(1); }

        Function1<String, Unit> logFn = new Function1<String, Unit>() {
            public Unit invoke(String s) { log.append(s).append('\n'); System.out.println(s); return Unit.INSTANCE; }
        };
        HometvCleaner cleaner = new HometvCleaner(adb, cache, logFn);

        System.out.println("--- 1. отчёт");
        adb.shellText("mock reset");
        log.setLength(0);
        cleaner.report();
        expect("HOME фактически: com.google.android.apps.tv.launcherx", "отчёт: HOME показан верно");
        expect("можно:   com.google.android.tvrecommendations", "отчёт: кандидат помечен «можно»");
        expect("Android: 11", "отчёт: версия Android");
        if (adb.shellText("pm list packages -d").trim().isEmpty()) ok("отчёт: ничего не отключил");
        else bad("отчёт: ничего не отключил");

        System.out.println("--- 2. HOME определяется через resolve-activity, а не по списку");
        adb.shellText("mock addhome com.spocky.projengmenu");
        adb.shellText("cmd package set-home-activity com.spocky.projengmenu/com.spocky.projengmenu.ui.home.MainActivity");
        Thread.sleep(300);
        if ("com.spocky.projengmenu".equals(cleaner.homeWinner())) ok("HOME: победитель = Projectivy");
        else bad("HOME: победитель = " + cleaner.homeWinner());
        if (cleaner.homeIsProjectivy()) ok("HOME: homeIsProjectivy() true"); else bad("HOME: homeIsProjectivy() false");

        System.out.println("--- 3. чистка после успешной проверки");
        log.setLength(0);
        List<String> mine = new ArrayList<>();
        cleaner.clean(mine);
        int n = adb.shellText("pm list packages -d").split("\n").length;
        if (n == 5) ok("чистка: отключено 5 пакетов"); else bad("чистка: отключено " + n);
        expect("OK", "чистка: HOME проверялся после каждого");
        if (mine.size() == 5) ok("чистка: список «наше» = 5"); else bad("чистка: список «наше» = " + mine.size());

        System.out.println("--- 4. откат");
        log.setLength(0);
        cleaner.restore(new ArrayList<>(mine));
        if (adb.shellText("pm list packages -d").trim().isEmpty()) ok("откат: всё включено");
        else bad("откат: всё включено");

        System.out.println("--- 5. авто-откат при потере HOME");
        adb.shellText("mock reset");
        adb.shellText("mock addhome com.spocky.projengmenu");
        adb.shellText("cmd package set-home-activity com.spocky.projengmenu/com.spocky.projengmenu.ui.home.MainActivity");
        adb.shellText("mock break com.google.android.tvrecommendations");
        log.setLength(0);
        List<String> mine2 = new ArrayList<>();
        cleaner.clean(mine2);
        expect("откат com.google.android.tvrecommendations", "откат: сработал");
        if (!adb.shellText("pm list packages -d").contains("com.google.android.tvrecommendations"))
            ok("откат: пакет реально включён");
        else bad("откат: пакет реально включён");
        adb.shellText("mock nobreak");

        System.out.println("--- 6. чистка не идёт, если HOME не лаунчер");
        adb.shellText("mock reset");
        log.setLength(0);
        List<String> mine3 = new ArrayList<>();
        cleaner.clean(mine3);
        expect("СТОП: HOME не Projectivy", "защита: чистка без лаунчера запрещена");
        if (adb.shellText("pm list packages -d").trim().isEmpty()) ok("защита: ничего не отключено");
        else bad("защита: ничего не отключено");

        System.out.println();
        System.out.println("итог: ок=" + pass + " плохо=" + fail);
        adb.close();
        if (fail > 0) System.exit(1);
    }
}
