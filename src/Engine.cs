// Plank engine: a tiny DNS server on 127.0.0.1:53 / [::1]:53.
// Ad and tracker names from the HaGeZi DNS blocklists get 0.0.0.0 back; everything else is
// forwarded over DNS-over-HTTPS to the chosen resolver (by IP, so it never loops through itself).
// Written for the C# 5 compiler that ships with Windows (.NET Framework 4.x).
using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Http;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using System.Web.Script.Serialization;
using Microsoft.Win32;

namespace Plank
{
    static class Paths
    {
        public static string Dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Plank");
        public static string F(string name) { Directory.CreateDirectory(Dir); return Path.Combine(Dir, name); }
        public static T Load<T>(string name) where T : class, new()
        {
            try { string p = F(name); if (File.Exists(p)) { var js = new JavaScriptSerializer(); js.MaxJsonLength = int.MaxValue; return js.Deserialize<T>(File.ReadAllText(p)) ?? new T(); } }
            catch { }
            return new T();
        }
        public static void Save(string name, object o)
        {
            var js = new JavaScriptSerializer(); js.MaxJsonLength = int.MaxValue;
            string p = F(name), tmp = p + ".tmp";
            File.WriteAllText(tmp, js.Serialize(o));
            if (File.Exists(p)) File.Replace(tmp, p, null); else File.Move(tmp, p);
        }
    }

    public class Settings
    {
        public bool Enabled = true;
        public string List = "pro";          // light | multi | pro | pro.plus | ultimate
        public bool Threats = false;         // add HaGeZi TIF medium (malware, phishing, scams)
        public string Upstream = "cloudflare";
        public bool Autostart = true;
        public List<string> Allow = new List<string>();
        public List<string> Block = new List<string>();
        public string LastUpdate = "";
        public bool TrayHintShown = false;
    }

    public static class Lists
    {
        public static readonly string[] Ids = { "light", "multi", "pro", "pro.plus", "ultimate" };
        public static readonly string[] Names = { "Cabin Boy", "Deckhand", "First Mate", "Quartermaster", "Dread Captain" };
        public static readonly string[] Info = {
            "Tosses the worst ads overboard. Never rocks the boat.",
            "Swabs the deck of ads and trackers. Every site stays afloat.",
            "Sinks ads, trackers, snoopers and scams. Hardly a site springs a leak.",
            "Runs a tight ship. Now and then a site needs a pardon (Allow).",
            "No mercy, no quarter. Expect to pardon a few things." };
        public static string Name(string id) { int i = Array.IndexOf(Ids, id); return i < 0 ? id : Names[i]; }
    }

    public static class Upstreams
    {
        public static readonly string[] Ids = { "cloudflare", "adguard", "google" };
        public static readonly string[] Names = { "Cloudflare (1.1.1.1)", "AdGuard, unfiltered (94.140.14.140)", "Google (8.8.8.8)" };
        static readonly string[] Urls = { "https://1.1.1.1/dns-query", "https://94.140.14.140/dns-query", "https://8.8.8.8/dns-query" };
        static readonly string[] Plain = { "1.1.1.1", "94.140.14.140", "8.8.8.8" };
        public static string[] Order(string first)
        {
            int i = Math.Max(0, Array.IndexOf(Ids, first));
            return new[] { Urls[i], Urls[(i + 1) % 3], Urls[(i + 2) % 3] };
        }
        public static string PlainFor(string first) { return Plain[Math.Max(0, Array.IndexOf(Ids, first))]; }
    }

    // ---------------------------------------------------------------- blocklist
    public class Blocklist
    {
        HashSet<string> set = new HashSet<string>();
        HashSet<string> allow = new HashSet<string>(), mine = new HashSet<string>();
        public int Count { get { return set.Count; } }
        public string Status = "Loading blocklist…";

        public void SetUser(IEnumerable<string> allowList, IEnumerable<string> blockList)
        {
            allow = new HashSet<string>(allowList.Select(Clean).Where(s => s.Length > 0));
            mine = new HashSet<string>(blockList.Select(Clean).Where(s => s.Length > 0));
        }
        public static string Clean(string s)
        {
            s = (s ?? "").Trim().ToLowerInvariant();
            if (s.StartsWith("*.")) s = s.Substring(2);
            if (s.StartsWith("http://") || s.StartsWith("https://")) { try { s = new Uri(s).Host; } catch { } }
            return s.Trim('.', '/', ' ');
        }

