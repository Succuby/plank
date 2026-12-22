package quest.bootybay.plank;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.BitmapFactory;
import android.graphics.drawable.ColorDrawable;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.Uri;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import static quest.bootybay.plank.Ui.*;

// Plank's one screen: the big switch, number cards, and the same five tabs as on Windows.
public final class MainActivity extends Activity {
    private static final int REQ_VPN = 7;
    private Engine eng;
    private final Handler h = new Handler(Looper.getMainLooper());
    private int tick;
    private long pendingOnUntil;
    private String privateDns;

    private ToggleView toggle; private TextView stateLbl, stateSub, pauseLink;
    private StatCard cToday, cAll, cQueries, cRate;
    private Pills tabs; private LinearLayout[] pages; private ScrollView scroll;
    private ChartView chart; private Pills chartRange; private Board dashSites, dashDomains;
    private Pills sitesRange; private Table sitesGrid, siteDomGrid; private TextView siteHead, siteHint; private String curSite;
    private List<Stats.KV> siteRows = new ArrayList<>(), siteDomRows = new ArrayList<>();
    private Board lbDomains, lbSites; private Pills lbRange;
    private CheckBox onlyBlocked; private EditText search; private Table logGrid; private List<Stats.Entry> logRows = new ArrayList<>(); private long logVersion = -1, logHoldUntil;
    private ChoiceView[] listChoices; private CheckBox threats, boot; private Pills upstream; private TextView upstreamLbl; private EditText allowBox, blockBox; private TextView updLbl;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        eng = Engine.get(this);
        getWindow().setBackgroundDrawable(new ColorDrawable(BG));
        edgeToEdge();
        setContentView(build());
        if (getIntent() != null && getIntent().getBooleanExtra("turnOn", false)) turnOn();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i != null && i.getBooleanExtra("turnOn", false) && !eng.vpnUp) turnOn();
    }

    @Override protected void onResume() {
        super.onResume();
        privateDns = privateDnsHost();
        refreshAll();
        h.removeCallbacks(ticker);
        h.post(ticker);
    }

    @Override protected void onPause() {
        super.onPause();
        h.removeCallbacks(ticker);
    }

    private final Runnable ticker = new Runnable() {
        @Override public void run() { onTick(); h.postDelayed(this, 1000); }
    };

    @SuppressWarnings("deprecation")
    private void edgeToEdge() {
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        else getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        getWindow().setStatusBarColor(0x00000000);
        getWindow().setNavigationBarColor(0x00000000);
    }

    // -------------------------------------------------------- layout
    private LinearLayout vbox() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private LinearLayout hbox() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    private static LinearLayout.LayoutParams lp(int w, int hgt) { return new LinearLayout.LayoutParams(w, hgt); }
    private static LinearLayout.LayoutParams lpw(float weight) { return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight); }
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private void gap(LinearLayout l, int dpH) { View v = new View(this); l.addView(v, lp(1, dp(dpH))); }
    private LinearLayout.LayoutParams top(int dpTop) { LinearLayout.LayoutParams p = lp(MATCH, WRAP); p.topMargin = dp(dpTop); return p; }

    @SuppressWarnings("deprecation")
    private View build() {
        LinearLayout root = vbox();
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            int l, t, r, bt;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                l = i.left; t = i.top; r = i.right; bt = i.bottom;
            } else { l = ins.getSystemWindowInsetLeft(); t = ins.getSystemWindowInsetTop(); r = ins.getSystemWindowInsetRight(); bt = ins.getSystemWindowInsetBottom(); }
            v.setPadding(l, t, r, bt);
            return Build.VERSION.SDK_INT >= 29 ? WindowInsets.CONSUMED : ins.consumeSystemWindowInsets();
        });

        // header (stays put): logo, name, the big switch and the state
        LinearLayout header = vbox();
        header.setPadding(dp(16), dp(12), dp(16), dp(10));
        LinearLayout row1 = hbox();
        ImageView logo = new ImageView(this);
        logo.setImageBitmap(BitmapFactory.decodeResource(getResources(), R.mipmap.ic_launcher));
        row1.addView(logo, lp(dp(52), dp(52)));
        LinearLayout names = vbox();
        names.setPadding(dp(10), 0, dp(8), 0);
        names.addView(label(this, "Plank", 24, TEXT, true));
        TextView tag = label(this, "Makes the ads walk the plank, for every app on this phone", 12, MUTED, false);
        names.addView(tag);
        row1.addView(names, lpw(1));
        toggle = new ToggleView(this);
        toggle.onToggle = () -> { if (toggle.on) turnOn(); else turnOff(); };
        row1.addView(toggle, lp(dp(108), dp(50)));
        header.addView(row1);
        LinearLayout row2 = hbox();
        row2.setPadding(0, dp(10), 0, 0);
        LinearLayout st = vbox();
        stateLbl = label(this, "Starting…", 19, TEXT, true);
        stateSub = label(this, "", 12.5f, MUTED, false);
        st.addView(stateLbl); st.addView(stateSub);
        row2.addView(st, lpw(1));
        pauseLink = label(this, "Pause 10 min", 13.5f, CYAN, true);
        pauseLink.setPadding(dp(12), dp(10), 0, dp(10));
        pauseLink.setOnClickListener(v -> onPauseLink());
        row2.addView(pauseLink, lp(WRAP, WRAP));
        header.addView(row2);
        stateSub.setOnClickListener(v -> { if (privateDns != null && eng.vpnUp) openPrivateDnsSettings(); });
        root.addView(header, lp(MATCH, WRAP));
        View rule = new View(this); rule.setBackgroundColor(LINE);
        LinearLayout.LayoutParams rp = lp(MATCH, Math.max(1, dp(1))); rp.leftMargin = rp.rightMargin = dp(16);
        root.addView(rule, rp);

        // everything else scrolls
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = vbox();
        body.setPadding(dp(16), dp(12), dp(16), dp(24));
        LinearLayout cr1 = hbox(), cr2 = hbox();
        cToday = new StatCard(this, "Ads sunk today", AMBER);
        cAll = new StatCard(this, "Ads sunk, all time", RED);
        cQueries = new StatCard(this, "Lookups today", CYAN);
        cRate = new StatCard(this, "Share blocked today", TEAL);
        LinearLayout.LayoutParams a = lpw(1); a.rightMargin = dp(5);
        LinearLayout.LayoutParams bb = lpw(1); bb.leftMargin = dp(5);
        cr1.addView(cToday, a); cr1.addView(cAll, bb);
        LinearLayout.LayoutParams a2 = lpw(1); a2.rightMargin = dp(5);
        LinearLayout.LayoutParams b2 = lpw(1); b2.leftMargin = dp(5);
        cr2.addView(cQueries, a2); cr2.addView(cRate, b2);
        body.addView(cr1, lp(MATCH, WRAP));
        body.addView(cr2, top(10));

        HorizontalScrollView tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabs = new Pills(this, new String[] { "Dashboard", "Apps & sites", "Leaderboard", "Live log", "Settings" }, true);
        tabs.onPick = this::showPage;
        tabScroll.addView(tabs);
        body.addView(tabScroll, top(14));

        FrameLayout content = new FrameLayout(this);
        pages = new LinearLayout[5];
        for (int i = 0; i < 5; i++) { pages[i] = vbox(); pages[i].setVisibility(i == 0 ? View.VISIBLE : View.GONE); content.addView(pages[i], new FrameLayout.LayoutParams(MATCH, WRAP)); }
        buildDashboard(pages[0]); buildSites(pages[1]); buildLeaderboard(pages[2]); buildLog(pages[3]); buildSettings(pages[4]);
        body.addView(content, top(10));
        scroll.addView(body, new FrameLayout.LayoutParams(MATCH, WRAP));
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
        return root;
    }

    private void buildDashboard(LinearLayout p) {
        FrameLayout chartBox = new FrameLayout(this);
        chart = new ChartView(this);
        chartBox.addView(chart, new FrameLayout.LayoutParams(MATCH, WRAP));
        chartRange = new Pills(this, new String[] { "24 hours", "7 days", "30 days" }, false);
        chartRange.onPick = i -> refreshChart();
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(WRAP, WRAP);
        cp.leftMargin = dp(16); cp.topMargin = dp(46);
        chartBox.addView(chartRange, cp);
        p.addView(chartBox, lp(MATCH, WRAP));
        dashSites = new Board(this, "Most ads today, by app or site");
        dashSites.onPick = k -> { tabs.select(1); showPage(1); selectSite(k); };
        p.addView(dashSites, top(12));
        dashDomains = new Board(this, "Busiest ad servers today");
        p.addView(dashDomains, top(12));
    }

    private void buildSites(LinearLayout p) {
        sitesRange = new Pills(this, new String[] { "Today", "7 days", "All time" }, false);
        sitesRange.onPick = i -> refreshSites();
        p.addView(sitesRange, lp(WRAP, WRAP));
        TextView info = label(this, "Ads are counted for the app that asked for them. In a browser, Plank counts them for the site you had open. Lookups it can't place are grouped as Background apps.", 12, MUTED, false);
        p.addView(info, top(8));
        sitesGrid = new Table(this, new String[] { "App or site", "Ads sunk", "Top ad servers" }, new float[] { 36, 18, 46 }, new boolean[] { false, true, false });
        sitesGrid.empty = "Nothing stopped yet.";
        sitesGrid.onPick = i -> { if (i < siteRows.size()) { curSite = siteRows.get(i).k; refreshSiteDetail(); } };
        p.addView(sitesGrid, top(10));
        siteHead = label(this, "Tap an app or site to see what was stopped there.", 15, TEXT, true);
        p.addView(siteHead, top(16));
        siteDomGrid = new Table(this, new String[] { "Ad server stopped here", "Times" }, new float[] { 74, 26 }, new boolean[] { false, true });
        siteDomGrid.empty = "Pick one above.";
        siteDomGrid.onPick = i -> { if (i < siteDomRows.size()) allowDomain(siteDomRows.get(i).k); };
        p.addView(siteDomGrid, top(8));
        siteHint = label(this, "Tap an ad server to allow it, if an app or site broke because of it.", 12, MUTED, false);
        p.addView(siteHint, top(8));
    }

    private void buildLeaderboard(LinearLayout p) {
        lbRange = new Pills(this, new String[] { "Today", "7 days", "All time" }, false);
        lbRange.selected = 2;
        lbRange.onPick = i -> refreshBoards();
        p.addView(lbRange, lp(WRAP, WRAP));
        lbDomains = new Board(this, "Most wanted: ad servers stopped most often");
        p.addView(lbDomains, top(10));
        lbSites = new Board(this, "Worst offenders: apps and sites with the most ads");
        lbSites.onPick = k -> { tabs.select(1); showPage(1); selectSite(k); };
        p.addView(lbSites, top(12));
    }

    private void buildLog(LinearLayout p) {
        onlyBlocked = check(this, "Only stopped ads", false);
        onlyBlocked.setOnCheckedChangeListener((v, c) -> { logVersion = -1; refreshLog(); });
        p.addView(onlyBlocked, lp(WRAP, WRAP));
        search = edit(this, "Search domains", false);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) { logVersion = -1; refreshLog(); }
        });
        p.addView(search, top(6));
        logGrid = new Table(this, new String[] { "Time", "Domain", "Result", "App / site" }, new float[] { 17, 43, 17, 23 }, new boolean[] { false, false, false, false });
        logGrid.empty = "No lookups yet. Turn the shields on and use your phone.";
        logGrid.colorer = (r, c) -> c == 2 && r < logRows.size() ? (logRows.get(r).verdict != 0 ? AMBER : MUTED) : 0;
        logGrid.onPick = i -> { if (i < logRows.size()) logAction(logRows.get(i)); };
        p.addView(logGrid, top(10));
        p.addView(label(this, "Shows the latest 150. Tap a row to allow or block that domain, if an app or site stopped working.", 12, MUTED, false), top(8));
    }

    private void buildSettings(LinearLayout p) {
        p.addView(label(this, "How fierce be yer guard?", 16, TEXT, true));
        p.addView(label(this, "Pick yer crew. The First Mate sinks the ads and keeps every app sailing.", 12.5f, MUTED, false), top(4));
        listChoices = new ChoiceView[Lists.IDS.length];
        for (int i = 0; i < Lists.IDS.length; i++) {
            final int ii = i;
            ChoiceView c = new ChoiceView(this, Lists.NAMES[i], Lists.INFO[i], Lists.IDS[i].equals("pro"));
            c.picked = eng.st.list.equals(Lists.IDS[i]);
            c.onPick = () -> pickList(ii);
            listChoices[i] = c;
            p.addView(c, top(i == 0 ? 12 : 8));
        }
        threats = check(this, "Scam Guard: also fire on malware, phishing and scam ships", eng.st.threats);
        threats.setOnCheckedChangeListener((v, c) -> { eng.st.threats = c; eng.saveSettings(); eng.reloadList(false); });
        p.addView(threats, top(10));
        updLbl = label(this, "", 12, MUTED, false);
        p.addView(updLbl, top(6));
        TextView upd = button(this, "Update lists now", false);
        upd.setOnClickListener(v -> eng.reloadList(true));
        p.addView(upd, top(10));

        p.addView(label(this, "Your own lists", 16, TEXT, true), top(28));
        p.addView(label(this, "Always allow (one domain per line, covers its subdomains)", 12.5f, MUTED, false), top(8));
        allowBox = edit(this, "example.com", true);
        allowBox.setText(String.join("\n", eng.st.allow));
        p.addView(allowBox, top(6));
        p.addView(label(this, "Always block", 12.5f, MUTED, false), top(12));
        blockBox = edit(this, "ads.example.com", true);
        blockBox.setText(String.join("\n", eng.st.block));
        p.addView(blockBox, top(6));
        TextView save = button(this, "Save my lists", true);
        save.setOnClickListener(v -> {
            eng.st.allow = quest.bootybay.plank.Settings.lines(allowBox.getText().toString());
            eng.st.block = quest.bootybay.plank.Settings.lines(blockBox.getText().toString());
            applyUserLists();
            Toast.makeText(this, "Saved. Changes work right away.", Toast.LENGTH_SHORT).show();
        });
        p.addView(save, top(10));

        p.addView(label(this, "Connection", 16, TEXT, true), top(28));
        p.addView(label(this, "Everything that is not an ad is looked up through encrypted DNS (DNS over HTTPS) at:", 12.5f, MUTED, false), top(8));
        upstream = new Pills(this, Upstreams.SHORT, false);
        upstream.selected = Upstreams.index(eng.st.upstream);
        upstream.onPick = i -> { eng.st.upstream = Upstreams.IDS[i]; eng.clearCache(); eng.saveSettings(); upstreamLbl.setText(Upstreams.NAMES[i]); };
        p.addView(upstream, top(8));
        upstreamLbl = label(this, Upstreams.NAMES[upstream.selected], 12, MUTED, false);
        p.addView(upstreamLbl, top(6));
        boot = check(this, "Raise the shields when the phone starts", eng.st.boot);
        boot.setOnCheckedChangeListener((v, c) -> { eng.st.boot = c; eng.saveSettings(); });
        p.addView(boot, top(12));
        p.addView(label(this, "For the strongest guard, open Android's VPN settings, tap the gear next to Plank and turn on Always-on VPN. Android then keeps the shields up after restarts and updates.", 12, MUTED, false), top(4));
        TextView vpnSet = button(this, "Open Android VPN settings", false);
        vpnSet.setOnClickListener(v -> open(new Intent(Settings.ACTION_VPN_SETTINGS)));
        p.addView(vpnSet, top(10));
        p.addView(label(this, "Private DNS in Android settings must be Automatic or Off, or ads slip past Plank. Plank tells you at the top if it is set to a hostname.", 12, MUTED, false), top(12));

        p.addView(label(this, "Housekeeping", 16, TEXT, true), top(28));
        LinearLayout hk = hbox();
        TextView reset = button(this, "Reset statistics", false);
        reset.setOnClickListener(v -> new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Reset statistics")
                .setMessage("Clear the history, apps and sites, and the leaderboard? This cannot be undone.")
                .setPositiveButton("Clear", (d, w) -> { eng.stats.reset(); logVersion = -1; refreshAll(); })
                .setNegativeButton("Keep", null).show());
        hk.addView(reset, lp(WRAP, WRAP));
        View sp = new View(this); hk.addView(sp, lp(dp(10), 1));
        TextView src = button(this, "Source code", false);
        src.setOnClickListener(v -> open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Succuby/plank"))));
        hk.addView(src, lp(WRAP, WRAP));
        p.addView(hk, top(10));
        p.addView(label(this, "Plank for Android " + Engine.VERSION + " · MIT License · github.com/Succuby/plank\n"
                + "Blocklists: HaGeZi DNS Blocklists (github.com/hagezi/dns-blocklists, GPL-3.0), downloaded at runtime.\n"
                + "Plank uses Android's VPN switch only to see DNS lookups. Your other traffic never goes through it, and nothing leaves this phone except the lookups themselves.", 11.5f, MUTED, false), top(18));
    }

    private void open(Intent i) {
        try { startActivity(i); } catch (ActivityNotFoundException e) { Toast.makeText(this, "This phone has no screen for that.", Toast.LENGTH_SHORT).show(); }
    }

    // -------------------------------------------------------- shields
    private void turnOn() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, 3);
        Intent prep;
        try { prep = VpnService.prepare(this); } catch (Exception e) { prep = null; }
        if (prep != null) {
            try { startActivityForResult(prep, REQ_VPN); }
            catch (Exception e) { toggle.set(false, true); Toast.makeText(this, "Android would not let Plank set up its filter.", Toast.LENGTH_LONG).show(); }
        } else startShields();
        toggle.set(true, true);
        pendingOnUntil = System.currentTimeMillis() + 8000;
        updateState();
    }

    private void startShields() {
        pendingOnUntil = System.currentTimeMillis() + 8000;
        try { startForegroundService(new Intent(this, PlankVpn.class).setAction(PlankVpn.START)); }
        catch (Exception e) { pendingOnUntil = 0; Toast.makeText(this, "Could not raise the shields: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
    }

    private void turnOff() {
        pendingOnUntil = 0;
        eng.st.enabled = false; eng.saveSettings();
        if (eng.vpnUp) try { startService(new Intent(this, PlankVpn.class).setAction(PlankVpn.STOP)); } catch (Exception ignored) { }
        updateState();
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_VPN) return;
        if (res == RESULT_OK) startShields();
        else {
            pendingOnUntil = 0;
            toggle.set(false, true);
            Toast.makeText(this, "Plank needs Android's VPN permission to sink ads. Only DNS lookups go through it.", Toast.LENGTH_LONG).show();
            updateState();
        }
    }

    private void onPauseLink() {
        if (!eng.vpnUp) return;
        boolean paused = eng.pauseUntil > System.currentTimeMillis();
        try { startService(new Intent(this, PlankVpn.class).setAction(paused ? PlankVpn.RESUME : PlankVpn.PAUSE)); } catch (Exception ignored) { }
        h.postDelayed(this::updateState, 150);
    }

    private void pickList(int i) {
        for (int k = 0; k < listChoices.length; k++) { listChoices[k].picked = k == i; listChoices[k].invalidate(); }
        if (eng.st.list.equals(Lists.IDS[i])) return;
        eng.st.list = Lists.IDS[i]; eng.saveSettings(); eng.reloadList(false);
        updateState();
    }

    private void applyUserLists() {
        eng.applyUserLists();
        allowBox.setText(String.join("\n", eng.st.allow));
        blockBox.setText(String.join("\n", eng.st.block));
        logVersion = -1;
    }

    private void allowDomain(String d) {
        if (d == null || d.isEmpty()) return;
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Allow domain")
                .setMessage("Always allow " + d + " and everything under it?\n\nDo this when an app or site broke because Plank stopped this domain.")
                .setPositiveButton("Allow", (x, w) -> { eng.st.block.remove(d); if (!eng.st.allow.contains(d)) eng.st.allow.add(d); applyUserLists(); })
                .setNegativeButton("Cancel", null).show();
    }

    private void blockDomain(String d) {
        if (d == null || d.isEmpty()) return;
        eng.st.allow.remove(d); if (!eng.st.block.contains(d)) eng.st.block.add(d);
        applyUserLists();
    }

    private void logAction(Stats.Entry e) {
        logHoldUntil = System.currentTimeMillis() + 15000;
        String res = e.verdict == 1 ? "Sunk" : e.verdict == 2 ? "Sunk (your list)" : "Let through";
        String msg = "Kind: " + Dns.typeName(e.type) + "\nResult: " + res + (e.who != null ? "\nApp / site: " + e.who : "")
                + "\nTime: " + new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date(e.time));
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(e.domain).setMessage(msg);
        if (e.verdict != 0) b.setPositiveButton("Allow", (x, w) -> allowDomain(e.domain));
        else b.setPositiveButton("Block", (x, w) -> { blockDomain(e.domain); Toast.makeText(this, e.domain + " will be sunk from now on.", Toast.LENGTH_SHORT).show(); });
        b.setNegativeButton("Close", null);
        b.setOnDismissListener(x -> { logHoldUntil = 0; logVersion = -1; });
        b.show();
    }

    private String privateDnsHost() {
        if (Build.VERSION.SDK_INT < 28) return null;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            for (Network n : cm.getAllNetworks()) {
                LinkProperties p = cm.getLinkProperties(n);
                if (p != null && p.getPrivateDnsServerName() != null) return p.getPrivateDnsServerName();
            }
        } catch (Exception ignored) { }
        return null;
    }

    private void openPrivateDnsSettings() {
        try { startActivity(new Intent("android.settings.WIRELESS_SETTINGS")); }
        catch (Exception e) { open(new Intent(Settings.ACTION_SETTINGS)); }
    }

    // -------------------------------------------------------- refresh
    private void onTick() {
        tick++;
        if (tick % 10 == 0) privateDns = privateDnsHost();
        updateState();
        updateCards();
        int page = tabs.selected;
        if (page == 3) refreshLog();
        else if (tick % 5 == 0) { if (page == 0) refreshDashboard(); else if (page == 1) refreshSites(); else if (page == 2) refreshBoards(); }
    }

    private void updateState() {
        long now = System.currentTimeMillis();
        boolean up = eng.vpnUp, paused = up && eng.pauseUntil > now, pending = !up && pendingOnUntil > now;
        String s, sub; int col;
        if (pending) { s = "Raising the shields…"; sub = "Pointing Android at Plank"; col = CYAN; }
        else if (paused) {
            long left = eng.pauseUntil - now;
            s = "Paused"; sub = "Shields back up in " + (left >= 60000 ? ((left + 59999) / 60000) + " min" : (left / 1000) + " s"); col = AMBER;
        } else if (up) { s = "Shields up"; sub = "Ads are walking the plank on this whole phone"; col = CYAN; }
        else { s = "Shields down"; sub = "Ads get through. Flip the switch to stop them."; col = MUTED; }
        if (up && privateDns != null) { sub = "Private DNS is set to " + privateDns + ", so ads slip past. Tap to set it to Automatic."; col = AMBER; }
        if (!s.contentEquals(stateLbl.getText())) stateLbl.setText(s);
        stateLbl.setTextColor(col);
        if (!sub.contentEquals(stateSub.getText())) stateSub.setText(sub);
        pauseLink.setText(paused ? "Resume now" : "Pause 10 min");
        pauseLink.setVisibility(up ? View.VISIBLE : View.GONE);
        boolean want = up || pending;
        if (toggle.on != want) toggle.set(want, true);
        String upd = eng.list.status + (eng.st.lastUpdate.length() > 0 ? "  ·  updated " + eng.st.lastUpdate : "") + "  ·  " + Lists.name(eng.st.list) + (eng.st.threats ? " + Scam Guard" : "");
        if (!upd.contentEquals(updLbl.getText())) updLbl.setText(upd);
    }

    private void updateCards() {
        long q = eng.stats.day(0, 0), b = eng.stats.day(1, 0), yb = eng.stats.day(1, 1);
        cToday.set(n(b), yb > 0 ? "Yesterday: " + n(yb) : "Since midnight");
        long allB; String since;
        synchronized (eng.stats.lock) { allB = eng.stats.totalBlocked; since = eng.stats.since; }
        cAll.set(n(allB), "Since " + since);
        cQueries.set(n(q), "Every name any app looked up");
        cRate.set(q > 0 ? String.format(Locale.getDefault(), "%.1f %%", 100.0 * b / q) : "0 %", "of today's lookups were ads or trackers");
    }

    private void refreshAll() { updateCards(); refreshDashboard(); refreshSites(); refreshBoards(); logVersion = -1; refreshLog(); updateState(); }

    private void showPage(int i) {
        for (int k = 0; k < pages.length; k++) pages[k].setVisibility(k == i ? View.VISIBLE : View.GONE);
        if (i == 0) refreshDashboard(); else if (i == 1) refreshSites(); else if (i == 2) refreshBoards(); else if (i == 3) { logVersion = -1; refreshLog(); }
    }

    private void refreshDashboard() {
        refreshChart();
        dashSites.setData(eng.stats.top(true, 0, 8));
        dashDomains.setData(eng.stats.top(false, 0, 8));
    }

    private void refreshChart() {
        Calendar now = Calendar.getInstance();
        if (chartRange.selected == 0) {
            String[] l = new String[24]; long[] t = new long[24], b = new long[24];
            Calendar c = (Calendar) now.clone();
            c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
            c.add(Calendar.HOUR_OF_DAY, -23);
            for (int i = 0; i < 24; i++) {
                long[] v = eng.stats.hour(c.getTimeInMillis());
                l[i] = String.format(Locale.US, "%02d:00", c.get(Calendar.HOUR_OF_DAY)); t[i] = v[0]; b[i] = v[1];
                c.add(Calendar.HOUR_OF_DAY, 1);
            }
            chart.setData(l, t, b, "History, last 24 hours");
        } else {
            int n = chartRange.selected == 1 ? 7 : 30;
            String[] l = new String[n]; long[] t = new long[n], b = new long[n];
            SimpleDateFormat f = new SimpleDateFormat(n == 7 ? "EEE d" : "d MMM", Locale.getDefault());
            for (int i = 0; i < n; i++) {
                int ago = n - 1 - i;
                l[i] = f.format(new Date(Stats.daysAgo(ago)));
                t[i] = eng.stats.day(0, ago); b[i] = eng.stats.day(1, ago);
            }
            chart.setData(l, t, b, "History, last " + n + " days");
        }
    }

    private void refreshSites() {
        siteRows = eng.stats.top(true, sitesRange.selected, 100);
        List<String[]> rows = new ArrayList<>();
        int sel = -1;
        for (int i = 0; i < siteRows.size(); i++) {
            Stats.KV kv = siteRows.get(i);
            StringBuilder doms = new StringBuilder();
            for (Stats.KV d : eng.stats.siteTop(kv.k, 3)) { if (doms.length() > 0) doms.append(", "); doms.append(d.k); }
            rows.add(new String[] { kv.k, n(kv.v), doms.toString() });
            if (kv.k.equals(curSite)) sel = i;
        }
        sitesGrid.setRows(rows);
        sitesGrid.selected = sel;
        refreshSiteDetail();
    }

    private void selectSite(String site) {
        boolean found = false;
        for (Stats.KV kv : eng.stats.top(true, sitesRange.selected, 100)) if (kv.k.equals(site)) found = true;
        if (!found && sitesRange.selected != 2) sitesRange.select(2);
        curSite = site;
        refreshSites();
        scroll.post(() -> scroll.smoothScrollTo(0, Math.max(0, pages[1].getTop() + siteHead.getTop() - dp(120))));
    }

    private void refreshSiteDetail() {
        if (curSite == null) { siteDomRows = new ArrayList<>(); siteDomGrid.setRows(new ArrayList<>()); return; }
        String last = eng.stats.lastSeen(curSite);
        siteHead.setText(curSite + (last.length() > 0 && !curSite.equals(Stats.BACKGROUND) ? "   ·   last seen " + last : ""));
        siteDomRows = eng.stats.siteTop(curSite, 200);
        List<String[]> rows = new ArrayList<>();
        for (Stats.KV kv : siteDomRows) rows.add(new String[] { kv.k, n(kv.v) });
        siteDomGrid.setRows(rows);
    }

    private void refreshBoards() {
        lbDomains.setData(eng.stats.top(false, lbRange.selected, 20));
        List<Stats.KV> s = new ArrayList<>();
        for (Stats.KV kv : eng.stats.top(true, lbRange.selected, 21)) if (!kv.k.equals(Stats.BACKGROUND) && s.size() < 20) s.add(kv);
        lbSites.setData(s);
    }

    private void refreshLog() {
        if (logHoldUntil > System.currentTimeMillis() && logVersion >= 0) return;
        long v; synchronized (eng.stats.lock) { v = eng.stats.version; }
        if (v == logVersion) return;
        logVersion = v;
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<Stats.Entry> rows = new ArrayList<>();
        for (Stats.Entry e : eng.stats.recent(3000)) {
            if (onlyBlocked.isChecked() && e.verdict == 0) continue;
            if (q.length() > 0 && !e.domain.contains(q)) continue;
            rows.add(e);
            if (rows.size() >= 150) break;
        }
        logRows = rows;
        SimpleDateFormat f = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
        List<String[]> out = new ArrayList<>();
        for (Stats.Entry e : rows)
            out.add(new String[] { f.format(new Date(e.time)), e.domain, e.verdict == 1 ? "Sunk" : e.verdict == 2 ? "Sunk (yours)" : "Let through", e.who == null ? "" : e.who });
        logGrid.selected = -1;
        logGrid.setRows(out);
    }
}
