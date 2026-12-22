package quest.bootybay.plank;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Shared by the VPN service, the screen, the tile and the boot receiver (one process).
final class Engine {
    static final String VERSION = "1.0.0";
    private static Engine inst;

    static synchronized Engine get(Context c) {
        if (inst == null) inst = new Engine(c.getApplicationContext());
        return inst;
    }
    static synchronized Engine peek() { return inst; }

    final Context ctx;
    final Settings st;
    final Blocklist list = new Blocklist();
    final Stats stats;
    volatile boolean active;        // filtering on (false while paused: plain forwarding)
    volatile boolean vpnUp;
    volatile long pauseUntil;
    final ExecutorService pool = Executors.newFixedThreadPool(16);
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    private static final class Cached { byte[] data; long stored, expires; int[] offs; long[] orig; }
    private final ConcurrentHashMap<String, Cached> cache = new ConcurrentHashMap<>();

    private Engine(Context c) {
        ctx = c;
        st = Settings.load(c);
        stats = new Stats(new java.io.File(c.getFilesDir(), "stats.json"));
        list.setUser(st.allow, st.block);
        reloadList(false);
    }

    void saveSettings() { st.save(ctx); }
    void clearCache() { cache.clear(); }

    void reloadList(boolean force) {
        bg.execute(() -> { list.load(ctx, st, force); cache.clear(); saveSettings(); });
    }
    void refreshIfStale() {
        if (System.currentTimeMillis() - st.lastUpdateMs > 24L * 3600 * 1000) reloadList(false);
    }
    void applyUserLists() {
        list.setUser(st.allow, st.block);
        cache.clear();
        saveSettings();
    }
    void saveStatsAsync() { bg.execute(stats::save); }

    // One DNS query in, one answer out (null = drop).
    byte[] handle(byte[] q, int len, String app, boolean browser) {
        Dns.Q dq = Dns.parse(q, 0, len);
        if (dq == null) return null;
        String name = dq.name;
        while (name.endsWith(".")) name = name.substring(0, name.length() - 1);

        // Firefox turns its own DNS-over-HTTPS off when this canary name does not exist
        if (name.equals("use-application-dns.net")) return Dns.rcode(q, dq.end, 3);

        int verdict = active ? list.check(name) : 0;
        stats.record(name, dq.type, verdict, app, browser);
        if (verdict != 0) return Dns.blocked(q, dq.end, dq.type);

        String key = name + "/" + dq.type + "/" + (q[dq.end - 1] & 0xFF);
        byte[] resp;
        Cached c = cache.get(key);
        long now = System.currentTimeMillis();
        if (c != null && c.expires > now) {
            resp = c.data.clone();
            long age = (now - c.stored) / 1000;
            for (int i = 0; i < c.offs.length; i++) Dns.put32(resp, c.offs[i], c.orig[i] > age ? c.orig[i] - age : 1);
        } else {
            byte[] fwd = Arrays.copyOf(q, len);
            fwd[0] = 0; fwd[1] = 0;   // DoH wants ID 0
            resp = forward(fwd);
            if (resp == null) return Dns.rcode(q, dq.end, 2);   // SERVFAIL
            int rcode = resp[3] & 0x0F;
            Dns.Ttl t = (rcode == 0 || rcode == 3) ? Dns.ttls(resp) : null;
            if (t != null) {
                long min = t.min;
                if (rcode == 3 || t.offs.length == 0) min = Math.min(min, 300);
                min = Math.max(5, Math.min(min, 86400));
                Cached n = new Cached();
                n.data = resp.clone(); n.stored = now; n.expires = now + min * 1000; n.offs = t.offs;
                n.orig = new long[t.offs.length];
                for (int i = 0; i < t.offs.length; i++) n.orig[i] = Dns.u32(resp, t.offs[i]);
                if (cache.size() > 20000) cache.clear();
                cache.put(key, n);
            }
        }
        resp[0] = q[0]; resp[1] = q[1];
        // No truncation: the tunnel MTU is large and there is no TCP fallback inside it,
        // so the full answer is always sent over UDP.
        return resp;
    }

    private byte[] forward(byte[] q) {
        for (String url : Upstreams.order(st.upstream)) {
            try { byte[] b = doh(url, q); if (b != null && b.length >= 12) return b; } catch (Exception ignored) { }
        }
        // last resort: plain DNS, so the internet keeps working if HTTPS to the resolvers is blocked
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(3000);
            s.send(new DatagramPacket(q, q.length, InetAddress.getByName(Upstreams.plainFor(st.upstream)), 53));
            byte[] buf = new byte[8192];
            DatagramPacket p = new DatagramPacket(buf, buf.length);
            s.receive(p);
            return Arrays.copyOf(buf, p.getLength());
        } catch (Exception ignored) { }
        return null;
    }

    private static byte[] doh(String url, byte[] q) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(3500); c.setReadTimeout(3500);
            c.setDoOutput(true); c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/dns-message");
            c.setRequestProperty("Accept", "application/dns-message");
            c.setFixedLengthStreamingMode(q.length);
            try (OutputStream o = c.getOutputStream()) { o.write(q); }
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream(512);
                byte[] b = new byte[4096]; int n;
                while ((n = in.read(b)) > 0) bo.write(b, 0, n);
                return bo.toByteArray();
            }
        } finally {
            // keep the connection pooled: only disconnect on failure paths is not needed,
            // the stream close above returns the socket to the pool
        }
    }
}