        // 1 = blocked by list, 2 = blocked by you, 0 = allowed (an Allow on a parent domain wins)
        public int Check(string name)
        {
            var a = allow; var m = mine; var s = set;
            string d = name;
            int verdict = 0;
            while (true)
            {
                if (a.Contains(d)) return 0;
                if (verdict == 0) { if (m.Contains(d)) verdict = 2; else if (s.Contains(d)) verdict = 1; }
                int dot = d.IndexOf('.');
                if (dot < 0) break;
                d = d.Substring(dot + 1);
            }
            return verdict;
        }

        static string Url(string id, int mirror)
        {
            return mirror == 0 ? "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/wildcard/" + id + "-onlydomains.txt"
                               : "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/" + id + "-onlydomains.txt";
        }

        // Loads the cached files, downloading the ones that are missing or (force) all of them.
        public async Task<bool> Load(Settings s, bool force)
        {
            var ids = new List<string> { s.List };
            if (s.Threats) ids.Add("tif.medium");
            var next = new HashSet<string>();
            bool downloaded = false, ok = true;
            foreach (var id in ids)
            {
                string file = Paths.F("list-" + id + ".txt");
                bool stale = !File.Exists(file) || (DateTime.Now - File.GetLastWriteTime(file)).TotalHours > 24;
                if (force || stale)
                {
                    Status = "Downloading the " + (id == "tif.medium" ? "Scam Guard" : Lists.Name(id)) + " list…";
                    string text = null;
                    for (int m = 0; m < 2 && text == null; m++)
                    {
                        try
                        {
                            using (var http = new HttpClient()) { http.Timeout = TimeSpan.FromSeconds(90); text = await http.GetStringAsync(Url(id, m)); }
                            if (!text.Contains("hagezi")) text = null;
                        }
                        catch { text = null; }
                    }
                    if (text != null) { File.WriteAllText(file, text); downloaded = true; }
                    else if (!File.Exists(file)) { ok = false; continue; }
                }
                foreach (var line in File.ReadLines(file))
                {
                    if (line.Length == 0 || line[0] == '#') continue;
                    string d = line.Trim().ToLowerInvariant();
                    if (d.Length > 0) next.Add(d);
                }
            }
            if (next.Count > 0 || set.Count == 0) set = next;
            if (downloaded) s.LastUpdate = DateTime.Now.ToString("yyyy-MM-dd HH:mm");
            Status = ok ? Count.ToString("N0") + " ad and tracker domains on the list"
                        : (Count > 0 ? "Could not refresh the list, using the saved copy" : "Could not download the blocklist. Check the internet and press Update.");
            return ok;
        }
    }

    // ---------------------------------------------------------------- DNS wire helpers
    static class Dns
    {
        public static bool ParseQuestion(byte[] m, int len, out string name, out int qtype, out int qend)
        {
            name = null; qtype = 0; qend = 0;
            if (len < 17) return false;
            if (((m[4] << 8) | m[5]) < 1) return false;
            var sb = new StringBuilder();
            int p = 12;
            while (true)
            {
                if (p >= len) return false;
                int l = m[p];
                if (l == 0) { p++; break; }
                if ((l & 0xC0) != 0 || l > 63 || p + 1 + l > len) return false;
                if (sb.Length > 0) sb.Append('.');
                for (int i = 0; i < l; i++) { char c = (char)m[p + 1 + i]; sb.Append(c >= 'A' && c <= 'Z' ? (char)(c + 32) : c); }
                p += 1 + l;
            }
            if (p + 4 > len) return false;
            qtype = (m[p] << 8) | m[p + 1];
            qend = p + 4;
            name = sb.ToString();
            return true;
        }

        // Max UDP answer size the client accepts (EDNS OPT in the additional section, else 512).
        public static int UdpSize(byte[] m, int len, int qend)
        {
            int ar = (m[10] << 8) | m[11];
            if (ar > 0 && qend + 11 <= len && m[qend] == 0 && m[qend + 1] == 0 && m[qend + 2] == 41)
                return Math.Max(512, (m[qend + 3] << 8) | m[qend + 4]);
            return 512;
        }

        static byte[] Head(byte[] q, int qend, int rcode, int ancount)
        {
            var r = new byte[qend];
            Buffer.BlockCopy(q, 0, r, 0, qend);
            r[2] = (byte)(0x80 | (q[2] & 0x79));        // QR, keep opcode + RD
            r[3] = (byte)(0x80 | rcode);                  // RA
            r[4] = 0; r[5] = 1; r[6] = 0; r[7] = (byte)ancount;
            r[8] = r[9] = r[10] = r[11] = 0;
            return r;
        }

