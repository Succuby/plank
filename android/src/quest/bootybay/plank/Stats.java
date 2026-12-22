package quest.bootybay.plank;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

// History, per-app/site counts and the leaderboard (same model as the Windows Stats class).
final class Stats {
    static final String BACKGROUND = "Background apps";

    static final class Entry { long time; String domain; int type; int verdict; String who; }
    static final class KV { final String k; final long v; KV(String k, long v) { this.k = k; this.v = v; } }

    final Object lock = new Object();
    private final File file;
    long totalQueries, totalBlocked;
    String since;
    HashMap<String, long[]> hours = new HashMap<>();                            // yyyyMMddHH -> [queries, blocked]
    HashMap<String, HashMap<String, Long>> dayDomains = new HashMap<>();
    HashMap<String, HashMap<String, Long>> daySites = new HashMap<>();
    HashMap<String, Long> allDomains = new HashMap<>();
    HashMap<String, Long> allSites = new HashMap<>();
    HashMap<String, HashMap<String, Long>> siteDomains = new HashMap<>();
    HashMap<String, String> siteLastSeen = new HashMap<>();

    final Entry[] ring = new Entry[3000];
    int ringPos;
    long version;

    // site guess for browsers: the page you open is looked up first, then its ads within seconds
    private String curSite; private long curStart, curActive;
    private final HashMap<String, Long> seen = new HashMap<>();
    private static final HashSet<String> INFRA = new HashSet<>(Arrays.asList(
            "gstatic.com", "googleapis.com", "googleusercontent.com", "gvt1.com", "gvt2.com", "gvt3.com", "ggpht.com", "ytimg.com", "google.com", "pki.goog",
            "googlevideo.com", "android.com", "googlezip.net", "withgoogle.com", "youtube.com",
            "cloudflare.com", "cloudflare-dns.com", "cloudfront.net", "akamaihd.net", "akamaized.net", "akamaiedge.net", "akamai.net", "edgekey.net",
            "edgesuite.net", "fastly.net", "fastly.com", "jsdelivr.net", "unpkg.com", "msedge.net", "azureedge.net", "azurefd.net", "trafficmanager.net",
            "windows.com", "windows.net", "microsoft.com", "live.com", "office.com", "office.net", "msn.com", "bing.com", "bing.net",
            "digicert.com", "lencr.org", "sectigo.com", "usertrust.com", "globalsign.com",
            "mozilla.net", "mozilla.com", "mozilla.org", "firefox.com", "apple.com", "icloud.com", "fbcdn.net", "twimg.com",
            "samsung.com", "samsungapps.com", "samsungcloud.com", "samsungosp.com", "xiaomi.com", "xiaomi.net", "miui.com", "oppomobile.com", "hicloud.com",
            "whatsapp.net", "tailscale.com", "ts.net", "amazonaws.com", "github.io", "githubusercontent.com", "hagezi.com", "arpa", "local", "lan", "home"));

    Stats(File f) {
        file = f;
        since = fmt("yyyy-MM-dd", System.currentTimeMillis());
        load();
    }

    static String fmt(String pattern, long t) { return new SimpleDateFormat(pattern, java.util.Locale.US).format(new Date(t)); }

    static long daysAgo(int n) { Calendar c = Calendar.getInstance(); c.add(Calendar.DAY_OF_YEAR, -n); return c.getTimeInMillis(); }

    static String siteOf(String host) {
        String[] parts = host.split("\\.");
        if (parts.length <= 2) return host;
        String sld = parts[parts.length - 2], tld = parts[parts.length - 1];
        boolean cc2 = tld.length() == 2 && Arrays.asList("co", "com", "net", "org", "gov", "edu", "ac", "or", "ne", "go", "gv").contains(sld);
        int take = cc2 ? 3 : 2;
        StringBuilder sb = new StringBuilder();
        for (int i = parts.length - take; i < parts.length; i++) { if (sb.length() > 0) sb.append('.'); sb.append(parts[i]); }
        return sb.toString();
    }

    private static void bump(HashMap<String, Long> d, String k) { Long v = d.get(k); d.put(k, v == null ? 1 : v + 1); }
    private static HashMap<String, Long> sub(HashMap<String, HashMap<String, Long>> d, String k) {
        HashMap<String, Long> x = d.get(k);
        if (x == null) { x = new HashMap<>(); d.put(k, x); }
        return x;
    }

