package quest.bootybay.plank;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

final class Settings {
    String list = "pro";            // HaGeZi list id
    boolean threats = false;        // add HaGeZi TIF medium (malware, phishing, scams)
    String upstream = "cloudflare";
    boolean enabled = false;        // shields wanted on
    boolean boot = true;            // raise the shields when the phone starts
    String lastUpdate = "";
    long lastUpdateMs = 0;
    List<String> allow = new ArrayList<>();
    List<String> block = new ArrayList<>();

    static Settings load(Context c) {
        SharedPreferences p = c.getSharedPreferences("plank", Context.MODE_PRIVATE);
        Settings s = new Settings();
        s.list = p.getString("list", s.list);
        s.threats = p.getBoolean("threats", s.threats);
        s.upstream = p.getString("upstream", s.upstream);
        s.enabled = p.getBoolean("enabled", s.enabled);
        s.boot = p.getBoolean("boot", s.boot);
        s.lastUpdate = p.getString("lastUpdate", "");
        s.lastUpdateMs = p.getLong("lastUpdateMs", 0);
        s.allow = lines(p.getString("allow", ""));
        s.block = lines(p.getString("block", ""));
        boolean known = false;
        for (String id : Lists.IDS) if (id.equals(s.list)) known = true;
        if (!known) s.list = "pro";
        return s;
    }

    synchronized void save(Context c) {
        c.getSharedPreferences("plank", Context.MODE_PRIVATE).edit()
                .putString("list", list).putBoolean("threats", threats).putString("upstream", upstream)
                .putBoolean("enabled", enabled).putBoolean("boot", boot)
                .putString("lastUpdate", lastUpdate).putLong("lastUpdateMs", lastUpdateMs)
                .putString("allow", String.join("\n", allow)).putString("block", String.join("\n", block))
                .apply();
    }

    static List<String> lines(String t) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String s : t.split("[\\r\\n,; ]+")) { String d = Blocklist.clean(s); if (d.length() > 0) out.add(d); }
        return new ArrayList<>(out);
    }
}

final class Lists {
    static final String[] IDS = { "light", "multi", "pro", "pro.plus", "ultimate" };
    static final String[] NAMES = { "Cabin Boy", "Deckhand", "First Mate", "Quartermaster", "Dread Captain" };
    static final String[] INFO = {
            "Tosses the worst ads overboard. Never rocks the boat.",
            "Swabs the deck of ads and trackers. Every app stays afloat.",
            "Sinks ads, trackers, snoopers and scams. Hardly an app springs a leak.",
            "Runs a tight ship. Now and then an app needs a pardon (Allow).",
            "No mercy, no quarter. Expect to pardon a few things." };

    static String name(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return NAMES[i];
        return id;
    }
}

final class Upstreams {
    static final String[] IDS = { "cloudflare", "adguard", "google" };
    static final String[] SHORT = { "Cloudflare", "AdGuard", "Google" };
    static final String[] NAMES = { "Cloudflare (1.1.1.1)", "AdGuard, unfiltered (94.140.14.140)", "Google (8.8.8.8)" };
    private static final String[] URLS = { "https://1.1.1.1/dns-query", "https://94.140.14.140/dns-query", "https://8.8.8.8/dns-query" };
    private static final String[] PLAIN = { "1.1.1.1", "94.140.14.140", "8.8.8.8" };

    static int index(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return i;
        return 0;
    }

    static String[] order(String first) {
        int f = index(first);
        String[] o = new String[URLS.length];
        o[0] = URLS[f];
        int k = 1;
        for (int i = 0; i < URLS.length; i++) if (i != f) o[k++] = URLS[i];
        return o;
    }

    static String plainFor(String first) { return PLAIN[index(first)]; }
}