        public static byte[] Blocked(byte[] q, int qend, int qtype)
        {
            int rdlen = qtype == 1 ? 4 : qtype == 28 ? 16 : 0;
            var h = Head(q, qend, 0, rdlen > 0 ? 1 : 0);
            if (rdlen == 0) return h;
            var r = new byte[h.Length + 12 + rdlen];
            Buffer.BlockCopy(h, 0, r, 0, h.Length);
            int p = h.Length;
            r[p++] = 0xC0; r[p++] = 12;                     // name -> question
            r[p++] = 0; r[p++] = (byte)qtype; r[p++] = 0; r[p++] = 1;
            r[p++] = 0; r[p++] = 0; r[p++] = 0; r[p++] = 10; // TTL 10 s, so switching off is quick
            r[p++] = 0; r[p++] = (byte)rdlen;               // 0.0.0.0 / ::
            return r;
        }
        public static byte[] Rcode(byte[] q, int qend, int rcode) { return Head(q, qend, rcode, 0); }

        public static byte[] Truncated(byte[] resp, int qend)
        {
            var r = new byte[Math.Min(qend, resp.Length)];
            Buffer.BlockCopy(resp, 0, r, 0, r.Length);
            r[2] |= 0x02;                                   // TC: ask the client to retry over TCP
            r[6] = r[7] = r[8] = r[9] = r[10] = r[11] = 0;
            return r;
        }

        static int SkipName(byte[] m, int p)
        {
            while (p < m.Length)
            {
                int l = m[p];
                if (l == 0) return p + 1;
                if ((l & 0xC0) == 0xC0) return p + 2;
                p += 1 + l;
            }
            return -1;
        }

        // Offsets of every TTL field (OPT records excluded) and the smallest TTL.
        public static bool Ttls(byte[] m, out List<int> offsets, out uint minTtl)
        {
            offsets = new List<int>(); minTtl = 3600;
            try
            {
                int qd = (m[4] << 8) | m[5], rr = ((m[6] << 8) | m[7]) + ((m[8] << 8) | m[9]) + ((m[10] << 8) | m[11]);
                int p = 12;
                for (int i = 0; i < qd; i++) { p = SkipName(m, p); if (p < 0) return false; p += 4; }
                for (int i = 0; i < rr; i++)
                {
                    p = SkipName(m, p); if (p < 0 || p + 10 > m.Length) return false;
                    int type = (m[p] << 8) | m[p + 1];
                    if (type != 41)
                    {
                        offsets.Add(p + 4);
                        uint t = ((uint)m[p + 4] << 24) | ((uint)m[p + 5] << 16) | ((uint)m[p + 6] << 8) | m[p + 7];
                        if (t < minTtl) minTtl = t;
                    }
                    p += 10 + ((m[p + 8] << 8) | m[p + 9]);
                }
                return p <= m.Length;
            }
            catch { return false; }
        }
    }

    // ---------------------------------------------------------------- stats
    public class LogEntry { public DateTime Time; public string Domain; public int Type; public int Verdict; public string Site; }

    public class StatsData
    {
        public long TotalQueries, TotalBlocked;
        public string Since = DateTime.Now.ToString("yyyy-MM-dd");
        public Dictionary<string, long[]> Hours = new Dictionary<string, long[]>();                                   // yyyyMMddHH -> [queries, blocked]
        public Dictionary<string, Dictionary<string, long>> DayDomains = new Dictionary<string, Dictionary<string, long>>();
        public Dictionary<string, Dictionary<string, long>> DaySites = new Dictionary<string, Dictionary<string, long>>();
        public Dictionary<string, long> AllDomains = new Dictionary<string, long>();
        public Dictionary<string, long> AllSites = new Dictionary<string, long>();
        public Dictionary<string, Dictionary<string, long>> SiteDomains = new Dictionary<string, Dictionary<string, long>>();
        public Dictionary<string, string> SiteLastSeen = new Dictionary<string, string>();
    }

    public class Stats
    {
        public const string Background = "Background apps";
        public readonly object Lock = new object();
        public StatsData D;
        public readonly LogEntry[] Ring = new LogEntry[3000];
        public int RingPos;           // next write slot
        public long Version;          // bumps on every query

        // site guess: the page you open is looked up first, then its ads within seconds
        string curSite; DateTime curStart, curActive;
        readonly Dictionary<string, DateTime> seen = new Dictionary<string, DateTime>();
        static readonly HashSet<string> Infra = new HashSet<string> {
            "gstatic.com","googleapis.com","googleusercontent.com","gvt1.com","gvt2.com","ggpht.com","ytimg.com","google.com","pki.goog",
            "cloudflare.com","cloudflare-dns.com","cloudfront.net","akamaihd.net","akamaized.net","akamaiedge.net","akamai.net","edgekey.net",
            "edgesuite.net","fastly.net","fastly.com","jsdelivr.net","unpkg.com","msedge.net","azureedge.net","azurefd.net","trafficmanager.net",
            "windows.com","windows.net","microsoft.com","live.com","office.com","office.net","msn.com","bing.com","bing.net","skype.com",
            "windowsupdate.com","msftconnecttest.com","msftncsi.com","digicert.com","lencr.org","sectigo.com","usertrust.com","globalsign.com",
            "mozilla.net","mozilla.com","mozilla.org","firefox.com","apple.com","icloud.com","fbcdn.net","twimg.com","steamcontent.com",
            "steamserver.net","tailscale.com","ts.net","nvidia.com","amazonaws.com","github.io","githubusercontent.com","hagezi.com","arpa","local","lan","home" };

