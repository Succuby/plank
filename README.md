# Plank

**Make the ads walk the plank, on your whole Windows PC or Android phone.**

Plank is a free ad blocker for Windows that works like a Pi-hole, without needing a Raspberry Pi
or any other box. It blocks ads and trackers for **every browser and every app** on the PC,
using the well-known [HaGeZi DNS blocklists](https://github.com/hagezi/dns-blocklists). Sites keep
working; the ads just never arrive.

![Plank dashboard](docs/dashboard.png)

## What you get

- **One big on/off switch.** Flip it and the whole PC is protected. Flip it back and Windows is exactly as before.
- **Pause** for 10 minutes or an hour (from the window or the tray icon).
- **Dashboard:** ads stopped today and all time, a history chart (24 hours, 7 days, 30 days).
- **Sites:** how many ads each site tried to load, and which ad servers it used.
- **Leaderboard:** the most wanted ad servers and the worst offending sites (today, 7 days, all time).
- **Live log:** every lookup as it happens. If something broke, pick the line and press **Allow**.
- **Pick yer crew:** five levels from gentle to fierce: Cabin Boy, Deckhand, **First Mate (captain's pick)**, Quartermaster, Dread Captain. Add **Scam Guard** to also block malware, phishing and scam sites.
- **Encrypted lookups:** everything that is not an ad goes out over DNS-over-HTTPS (Cloudflare, AdGuard unfiltered or Google).
- Starts with Windows quietly in the tray. Single 320 KB exe, no installer, nothing else to install.

## Download

Get `Plank.exe` from the [latest release](https://github.com/Succuby/plank/releases/latest) and run it.
Windows asks for admin rights. Plank needs them to answer DNS on this PC and to point the network
adapter at itself. Windows SmartScreen may warn because the exe is not code-signed: click
**More info → Run anyway**.

Works on Windows 10 and 11 (uses .NET Framework 4.8, which Windows already has).

## How it works

1. Plank runs a tiny DNS server on `127.0.0.1:53` and `[::1]:53` (this PC only; nothing is opened to the network).
2. When you switch it on, it remembers your network adapter's DNS settings and points the adapter at itself.
3. Each lookup is checked against the HaGeZi list. Ads and trackers get `0.0.0.0`, so they never load.
   Everything else is sent over DNS-over-HTTPS to the resolver you picked, and cached.
4. When you switch it off or quit, the adapter's original settings (automatic or your own servers) are put back.

The lists are downloaded from HaGeZi's GitHub (via jsDelivr) on first start and refreshed daily. Plank
also answers Firefox's `use-application-dns.net` canary so Firefox uses the system DNS and gets the blocking too.

**What "ads per site" means:** DNS only sees domain names, not pages. Plank counts an ad for the site
whose name was looked up just before it, which is how a page load looks. Lookups from apps
in the background are grouped as *Background apps*. Treat it as a good estimate.

## If something goes wrong

- **A site or app broke:** open *Live log*, tick *Only stopped ads*, select the domain and press **Allow**.
  Or pick a gentler crew in *Settings*.
- **No internet after a crash:** start Plank again, or run `Plank.exe --restore` as admin,
  which puts every adapter's DNS back the way it was.
- **"Port 53 is busy":** another DNS tool (another ad blocker, Acrylic, some VPNs) is already using it.
- VPN and tunnel adapters (Tailscale, WireGuard, OpenVPN…) are left alone on purpose. While a full VPN
  is connected, its own DNS is used and Plank will not see those lookups.
- Chrome/Edge "Secure DNS" set to a *custom* provider bypasses the system DNS. Leave it on the default
  ("Use current service provider") to get Plank's blocking.

Data (settings, statistics, downloaded lists) lives in `%LOCALAPPDATA%\Plank`.

## Plank for Android

The same blocker for your phone: no root, no Pi, every app and browser covered.

- **Download:** `Plank.apk` from the [Android release](https://github.com/Succuby/plank/releases/tag/android-v1.0.0)
  (Android 8 or newer). Allow "install unknown apps" for your browser when asked.
- **Same screen as on Windows:** the big switch, number cards, Dashboard with the history chart,
  *Apps & sites*, Leaderboard, Live log (tap a row to Allow or Block) and Settings with the five crew levels and Scam Guard.
- **Per app:** on Android 10+ Plank shows which app asked for each ad server. In a browser it counts ads for the site you had open.
- **Quick Settings tile** and a notification with *Pause 10 min* and *Turn off*.

How it works: Plank uses Android's VPN switch only for DNS. The "VPN" routes nothing except lookups
to Plank's own address on the phone (`10.111.222.2` / `fd00:706c:616e:6b00::2`); ads get `0.0.0.0`, the
rest goes out over DNS-over-HTTPS. All other traffic goes straight to the internet as before, so speed and
battery stay the same. Nothing is sent anywhere else.

Good to know:

- Android allows one VPN at a time. While another VPN is on, Plank is off (and the other way round).
- **Private DNS** (Android settings → Network) must be *Automatic* or *Off*. A hostname there bypasses Plank, and Plank warns you at the top.
- For the strongest guard, turn on **Always-on VPN** for Plank in Android's VPN settings (button in Settings).
- Some banking apps complain about any VPN. Pause Plank or turn it off while you use them.

Build: `powershell -ExecutionPolicy Bypass -File android\build.ps1` (Android SDK platform 36 + build-tools 36 and
Android Studio's JDK; no Gradle). Run `android\make-keystore.ps1` once first, or add `-DebugKey`.

## Build it yourself

No SDK needed, just the C# compiler that ships with Windows:

```powershell
powershell -ExecutionPolicy Bypass -File build.ps1
```

`python tools\make_icon.py` redraws the logo (needs Pillow). The output is `dist\Plank.exe`.

## Credits and licence

- Plank: MIT License, © 2026 Se.To. aka Succuby. Part of [bootybay.quest](https://bootybay.quest).
- Blocklists: [HaGeZi DNS Blocklists](https://github.com/hagezi/dns-blocklists) (GPL-3.0), downloaded at
  runtime and not bundled. If Plank saves you from ads, consider supporting HaGeZi's work.