    // app = the app that asked (null if unknown); browser = it is a web browser, so guess the site instead
    void record(String name, int qtype, int verdict, String app, boolean browser) {
        long now = System.currentTimeMillis();
        synchronized (lock) {
            String who;
            boolean guess = app == null || browser;
            boolean lookup = qtype == 1 || qtype == 28 || qtype == 65;
            if (guess && verdict == 0 && lookup && name.indexOf('.') > 0) {
                String s = siteOf(name);
                String tld = s.substring(s.lastIndexOf('.') + 1);
                if (!INFRA.contains(s) && !INFRA.contains(tld)) {
                    Long last = seen.get(s);
                    boolean fresh = last == null || now - last > 120000;
                    if (s.equals(curSite)) curActive = now;
                    else if (fresh && (curSite == null || now - curStart > 4000)) {
                        curSite = s; curStart = curActive = now;
                        siteLastSeen.put(s, fmt("yyyy-MM-dd HH:mm", now));
                    }
                    seen.put(s, now);
                    if (seen.size() > 5000) seen.clear();
                }
            }
            if (verdict != 0) {
                if (guess) who = (curSite != null && now - curActive < 10000) ? curSite : (app != null ? app : BACKGROUND);
                else who = app;
                String day = fmt("yyyyMMdd", now);
                totalBlocked++;
                bump(sub(dayDomains, day), name);
                bump(sub(daySites, day), who);
                bump(allDomains, name);
                bump(allSites, who);
                HashMap<String, Long> sd = sub(siteDomains, who);
                if (sd.size() < 300 || sd.containsKey(name)) bump(sd, name);
                if (!who.equals(BACKGROUND)) siteLastSeen.put(who, fmt("yyyy-MM-dd HH:mm", now));
            } else who = app;
            totalQueries++;
            String hour = fmt("yyyyMMddHH", now);
            long[] h = hours.get(hour);
            if (h == null) { h = new long[2]; hours.put(hour, h); }
            h[0]++; if (verdict != 0) h[1]++;
            Entry e = new Entry();
            e.time = now; e.domain = name; e.type = qtype; e.verdict = verdict; e.who = who;
            ring[ringPos] = e;
            ringPos = (ringPos + 1) % ring.length;
            version++;
        }
    }

    List<Entry> recent(int max) {
        List<Entry> r = new ArrayList<>();
        synchronized (lock) {
            for (int i = 1; i <= ring.length && r.size() < max; i++) {
                Entry e = ring[(ringPos - i + ring.length) % ring.length];
                if (e == null) break;
                r.add(e);
            }
        }
        return r;
    }

    private static List<KV> sorted(Map<String, Long> src, int n) {
        List<KV> l = new ArrayList<>(src.size());
        for (Map.Entry<String, Long> e : src.entrySet()) l.add(new KV(e.getKey(), e.getValue()));
        Collections.sort(l, (a, b) -> Long.compare(b.v, a.v));
        return l.size() > n ? new ArrayList<>(l.subList(0, n)) : l;
    }

    // range: 0 = today, 1 = last 7 days, 2 = all time
    List<KV> top(boolean sites, int range, int n) {
        synchronized (lock) {
            if (range == 2) return sorted(sites ? allSites : allDomains, n);
            HashMap<String, Long> src = new HashMap<>();
            int days = range == 0 ? 1 : 7;
            for (int i = 0; i < days; i++) {
                HashMap<String, Long> d = (sites ? daySites : dayDomains).get(fmt("yyyyMMdd", daysAgo(i)));
                if (d != null) for (Map.Entry<String, Long> kv : d.entrySet()) { Long v = src.get(kv.getKey()); src.put(kv.getKey(), (v == null ? 0 : v) + kv.getValue()); }
            }
            return sorted(src, n);
        }
    }

    long day(int which, int ago) {   // which 0 = queries, 1 = blocked
        synchronized (lock) {
            String day = fmt("yyyyMMdd", daysAgo(ago));
            long t = 0;
            for (Map.Entry<String, long[]> kv : hours.entrySet()) if (kv.getKey().startsWith(day)) t += kv.getValue()[which];
            return t;
        }
    }

    long[] hour(long t) {
        synchronized (lock) { long[] v = hours.get(fmt("yyyyMMddHH", t)); return v != null ? new long[] { v[0], v[1] } : new long[2]; }
    }

    List<KV> siteTop(String site, int n) {
        synchronized (lock) { HashMap<String, Long> d = siteDomains.get(site); return d != null ? sorted(d, n) : new ArrayList<>(); }
    }

    String lastSeen(String site) { synchronized (lock) { String s = siteLastSeen.get(site); return s == null ? "" : s; } }

    // ------------------------------------------------------------ persistence
    private static JSONObject flat(Map<String, Long> m) throws Exception {
        JSONObject o = new JSONObject();
        for (Map.Entry<String, Long> e : m.entrySet()) o.put(e.getKey(), (long) e.getValue());
        return o;
    }
    private static JSONObject nested(Map<String, HashMap<String, Long>> m) throws Exception {
        JSONObject o = new JSONObject();
        for (Map.Entry<String, HashMap<String, Long>> e : m.entrySet()) o.put(e.getKey(), flat(e.getValue()));
        return o;
    }
    private static HashMap<String, Long> readFlat(JSONObject o) {
        HashMap<String, Long> m = new HashMap<>();
        if (o == null) return m;
        for (Iterator<String> it = o.keys(); it.hasNext(); ) { String k = it.next(); m.put(k, o.optLong(k)); }
        return m;
    }
    private static HashMap<String, HashMap<String, Long>> readNested(JSONObject o) {
        HashMap<String, HashMap<String, Long>> m = new HashMap<>();
        if (o == null) return m;
        for (Iterator<String> it = o.keys(); it.hasNext(); ) { String k = it.next(); m.put(k, readFlat(o.optJSONObject(k))); }
        return m;
    }