        public Stats() { D = Paths.Load<StatsData>("stats.json"); }

        public static string SiteOf(string host)
        {
            var parts = host.Split('.');
            if (parts.Length <= 2) return host;
            string sld = parts[parts.Length - 2], tld = parts[parts.Length - 1];
            bool cc2 = tld.Length == 2 && (sld == "co" || sld == "com" || sld == "net" || sld == "org" || sld == "gov" || sld == "edu" || sld == "ac" || sld == "or" || sld == "ne" || sld == "go" || sld == "gv");
            int take = cc2 ? 3 : 2;
            return string.Join(".", parts, parts.Length - take, take);
        }

        static void Bump(Dictionary<string, long> d, string k) { long v; d.TryGetValue(k, out v); d[k] = v + 1; }
        static Dictionary<string, long> Sub(Dictionary<string, Dictionary<string, long>> d, string k)
        {
            Dictionary<string, long> x; if (!d.TryGetValue(k, out x)) { x = new Dictionary<string, long>(); d[k] = x; } return x;
        }

        public void Record(string name, int qtype, int verdict)
        {
            var now = DateTime.Now;
            lock (Lock)
            {
                string site = null;
                bool lookup = qtype == 1 || qtype == 28 || qtype == 65;
                if (verdict == 0 && lookup && name.IndexOf('.') > 0)
                {
                    string s = SiteOf(name);
                    string tld = s.Substring(s.LastIndexOf('.') + 1);
                    if (!Infra.Contains(s) && !Infra.Contains(tld))
                    {
                        DateTime last;
                        bool fresh = !seen.TryGetValue(s, out last) || (now - last).TotalSeconds > 120;
                        if (s == curSite) curActive = now;
                        else if (fresh && (curSite == null || (now - curStart).TotalSeconds > 4)) { curSite = s; curStart = curActive = now; D.SiteLastSeen[s] = now.ToString("yyyy-MM-dd HH:mm"); }
                        seen[s] = now;
                        if (seen.Count > 5000) seen.Clear();
                    }
                }
                if (verdict != 0)
                {
                    site = (curSite != null && (now - curActive).TotalSeconds < 10) ? curSite : Background;
                    string day = now.ToString("yyyyMMdd");
                    D.TotalBlocked++;
                    Bump(Sub(D.DayDomains, day), name);
                    Bump(Sub(D.DaySites, day), site);
                    Bump(D.AllDomains, name);
                    Bump(D.AllSites, site);
                    var sd = Sub(D.SiteDomains, site);
                    if (sd.Count < 300 || sd.ContainsKey(name)) Bump(sd, name);
                    if (site != Background) D.SiteLastSeen[site] = now.ToString("yyyy-MM-dd HH:mm");
                }
                D.TotalQueries++;
                string hour = now.ToString("yyyyMMddHH");
                long[] h; if (!D.Hours.TryGetValue(hour, out h)) { h = new long[2]; D.Hours[hour] = h; }
                h[0]++; if (verdict != 0) h[1]++;
                Ring[RingPos] = new LogEntry { Time = now, Domain = name, Type = qtype, Verdict = verdict, Site = site };
                RingPos = (RingPos + 1) % Ring.Length;
                Version++;
            }
        }

        public List<LogEntry> Recent(int max)
        {
            var r = new List<LogEntry>();
            lock (Lock)
            {
                for (int i = 1; i <= Ring.Length && r.Count < max; i++)
                {
                    var e = Ring[(RingPos - i + Ring.Length) % Ring.Length];
                    if (e == null) break;
                    r.Add(e);
                }
            }
            return r;
        }

        // range: 0 = today, 1 = last 7 days, 2 = all time
        public List<KeyValuePair<string, long>> Top(bool sites, int range, int n)
        {
            lock (Lock)
            {
                Dictionary<string, long> src;
                if (range == 2) src = sites ? D.AllSites : D.AllDomains;
                else
                {
                    src = new Dictionary<string, long>();
                    int days = range == 0 ? 1 : 7;
                    for (int i = 0; i < days; i++)
                    {
                        Dictionary<string, long> d;
                        if ((sites ? D.DaySites : D.DayDomains).TryGetValue(DateTime.Now.AddDays(-i).ToString("yyyyMMdd"), out d))
                            foreach (var kv in d) { long v; src.TryGetValue(kv.Key, out v); src[kv.Key] = v + kv.Value; }
                    }
                }
                return src.OrderByDescending(kv => kv.Value).Take(n).ToList();
            }
        }

