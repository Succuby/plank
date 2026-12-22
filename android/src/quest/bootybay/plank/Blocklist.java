package quest.bootybay.plank;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

// HaGeZi wildcard "onlydomains" lists. Kept as a sorted array of 64-bit hashes, so even the
// biggest list fits in a few MB on a phone. A name is blocked if it or any parent is listed.
final class Blocklist {
    private volatile long[] set = new long[0];
    private volatile Set<String> allow = Collections.emptySet(), mine = Collections.emptySet();
    volatile String status = "Loading the blocklist…";

    int count() { return set.length; }

    void setUser(List<String> allowList, List<String> blockList) {
        Set<String> a = new HashSet<>(), m = new HashSet<>();
        for (String s : allowList) { String d = clean(s); if (d.length() > 0) a.add(d); }
        for (String s : blockList) { String d = clean(s); if (d.length() > 0) m.add(d); }
        allow = a; mine = m;
    }

    static String clean(String s) {
        s = s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("*.")) s = s.substring(2);
        if (s.startsWith("http://") || s.startsWith("https://")) {
            try { String h = new URL(s).getHost(); if (h != null) s = h; } catch (Exception ignored) { }
        }
        int a = 0, b = s.length();
        while (a < b && ".:/ ".indexOf(s.charAt(a)) >= 0) a++;
        while (b > a && ". /".indexOf(s.charAt(b - 1)) >= 0) b--;
        return s.substring(a, b);
    }

    static long hash(String s, int from) {
        long x = 0xcbf29ce484222325L;
        for (int i = from; i < s.length(); i++) { x ^= s.charAt(i); x *= 0x100000001b3L; }
        return x ^ (x >>> 29);
    }

    // 1 = blocked by list, 2 = blocked by you, 0 = allowed (an Allow on a parent domain wins)
    int check(String name) {
        Set<String> a = allow, m = mine; long[] s = set;
        int verdict = 0, from = 0;
        while (true) {
            String d = from == 0 ? name : name.substring(from);
            if (a.contains(d)) return 0;
            if (verdict == 0) {
                if (m.contains(d)) verdict = 2;
                else if (s.length > 0 && Arrays.binarySearch(s, hash(name, from)) >= 0) verdict = 1;
            }
            int dot = name.indexOf('.', from);
            if (dot < 0) break;
            from = dot + 1;
        }
        return verdict;
    }

    private static String url(String id, int mirror) {
        return mirror == 0 ? "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/wildcard/" + id + "-onlydomains.txt"
                           : "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/" + id + "-onlydomains.txt";
    }

    private static boolean download(String u, File dest) {
        File tmp = new File(dest.getPath() + ".tmp");
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(u).openConnection();
            c.setConnectTimeout(20000); c.setReadTimeout(90000);
            c.setRequestProperty("User-Agent", "Plank-Android");
            if (c.getResponseCode() != 200) return false;
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] b = new byte[65536]; int n;
                while ((n = in.read(b)) > 0) out.write(b, 0, n);
            }
            // sanity check: the header names HaGeZi
            byte[] head = new byte[4096]; int got;
            try (FileInputStream f = new FileInputStream(tmp)) { got = Math.max(0, f.read(head)); }
            if (!new String(head, 0, got, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT).contains("hagezi")) { tmp.delete(); return false; }
            return tmp.renameTo(dest) || (dest.delete() && tmp.renameTo(dest));
        } catch (Exception e) {
            tmp.delete();
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // Loads the cached files, downloading the ones that are missing, older than a day, or (force) all of them.
    synchronized boolean load(Context ctx, Settings s, boolean force) {
        List<String> ids = new ArrayList<>();
        ids.add(s.list);
        if (s.threats) ids.add("tif.medium");
        long[] next = new long[1 << 18]; int n = 0;
        boolean downloaded = false, ok = true;
        for (String id : ids) {
            File file = new File(ctx.getFilesDir(), "list-" + id + ".txt");
            boolean stale = !file.exists() || System.currentTimeMillis() - file.lastModified() > 24L * 3600 * 1000;
            if (force || stale) {
                status = "Downloading the " + (id.equals("tif.medium") ? "Scam Guard" : Lists.name(id)) + " list…";
                boolean got = false;
                for (int m = 0; m < 2 && !got; m++) got = download(url(id, m), file);
                if (got) downloaded = true;
                else if (!file.exists()) { ok = false; continue; }
            }
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8), 1 << 16)) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.length() == 0 || line.charAt(0) == '#') continue;
                    String d = line.trim().toLowerCase(Locale.ROOT);
                    if (d.startsWith("*.")) d = d.substring(2);
                    if (d.length() == 0) continue;
                    if (n == next.length) next = Arrays.copyOf(next, next.length * 2);
                    next[n++] = hash(d, 0);
                }
            } catch (Exception e) { ok = false; }
        }
        if (n > 0 || set.length == 0) {
            long[] fin = Arrays.copyOf(next, n);
            Arrays.sort(fin);
            set = fin;
        }
        if (downloaded) {
            s.lastUpdate = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date());
            s.lastUpdateMs = System.currentTimeMillis();
        }
        status = ok ? String.format(Locale.getDefault(), "%,d ad and tracker domains on the list", count())
                    : (count() > 0 ? "Could not refresh the list, using the saved copy" : "Could not download the blocklist. Check the internet and press Update.");
        return ok;
    }
}
