package quest.bootybay.plank;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.system.OsConstants;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

// A "VPN" that only carries DNS: Android sends every lookup to Plank's address inside the
// tunnel, ads are answered with 0.0.0.0 on the phone, the rest goes out over encrypted DNS.
// All other traffic never enters the tunnel, so speed and battery stay the same.
public final class PlankVpn extends VpnService {
    static final String START = "quest.bootybay.plank.START", STOP = "quest.bootybay.plank.STOP",
            PAUSE = "quest.bootybay.plank.PAUSE", RESUME = "quest.bootybay.plank.RESUME";
    private static final String V4_ME = "10.111.222.1", V4_DNS = "10.111.222.2";
    private static final String V6_ME = "fd00:706c:616e:6b00::1", V6_DNS = "fd00:706c:616e:6b00::2";
    private static final int NOTE_ID = 1;

    private Engine eng;
    private ParcelFileDescriptor tun;
    private FileOutputStream out;
    private Thread reader;
    private ConnectivityManager cm;
    private final Handler h = new Handler(Looper.getMainLooper());
    private long lastNoteBlocked = -1; private boolean lastNotePaused; private int ticks;
    private byte[] dns4, dns6;

    // app attribution (Android 10+): who owns the socket that sent the lookup
    private static final class App { final String label; final boolean browser; App(String l, boolean b) { label = l; browser = b; } }
    private final ConcurrentHashMap<Integer, App> apps = new ConcurrentHashMap<>();
    private final HashSet<String> browsers = new HashSet<>();

    @Override public void onCreate() {
        super.onCreate();
        eng = Engine.get(this);
        cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        try { dns4 = InetAddress.getByName(V4_DNS).getAddress(); dns6 = InetAddress.getByName(V6_DNS).getAddress(); } catch (Exception ignored) { }
        String[] known = { "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary", "org.chromium.chrome", "org.mozilla.firefox",
                "org.mozilla.firefox_beta", "org.mozilla.fenix", "org.mozilla.focus", "org.mozilla.fennec_fdroid", "com.brave.browser", "com.microsoft.emmx",
                "com.opera.browser", "com.opera.mini.native", "com.opera.gx", "com.sec.android.app.sbrowser", "com.duckduckgo.mobile.android",
                "com.vivaldi.browser", "com.kiwibrowser.browser", "com.mi.globalbrowser", "com.UCMobile.intl", "com.yandex.browser", "mark.via.gp",
                "app.vanadium.browser", "com.ecosia.android", "org.torproject.torbrowser", "com.huawei.browser", "com.heytap.browser" };
        for (String k : known) browsers.add(k);
        try {
            List<ResolveInfo> l = getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com")), PackageManager.MATCH_ALL);
            for (ResolveInfo r : l) if (r.activityInfo != null) browsers.add(r.activityInfo.packageName);
        } catch (Exception ignored) { }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? START : intent.getAction();
        if (STOP.equals(a)) { stopShields(true); return START_NOT_STICKY; }
        if (PAUSE.equals(a)) { if (tun != null) { eng.pauseUntil = System.currentTimeMillis() + 10 * 60 * 1000L; eng.active = false; eng.clearCache(); note(); } return START_STICKY; }
        if (RESUME.equals(a)) { eng.pauseUntil = 0; eng.active = true; eng.clearCache(); note(); return START_STICKY; }
        startShields();   // START, or the system starting us (always-on VPN, restart)
        return START_STICKY;
    }

    private void startShields() {
        goForeground();
        if (tun != null) return;
        try {
            Builder b = new Builder()
                    .setSession("Plank")
                    .addAddress(V4_ME, 32)
                    .addDnsServer(V4_DNS)
                    .addRoute(V4_DNS, 32)
                    .setMtu(16384)
                    .setBlocking(true);
            try { b.addAddress(V6_ME, 128); b.addDnsServer(V6_DNS); b.addRoute(V6_DNS, 128); } catch (Exception ignored) { }
            if (Build.VERSION.SDK_INT >= 29) b.setMetered(false);   // follow the real network, never mark Wi-Fi as metered
            b.setConfigureIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
            tun = b.establish();
        } catch (Exception e) { tun = null; }
        if (tun == null) { stopShields(false); return; }   // permission missing or another VPN refused
        out = new FileOutputStream(tun.getFileDescriptor());
        final FileInputStream in = new FileInputStream(tun.getFileDescriptor());
        eng.pauseUntil = 0;
        eng.active = true;
        eng.vpnUp = true;
        eng.clearCache();
        if (!eng.st.enabled) { eng.st.enabled = true; eng.saveSettings(); }
        eng.refreshIfStale();
        reader = new Thread(() -> readLoop(in), "plank-tun");
        reader.start();
        h.removeCallbacks(tick);
        h.postDelayed(tick, 1000);
        note();
        ShieldTile.refresh(this);
    }