        public long Day(int which, int daysAgo)   // which 0 = queries, 1 = blocked
        {
            lock (Lock)
            {
                string day = DateTime.Now.AddDays(-daysAgo).ToString("yyyyMMdd");
                long t = 0;
                foreach (var kv in D.Hours) if (kv.Key.StartsWith(day)) t += kv.Value[which];
                return t;
            }
        }

        public long[] Hour(DateTime h)
        {
            lock (Lock) { long[] v; return D.Hours.TryGetValue(h.ToString("yyyyMMddHH"), out v) ? new[] { v[0], v[1] } : new long[2]; }
        }

        public List<KeyValuePair<string, long>> SiteTop(string site, int n)
        {
            lock (Lock) { Dictionary<string, long> d; return D.SiteDomains.TryGetValue(site, out d) ? d.OrderByDescending(kv => kv.Value).Take(n).ToList() : new List<KeyValuePair<string, long>>(); }
        }
        public string LastSeen(string site) { lock (Lock) { string s; return D.SiteLastSeen.TryGetValue(site, out s) ? s : ""; } }

        public void Save()
        {
            lock (Lock)
            {
                string cut = DateTime.Now.AddDays(-31).ToString("yyyyMMdd");
                foreach (var k in D.Hours.Keys.Where(k => string.CompareOrdinal(k, cut) < 0).ToList()) D.Hours.Remove(k);
                foreach (var k in D.DayDomains.Keys.Where(k => string.CompareOrdinal(k, cut) < 0).ToList()) D.DayDomains.Remove(k);
                foreach (var k in D.DaySites.Keys.Where(k => string.CompareOrdinal(k, cut) < 0).ToList()) D.DaySites.Remove(k);
                if (D.AllDomains.Count > 25000) D.AllDomains = D.AllDomains.OrderByDescending(kv => kv.Value).Take(20000).ToDictionary(kv => kv.Key, kv => kv.Value);
                if (D.AllSites.Count > 6000)
                {
                    var keep = new HashSet<string>(D.AllSites.OrderByDescending(kv => kv.Value).Take(5000).Select(kv => kv.Key));
                    D.AllSites = D.AllSites.Where(kv => keep.Contains(kv.Key)).ToDictionary(kv => kv.Key, kv => kv.Value);
                    D.SiteDomains = D.SiteDomains.Where(kv => keep.Contains(kv.Key)).ToDictionary(kv => kv.Key, kv => kv.Value);
                }
                if (D.SiteLastSeen.Count > 8000) D.SiteLastSeen = D.SiteLastSeen.OrderByDescending(kv => kv.Value).Take(6000).ToDictionary(kv => kv.Key, kv => kv.Value);
                try { Paths.Save("stats.json", D); } catch { }
            }
        }

        public void Reset() { lock (Lock) { D = new StatsData(); Array.Clear(Ring, 0, Ring.Length); RingPos = 0; Version++; } Save(); }
    }

    // ---------------------------------------------------------------- server
    public class Server
    {
        public readonly Blocklist List = new Blocklist();
        public readonly Stats Stats = new Stats();
        public volatile bool Active;        // filtering on (off = plain forwarding)
        public string Upstream = "cloudflare";
        public bool Ipv6Up;
        public static int Port = 53;
        public string Error;

        readonly HttpClient http;
        class Cached { public byte[] Data; public DateTime Stored, Expires; public List<int> Ttls; public uint[] Orig; }
        readonly ConcurrentDictionary<string, Cached> cache = new ConcurrentDictionary<string, Cached>();
        readonly List<UdpClient> udps = new List<UdpClient>();
        readonly List<TcpListener> tcps = new List<TcpListener>();

        public Server()
        {
            ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072;  // TLS 1.2
            ServicePointManager.DefaultConnectionLimit = 32;
            ServicePointManager.Expect100Continue = false;
            http = new HttpClient();
            http.Timeout = TimeSpan.FromSeconds(5);
        }