    private void load() {
        if (!file.exists()) return;
        try {
            byte[] b = new byte[(int) file.length()];
            try (FileInputStream in = new FileInputStream(file)) { int got = 0; while (got < b.length) { int k = in.read(b, got, b.length - got); if (k <= 0) break; got += k; } }
            JSONObject o = new JSONObject(new String(b, StandardCharsets.UTF_8));
            totalQueries = o.optLong("totalQueries"); totalBlocked = o.optLong("totalBlocked");
            since = o.optString("since", since);
            JSONObject h = o.optJSONObject("hours");
            if (h != null) for (Iterator<String> it = h.keys(); it.hasNext(); ) {
                String k = it.next(); JSONArray a = h.optJSONArray(k);
                if (a != null && a.length() >= 2) hours.put(k, new long[] { a.optLong(0), a.optLong(1) });
            }
            dayDomains = readNested(o.optJSONObject("dayDomains"));
            daySites = readNested(o.optJSONObject("daySites"));
            allDomains = readFlat(o.optJSONObject("allDomains"));
            allSites = readFlat(o.optJSONObject("allSites"));
            siteDomains = readNested(o.optJSONObject("siteDomains"));
            JSONObject ls = o.optJSONObject("siteLastSeen");
            if (ls != null) for (Iterator<String> it = ls.keys(); it.hasNext(); ) { String k = it.next(); siteLastSeen.put(k, ls.optString(k)); }
        } catch (Exception e) {
            // damaged file: keep it aside and start fresh
            file.renameTo(new File(file.getPath() + ".bad"));
        }
    }

    private static <V> void trimKeys(HashMap<String, V> m, String cut) {
        m.keySet().removeIf(k -> k.compareTo(cut) < 0);
    }

    void save() {
        String json;
        synchronized (lock) {
            String cut = fmt("yyyyMMdd", daysAgo(31));
            trimKeys(hours, cut); trimKeys(dayDomains, cut); trimKeys(daySites, cut);
            if (allDomains.size() > 25000) { HashMap<String, Long> k = new HashMap<>(); for (KV kv : sorted(allDomains, 20000)) k.put(kv.k, kv.v); allDomains = k; }
            if (allSites.size() > 6000) {
                HashSet<String> keep = new HashSet<>(); for (KV kv : sorted(allSites, 5000)) keep.add(kv.k);
                allSites.keySet().retainAll(keep); siteDomains.keySet().retainAll(keep);
            }
            if (siteLastSeen.size() > 8000) {
                List<Map.Entry<String, String>> l = new ArrayList<>(siteLastSeen.entrySet());
                Collections.sort(l, (a, b) -> b.getValue().compareTo(a.getValue()));
                HashMap<String, String> k = new HashMap<>(); for (int i = 0; i < 6000; i++) k.put(l.get(i).getKey(), l.get(i).getValue());
                siteLastSeen = k;
            }
            try {
                JSONObject o = new JSONObject();
                o.put("totalQueries", totalQueries); o.put("totalBlocked", totalBlocked); o.put("since", since);
                JSONObject h = new JSONObject();
                for (Map.Entry<String, long[]> e : hours.entrySet()) h.put(e.getKey(), new JSONArray().put(e.getValue()[0]).put(e.getValue()[1]));
                o.put("hours", h);
                o.put("dayDomains", nested(dayDomains)); o.put("daySites", nested(daySites));
                o.put("allDomains", flat(allDomains)); o.put("allSites", flat(allSites));
                o.put("siteDomains", nested(siteDomains));
                JSONObject ls = new JSONObject(); for (Map.Entry<String, String> e : siteLastSeen.entrySet()) ls.put(e.getKey(), e.getValue());
                o.put("siteLastSeen", ls);
                json = o.toString();
            } catch (Exception e) { return; }
        }
        try {
            File tmp = new File(file.getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(json.getBytes(StandardCharsets.UTF_8)); out.getFD().sync(); }
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file); }
        } catch (Exception ignored) { }
    }

    void reset() {
        synchronized (lock) {
            totalQueries = totalBlocked = 0; since = fmt("yyyy-MM-dd", System.currentTimeMillis());
            hours.clear(); dayDomains.clear(); daySites.clear(); allDomains.clear(); allSites.clear(); siteDomains.clear(); siteLastSeen.clear();
            Arrays.fill(ring, null); ringPos = 0; curSite = null; seen.clear(); version++;
        }
        save();
    }
}