    private void stopShields(boolean user) {
        h.removeCallbacks(tick);
        eng.vpnUp = false;
        eng.active = false;
        eng.pauseUntil = 0;
        if (user && eng.st.enabled) { eng.st.enabled = false; eng.saveSettings(); }
        ParcelFileDescriptor t = tun; tun = null;
        if (t != null) try { t.close(); } catch (Exception ignored) { }
        if (reader != null) reader.interrupt();
        eng.saveStatsAsync();
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        stopSelf();
        ShieldTile.refresh(this);
    }

    @Override public void onRevoke() {   // another VPN took over, or the user revoked Plank in Android settings
        stopShields(true);
        super.onRevoke();
    }

    @Override public void onDestroy() {
        if (tun != null) stopShields(false);
        super.onDestroy();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (tun == null) return;
            ticks++;
            if (eng.pauseUntil != 0 && System.currentTimeMillis() >= eng.pauseUntil) { eng.pauseUntil = 0; eng.active = true; eng.clearCache(); }
            if (ticks % 5 == 0) note();
            if (ticks % 60 == 0) eng.saveStatsAsync();
            if (ticks % 3600 == 0) eng.refreshIfStale();
            h.postDelayed(this, 1000);
        }
    };

    // ------------------------------------------------------------ notification
    private void goForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel("shield", "Shields", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Shows that Plank is guarding this phone");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
        Notification n = build();
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(NOTE_ID, n);
        } catch (Exception ignored) { }
    }

    private Notification build() {
        boolean paused = eng.pauseUntil > System.currentTimeMillis();
        long today = eng.stats.day(1, 0);
        PendingIntent open = PendingIntent.getActivity(this, 1, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent pr = PendingIntent.getService(this, 2, new Intent(this, PlankVpn.class).setAction(paused ? RESUME : PAUSE), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent off = PendingIntent.getService(this, 3, new Intent(this, PlankVpn.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String txt = String.format(Locale.getDefault(), "%,d ads sunk today", today);
        if (paused) {
            long left = (eng.pauseUntil - System.currentTimeMillis() + 59999) / 60000;
            txt = "Paused, shields back up in " + left + " min · " + txt;
        }
        return new Notification.Builder(this, "shield")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(paused ? "Plank: paused" : "Plank: shields up")
                .setContentText(txt)
                .setColor(0xFF00E5FF)
                .setOngoing(true)
                .setShowWhen(false)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, paused ? "Resume" : "Pause 10 min", pr).build())
                .addAction(new Notification.Action.Builder(null, "Turn off", off).build())
                .build();
    }

    private void note() {
        if (tun == null) return;
        boolean paused = eng.pauseUntil > System.currentTimeMillis();
        long b = eng.stats.day(1, 0);
        if (b == lastNoteBlocked && paused == lastNotePaused && !paused) return;
        lastNoteBlocked = b; lastNotePaused = paused;
        try { ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NOTE_ID, build()); } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------ packets
    private void readLoop(FileInputStream in) {
        byte[] buf = new byte[32767];
        while (tun != null && !Thread.currentThread().isInterrupted()) {
            int n;
            try { n = in.read(buf); } catch (Exception e) { break; }
            if (n <= 0) { if (n < 0) break; continue; }
            try { packet(buf, n); } catch (Exception ignored) { }
        }
    }

    private void packet(byte[] b, int n) {
        int ver = (b[0] & 0xFF) >> 4;
        int ipLen, srcOff, dstOff, alen;
        if (ver == 4) {
            ipLen = (b[0] & 0x0F) * 4;
            if (n < ipLen + 8 || (b[9] & 0xFF) != 17) return;                 // UDP only
            if (((b[6] & 0x1F) | (b[7] & 0xFF)) != 0 || (b[6] & 0x20) != 0) return;  // no fragments
            srcOff = 12; dstOff = 16; alen = 4;
        } else if (ver == 6) {
            ipLen = 40;
            if (n < 48 || (b[6] & 0xFF) != 17) return;
            srcOff = 8; dstOff = 24; alen = 16;
        } else return;
        int dport = ((b[ipLen + 2] & 0xFF) << 8) | (b[ipLen + 3] & 0xFF);
        if (dport != 53) return;
        int udpLen = ((b[ipLen + 4] & 0xFF) << 8) | (b[ipLen + 5] & 0xFF);
        int dlen = Math.min(udpLen - 8, n - ipLen - 8);
        if (dlen < 12) return;
        final byte[] src = java.util.Arrays.copyOfRange(b, srcOff, srcOff + alen);
        final byte[] dst = java.util.Arrays.copyOfRange(b, dstOff, dstOff + alen);
        final int sport = ((b[ipLen] & 0xFF) << 8) | (b[ipLen + 1] & 0xFF);
        final byte[] q = java.util.Arrays.copyOfRange(b, ipLen + 8, ipLen + 8 + dlen);
        final boolean v6 = ver == 6;
        eng.pool.execute(() -> {
            try {
                App app = owner(v6, src, sport, dst);
                byte[] resp = eng.handle(q, q.length, app == null ? null : app.label, app != null && app.browser);
                if (resp != null) reply(v6, dst, src, sport, resp);
            } catch (Exception ignored) { }
        });
    }

    private App owner(boolean v6, byte[] src, int sport, byte[] dst) {
        if (Build.VERSION.SDK_INT < 29 || cm == null) return null;
        int uid;
        try {
            uid = cm.getConnectionOwnerUid(OsConstants.IPPROTO_UDP,
                    new InetSocketAddress(InetAddress.getByAddress(src), sport), new InetSocketAddress(InetAddress.getByAddress(dst), 53));
        } catch (Exception e) { return null; }
        if (uid < 0) return null;
        App a = apps.get(uid);
        if (a != null) return a.label == null ? null : a;
        String label = null; boolean br = false;
        if (uid == 1000) label = "Android system";
        else if (uid >= 10000) {
            PackageManager pm = getPackageManager();
            String[] pk = pm.getPackagesForUid(uid);
            if (pk != null && pk.length > 0) {
                String best = pk[0];
                for (String p : pk) if (browsers.contains(p)) { best = p; br = true; }
                try {
                    ApplicationInfo ai = pm.getApplicationInfo(best, 0);
                    label = pm.getApplicationLabel(ai).toString();
                } catch (Exception e) { label = best; }
                if (pk.length > 1 && !br) label = label + " (+" + (pk.length - 1) + ")";
            }
        }
        a = new App(label, br);
        apps.put(uid, a);
        return label == null ? null : a;
    }

    private void reply(boolean v6, byte[] src, byte[] dst, int dport, byte[] dns) throws Exception {
        int ipLen = v6 ? 40 : 20, udpLen = 8 + dns.length, total = ipLen + udpLen;
        byte[] p = new byte[total];
        if (v6) {
            p[0] = 0x60;
            p[4] = (byte) (udpLen >> 8); p[5] = (byte) udpLen;
            p[6] = 17; p[7] = 64;
            System.arraycopy(src, 0, p, 8, 16);
            System.arraycopy(dst, 0, p, 24, 16);
        } else {
            p[0] = 0x45;
            p[2] = (byte) (total >> 8); p[3] = (byte) total;
            p[6] = 0x40;               // don't fragment
            p[8] = 64; p[9] = 17;
            System.arraycopy(src, 0, p, 12, 4);
            System.arraycopy(dst, 0, p, 16, 4);
            int cs = fold(sum(p, 0, 20, 0));
            p[10] = (byte) (cs >> 8); p[11] = (byte) cs;
        }
        p[ipLen] = 0; p[ipLen + 1] = 53;
        p[ipLen + 2] = (byte) (dport >> 8); p[ipLen + 3] = (byte) dport;
        p[ipLen + 4] = (byte) (udpLen >> 8); p[ipLen + 5] = (byte) udpLen;
        System.arraycopy(dns, 0, p, ipLen + 8, dns.length);
        // UDP checksum over the pseudo header (required for IPv6, good manners for IPv4)
        long s = sum(src, 0, src.length, 0);
        s = sum(dst, 0, dst.length, s);
        s += 17 + udpLen;
        s = sum(p, ipLen, udpLen, s);
        int cs = fold(s);
        if (cs == 0) cs = 0xFFFF;
        p[ipLen + 6] = (byte) (cs >> 8); p[ipLen + 7] = (byte) cs;
        FileOutputStream o = out;
        if (o == null || tun == null) return;
        synchronized (this) { o.write(p); }
    }

    private static long sum(byte[] b, int off, int len, long s) {
        int i = off, end = off + len;
        for (; i + 1 < end; i += 2) s += ((b[i] & 0xFF) << 8) | (b[i + 1] & 0xFF);
        if (i < end) s += (b[i] & 0xFF) << 8;
        return s;
    }
    private static int fold(long s) {
        while ((s >> 16) != 0) s = (s & 0xFFFF) + (s >> 16);
        return (int) (~s & 0xFFFF);
    }
}