        public bool Start()
        {
            try
            {
                udps.Add(Bind(IPAddress.Loopback));
                var t = new TcpListener(IPAddress.Loopback, Port); t.Start(); tcps.Add(t);
            }
            catch (Exception e)
            {
                Error = "Port 53 on this PC is already taken by another program (" + e.Message + "). Close other DNS tools (another ad blocker, Acrylic, a VPN's DNS) and start Plank again.";
                Stop();
                return false;
            }
            try { udps.Add(Bind(IPAddress.IPv6Loopback)); var t6 = new TcpListener(IPAddress.IPv6Loopback, Port); t6.Start(); tcps.Add(t6); Ipv6Up = true; }
            catch { Ipv6Up = false; }
            foreach (var u in udps) { var uu = u; Task.Run(() => UdpLoop(uu)); }
            foreach (var t in tcps) { var tt = t; Task.Run(() => TcpLoop(tt)); }
            return true;
        }

        static UdpClient Bind(IPAddress ip)
        {
            var u = new UdpClient(ip.AddressFamily);
            u.Client.IOControl(-1744830452, new byte[] { 0, 0, 0, 0 }, null);   // ignore ICMP "port unreachable" resets
            u.Client.Bind(new IPEndPoint(ip, Port));
            return u;
        }

        volatile bool stopped;
        public void Stop()
        {
            stopped = true;
            foreach (var u in udps) try { u.Close(); } catch { }
            foreach (var t in tcps) try { t.Stop(); } catch { }
            udps.Clear(); tcps.Clear();
        }

        public void ClearCache() { cache.Clear(); }

        async Task UdpLoop(UdpClient u)
        {
            while (true)
            {
                UdpReceiveResult r;
                try { r = await u.ReceiveAsync(); }
                catch (ObjectDisposedException) { return; }
                catch { if (stopped) return; continue; }
                var rr = r;
                var _ = Task.Run(async () =>
                {
                    try
                    {
                        var resp = await Handle(rr.Buffer, rr.Buffer.Length, true);
                        if (resp != null) await u.SendAsync(resp, resp.Length, rr.RemoteEndPoint);
                    }
                    catch { }
                });
            }
        }

        async Task TcpLoop(TcpListener l)
        {
            while (true)
            {
                TcpClient c;
                try { c = await l.AcceptTcpClientAsync(); }
                catch (ObjectDisposedException) { return; }
                catch { if (stopped) return; Thread.Sleep(100); continue; }
                var cc = c;
                var _ = Task.Run(async () =>
                {
                    try
                    {
                        using (cc)
                        {
                            cc.ReceiveTimeout = 10000;
                            var s = cc.GetStream();
                            while (true)
                            {
                                var lb = await ReadN(s, 2); if (lb == null) return;
                                int n = (lb[0] << 8) | lb[1];
                                var q = await ReadN(s, n); if (q == null) return;
                                var resp = await Handle(q, n, false);
                                if (resp == null) return;
                                var outb = new byte[resp.Length + 2];
                                outb[0] = (byte)(resp.Length >> 8); outb[1] = (byte)resp.Length;
                                Buffer.BlockCopy(resp, 0, outb, 2, resp.Length);
                                await s.WriteAsync(outb, 0, outb.Length);
                            }
                        }
                    }
                    catch { }
                });
            }
        }

        static async Task<byte[]> ReadN(Stream s, int n)
        {
            var b = new byte[n]; int got = 0;
            while (got < n) { int k = await s.ReadAsync(b, got, n - got); if (k <= 0) return null; got += k; }
            return b;
        }

        async Task<byte[]> Handle(byte[] q, int len, bool udp)
        {
            string name; int qtype, qend;
            if (!Dns.ParseQuestion(q, len, out name, out qtype, out qend)) return null;
            name = name.TrimEnd('.');

            // Firefox turns its own DNS-over-HTTPS off when this canary name does not exist
            if (name == "use-application-dns.net") return Dns.Rcode(q, qend, 3);

            int verdict = Active ? List.Check(name) : 0;
            Stats.Record(name, qtype, verdict);
            if (verdict != 0) return Dns.Blocked(q, qend, qtype);

            string key = name + "/" + qtype + "/" + q[qend - 1];
            byte[] resp = null;
            Cached c;
            if (cache.TryGetValue(key, out c) && c.Expires > DateTime.UtcNow)
            {
                resp = (byte[])c.Data.Clone();
                uint age = (uint)(DateTime.UtcNow - c.Stored).TotalSeconds;
                for (int i = 0; i < c.Ttls.Count; i++)
                {
                    uint t = c.Orig[i] > age ? c.Orig[i] - age : 1; int o = c.Ttls[i];
                    resp[o] = (byte)(t >> 24); resp[o + 1] = (byte)(t >> 16); resp[o + 2] = (byte)(t >> 8); resp[o + 3] = (byte)t;
                }
            }
            else
            {
                var fwd = new byte[len];
                Buffer.BlockCopy(q, 0, fwd, 0, len);
                fwd[0] = 0; fwd[1] = 0;   // DoH wants ID 0
                resp = await Forward(fwd);
                if (resp == null) return Dns.Rcode(q, qend, 2);   // SERVFAIL
                int rcode = resp[3] & 0x0F;
                List<int> offs; uint min;
                if ((rcode == 0 || rcode == 3) && Dns.Ttls(resp, out offs, out min))
                {
                    if (rcode == 3 || offs.Count == 0) min = Math.Min(min, 300);
                    min = Math.Max(5, Math.Min(min, 86400));
                    var orig = offs.Select(o => ((uint)resp[o] << 24) | ((uint)resp[o + 1] << 16) | ((uint)resp[o + 2] << 8) | resp[o + 3]).ToArray();
                    if (cache.Count > 20000) cache.Clear();
                    cache[key] = new Cached { Data = (byte[])resp.Clone(), Stored = DateTime.UtcNow, Expires = DateTime.UtcNow.AddSeconds(min), Ttls = offs, Orig = orig };
                }
            }
            resp[0] = q[0]; resp[1] = q[1];
            if (udp && resp.Length > Dns.UdpSize(q, len, qend)) return Dns.Truncated(resp, qend);
            return resp;
        }

        async Task<byte[]> Forward(byte[] q)
        {
            foreach (var url in Upstreams.Order(Upstream))
            {
                try
                {
                    using (var cts = new CancellationTokenSource(3500))
                    {
                        var content = new ByteArrayContent(q);
                        content.Headers.ContentType = new System.Net.Http.Headers.MediaTypeHeaderValue("application/dns-message");
                        var req = new HttpRequestMessage(HttpMethod.Post, url) { Content = content };
                        req.Headers.Accept.ParseAdd("application/dns-message");
                        using (var r = await http.SendAsync(req, cts.Token))
                        {
                            if (!r.IsSuccessStatusCode) continue;
                            var b = await r.Content.ReadAsByteArrayAsync();
                            if (b.Length >= 12) return b;
                        }
                    }
                }
                catch { }
            }
            // last resort: plain DNS, so the internet keeps working if HTTPS to the resolvers is blocked
            try
            {
                using (var u = new UdpClient())
                {
                    u.Client.ReceiveTimeout = 3000;
                    var ep = new IPEndPoint(IPAddress.Parse(Upstreams.PlainFor(Upstream)), 53);
                    await u.SendAsync(q, q.Length, ep);
                    var t = u.ReceiveAsync();
                    if (await Task.WhenAny(t, Task.Delay(3000)) == t) return t.Result.Buffer;
                }
            }
            catch { }
            return null;
        }
    }

    // ---------------------------------------------------------------- Windows DNS settings
    public class SavedDns { public string Guid; public string Name; public int Index; public string V4 = ""; public string V6 = ""; }
    public class DnsBackup { public List<SavedDns> Items = new List<SavedDns>(); }

    public static class SystemDns
    {
        [DllImport("dnsapi.dll")] static extern bool DnsFlushResolverCache();
        public static void Flush() { try { DnsFlushResolverCache(); } catch { } }

        static readonly string[] Skip = { "tailscale", "wireguard", "zerotier", "openvpn", "tap-", "wintun", "vpn", "hamachi", "radmin", "loopback", "bluetooth" };

        // Real network adapters that are up and have a gateway (VPN and virtual tunnels are left alone).
        public static List<NetworkInterface> Targets()
        {
            var r = new List<NetworkInterface>();
            foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
            {
                try
                {
                    if (ni.OperationalStatus != OperationalStatus.Up) continue;
                    if (ni.NetworkInterfaceType == NetworkInterfaceType.Loopback || ni.NetworkInterfaceType == NetworkInterfaceType.Tunnel) continue;
                    string d = (ni.Description + " " + ni.Name).ToLowerInvariant();
                    if (Skip.Any(s => d.Contains(s))) continue;
                    if (ni.GetIPProperties().GatewayAddresses.Count == 0) continue;
                    r.Add(ni);
                }
                catch { }
            }
            return r;
        }

        static string Reg(string stack, string guid)
        {
            try
            {
                using (var k = Registry.LocalMachine.OpenSubKey(@"SYSTEM\CurrentControlSet\Services\" + stack + @"\Parameters\Interfaces\" + guid))
                    return k == null ? "" : ((k.GetValue("NameServer") as string) ?? "").Trim();
            }
            catch { return ""; }
        }
        static string[] Split(string s) { return s.Split(new[] { ',', ' ', ';' }, StringSplitOptions.RemoveEmptyEntries); }
        static bool Ours(string s) { return Split(s).Any(a => a == "127.0.0.1" || a == "::1"); }

        static int Index(NetworkInterface ni)
        {
            try { return ni.GetIPProperties().GetIPv4Properties().Index; }
            catch { try { return ni.GetIPProperties().GetIPv6Properties().Index; } catch { return -1; } }
        }

        public static void Ps(string script)
        {
            var psi = new ProcessStartInfo("powershell.exe", "-NoProfile -NonInteractive -ExecutionPolicy Bypass -Command \"" + script.Replace("\"", "\\\"") + "\"")
            { CreateNoWindow = true, UseShellExecute = false, WindowStyle = ProcessWindowStyle.Hidden };
            using (var p = Process.Start(psi)) p.WaitForExit(30000);
        }

        public static bool Preview;   // --preview: side port, Windows settings untouched
        public static bool BackupExists() { if (Preview) return false; return File.Exists(Paths.F("dns-backup.json")); }

        // Point every target adapter at Plank. The original settings are saved first, once per adapter.
        public static int Apply(bool ipv6)
        {
            if (Preview) return 0;
            var backup = Paths.Load<DnsBackup>("dns-backup.json");
            var cmds = new List<string>();
            int n = 0;
            foreach (var ni in Targets())
            {
                int idx = Index(ni); if (idx < 0) continue;
                string v4 = Reg("Tcpip", ni.Id), v6 = Reg("Tcpip6", ni.Id);
                bool done4 = Split(v4).Contains("127.0.0.1"), done6 = !ipv6 || Split(v6).Contains("::1");
                if (!backup.Items.Any(b => b.Guid == ni.Id))
                    backup.Items.Add(new SavedDns { Guid = ni.Id, Name = ni.Name, Index = idx, V4 = Ours(v4) ? "" : v4, V6 = Ours(v6) ? "" : v6 });
                n++;
                if (done4 && done6) continue;
                cmds.Add("Set-DnsClientServerAddress -InterfaceIndex " + idx + " -ServerAddresses " + (ipv6 ? "'127.0.0.1','::1'" : "'127.0.0.1'"));
            }
            Paths.Save("dns-backup.json", backup);
            if (cmds.Count > 0) Ps(string.Join("; ", cmds));
            Flush();
            return n;
        }

        // Put every adapter back the way it was (automatic, or the addresses it had).
        public static void Restore()
        {
            if (Preview) return;
            var backup = Paths.Load<DnsBackup>("dns-backup.json");
            var cmds = new List<string>();
            var live = NetworkInterface.GetAllNetworkInterfaces().ToDictionary(n => n.Id, n => n);
            foreach (var b in backup.Items)
            {
                int idx = b.Index;
                NetworkInterface ni;
                if (live.TryGetValue(b.Guid, out ni)) idx = Index(ni);
                if (idx < 0) continue;
                cmds.Add("Set-DnsClientServerAddress -InterfaceIndex " + idx + " -ResetServerAddresses");
                if (b.V4.Length > 0) cmds.Add("Set-DnsClientServerAddress -InterfaceIndex " + idx + " -ServerAddresses " + string.Join(",", Split(b.V4).Select(a => "'" + a + "'")));
                if (b.V6.Length > 0) cmds.Add("Set-DnsClientServerAddress -InterfaceIndex " + idx + " -ServerAddresses " + string.Join(",", Split(b.V6).Select(a => "'" + a + "'")));
            }
            // adapters still pointing at us with no backup entry (e.g. backup lost): back to automatic
            foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
            {
                if (backup.Items.Any(b => b.Guid == ni.Id)) continue;
                if (Split(Reg("Tcpip", ni.Id)).Contains("127.0.0.1") || Split(Reg("Tcpip6", ni.Id)).Contains("::1"))
                { int idx = Index(ni); if (idx >= 0) cmds.Add("Set-DnsClientServerAddress -InterfaceIndex " + idx + " -ResetServerAddresses"); }
            }
            if (cmds.Count > 0) Ps(string.Join("; ", cmds.Select(c => "try { " + c + " -ErrorAction Stop } catch {}")));
            try { File.Delete(Paths.F("dns-backup.json")); } catch { }
            Flush();
        }
    }

    public static class Autostart
    {
        const string TaskName = "Plank Ad Blocker";
        public static void Set(bool on)
        {
            if (SystemDns.Preview) return;
            string exe = Process.GetCurrentProcess().MainModule.FileName;
            string args = on ? "/create /f /tn \"" + TaskName + "\" /tr \"\\\"" + exe + "\\\" --tray\" /sc onlogon /rl highest /delay 0000:10"
                             : "/delete /f /tn \"" + TaskName + "\"";
            try
            {
                var psi = new ProcessStartInfo("schtasks.exe", args) { CreateNoWindow = true, UseShellExecute = false, RedirectStandardOutput = true, RedirectStandardError = true };
                using (var p = Process.Start(psi)) p.WaitForExit(15000);
            }
            catch { }
        }
    }
}
