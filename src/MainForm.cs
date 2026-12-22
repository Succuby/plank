// Plank UI: one big switch, a dashboard with history, ads per site, a leaderboard,
// a live log with one-click Allow/Block, and plain-language settings. Lives in the tray.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.IO;
using System.Linq;
using System.Net.NetworkInformation;
using System.Reflection;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;
using Microsoft.Win32;

[assembly: AssemblyTitle("Plank")]
[assembly: AssemblyProduct("Plank")]
[assembly: AssemblyDescription("Whole-PC ad blocker for Windows (HaGeZi DNS blocklists)")]
[assembly: AssemblyCopyright("MIT License")]
[assembly: AssemblyVersion("1.0.1.0")]
[assembly: AssemblyFileVersion("1.0.1.0")]

namespace Plank
{
    static class Theme
    {
        public static readonly Color Bg = Color.FromArgb(6, 13, 27);
        public static readonly Color Panel = Color.FromArgb(12, 23, 43);
        public static readonly Color Panel2 = Color.FromArgb(18, 33, 60);
        public static readonly Color Line = Color.FromArgb(32, 54, 90);
        public static readonly Color Cyan = Color.FromArgb(0, 229, 255);
        public static readonly Color Teal = Color.FromArgb(0, 184, 160);
        public static readonly Color Amber = Color.FromArgb(255, 181, 71);
        public static readonly Color Red = Color.FromArgb(255, 93, 108);
        public static readonly Color Text = Color.FromArgb(232, 226, 208);
        public static readonly Color Muted = Color.FromArgb(143, 163, 191);
        public static readonly Color Gold = Color.FromArgb(255, 200, 70), Silver = Color.FromArgb(200, 210, 222), Bronze = Color.FromArgb(205, 127, 70);
        public static float S = 1f;
        public static int D(float v) { return (int)Math.Round(v * S); }
        public static Font F(float pt, FontStyle st = FontStyle.Regular) { return new Font("Segoe UI", pt, st); }
        public static Font Semi(float pt) { return new Font("Segoe UI Semibold", pt); }

        public static GraphicsPath Round(RectangleF r, float rad)
        {
            var p = new GraphicsPath();
            float d = Math.Min(rad * 2, Math.Min(r.Width, r.Height));
            if (d <= 0) { p.AddRectangle(r); return p; }
            p.AddArc(r.X, r.Y, d, d, 180, 90); p.AddArc(r.Right - d, r.Y, d, d, 270, 90);
            p.AddArc(r.Right - d, r.Bottom - d, d, d, 0, 90); p.AddArc(r.X, r.Bottom - d, d, d, 90, 90);
            p.CloseFigure();
            return p;
        }
        public static void Hq(Graphics g) { g.SmoothingMode = SmoothingMode.AntiAlias; g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit; g.PixelOffsetMode = PixelOffsetMode.HighQuality; }
        public static Color Mix(Color a, Color b, float t) { return Color.FromArgb((int)(a.R + (b.R - a.R) * t), (int)(a.G + (b.G - a.G) * t), (int)(a.B + (b.B - a.B) * t)); }
        public static string N(long v) { return v.ToString("N0"); }
    }

    class Smooth : Control
    {
        public Smooth() { SetStyle(ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.UserPaint | ControlStyles.ResizeRedraw | ControlStyles.SupportsTransparentBackColor, true); BackColor = Theme.Bg; ForeColor = Theme.Text; }
    }

    // ------------------------------------------------------------ the big switch
    class Toggle : Smooth
    {
        bool on; float pos; readonly System.Windows.Forms.Timer t = new System.Windows.Forms.Timer { Interval = 15 };
        public event EventHandler Toggled;
        public Toggle()
        {
            Cursor = Cursors.Hand; TabStop = true;
            t.Tick += (s, e) => { pos += on ? 0.12f : -0.12f; if (pos >= 1 || pos <= 0) { pos = on ? 1 : 0; t.Stop(); } Invalidate(); };
        }
        public bool On { get { return on; } }
        public void Set(bool v, bool animate) { on = v; if (animate) t.Start(); else { pos = v ? 1 : 0; Invalidate(); } }
        void Flip() { if (!Enabled) return; Set(!on, true); if (Toggled != null) Toggled(this, EventArgs.Empty); }
        protected override void OnClick(EventArgs e) { base.OnClick(e); Focus(); Flip(); }
        protected override void OnKeyDown(KeyEventArgs e) { if (e.KeyCode == Keys.Space || e.KeyCode == Keys.Enter) Flip(); base.OnKeyDown(e); }
        protected override void OnGotFocus(EventArgs e) { Invalidate(); base.OnGotFocus(e); }
        protected override void OnLostFocus(EventArgs e) { Invalidate(); base.OnLostFocus(e); }
        protected override void OnPaint(PaintEventArgs e)
        {
            var g = e.Graphics; Theme.Hq(g);
            var r = new RectangleF(2, 2, Width - 5, Height - 5);
            float h = r.Height;
            var offC = Enabled ? Color.FromArgb(44, 60, 88) : Color.FromArgb(30, 38, 52);
            using (var path = Theme.Round(r, h / 2))
            {
                using (var b = new LinearGradientBrush(r, Theme.Mix(offC, Theme.Teal, pos), Theme.Mix(offC, Theme.Cyan, pos), 0f)) g.FillPath(b, path);
                if (Focused) using (var p = new Pen(Color.FromArgb(160, Theme.Text), 2)) g.DrawPath(p, path);
            }
            using (var f = Theme.Semi(11.5f))
            {
                var txt = pos > 0.5f ? "ON" : "OFF";
                var sz = g.MeasureString(txt, f);
                float x = pos > 0.5f ? r.X + h * 0.42f : r.Right - h * 0.42f - sz.Width;
                using (var b = new SolidBrush(pos > 0.5f ? Color.FromArgb(6, 13, 27) : Theme.Muted)) g.DrawString(txt, f, b, x, r.Y + (h - sz.Height) / 2);
            }
            float k = h - 8, kx = r.X + 4 + (r.Width - k - 8) * pos;
            using (var sh = new SolidBrush(Color.FromArgb(70, 0, 0, 0))) g.FillEllipse(sh, kx + 1, r.Y + 6, k, k);
            using (var b = new SolidBrush(Enabled ? Theme.Text : Theme.Muted)) g.FillEllipse(b, kx, r.Y + 4, k, k);
            // little anchor-ish mark on the knob: a dot when off, a check when on
            using (var p = new Pen(pos > 0.5f ? Theme.Teal : Theme.Muted, Theme.D(2.6f)) { StartCap = LineCap.Round, EndCap = LineCap.Round })
            {
                float cx = kx + k / 2, cy = r.Y + 4 + k / 2;
                if (pos > 0.5f) g.DrawLines(p, new[] { new PointF(cx - k * .2f, cy), new PointF(cx - k * .05f, cy + k * .15f), new PointF(cx + k * .22f, cy - k * .15f) });
                else g.DrawLine(p, cx - k * .18f, cy, cx + k * .18f, cy);
            }
        }
    }

    // ------------------------------------------------------------ number card
    class StatCard : Smooth
    {
        public string Title = "", Value = "0", Sub = ""; public Color Accent = Theme.Cyan;
        public void Set(string v, string sub) { if (v == Value && sub == Sub) return; Value = v; Sub = sub; Invalidate(); }
        protected override void OnPaint(PaintEventArgs e)
        {
            var g = e.Graphics; Theme.Hq(g);
            var r = new RectangleF(0, 0, Width - 1, Height - 1);
            using (var path = Theme.Round(r, Theme.D(12)))
            {
                using (var b = new SolidBrush(Theme.Panel)) g.FillPath(b, path);
                using (var p = new Pen(Theme.Line)) g.DrawPath(p, path);
            }
            using (var b = new SolidBrush(Accent)) g.FillRectangle(b, Theme.D(14), Theme.D(14), Theme.D(26), Theme.D(3));
            using (var f = Theme.F(9f)) using (var b = new SolidBrush(Theme.Muted)) g.DrawString(Title, f, b, Theme.D(12), Theme.D(22));
            using (var f = Theme.Semi(22f)) using (var b = new SolidBrush(Theme.Text)) g.DrawString(Value, f, b, Theme.D(10), Theme.D(42));
            using (var f = Theme.F(8.5f)) using (var b = new SolidBrush(Theme.Muted)) g.DrawString(Sub, f, b, new RectangleF(Theme.D(12), Height - Theme.D(28), Width - Theme.D(20), Theme.D(20)));
        }
    }

    // ------------------------------------------------------------ pill / tab selector
    class Pills : Smooth
    {
        public string[] Items = new string[0]; public int Selected; public bool Tabs;
        int hover = -1; RectangleF[] boxes = new RectangleF[0];
        public event EventHandler Changed;
        public Pills() { Cursor = Cursors.Hand; }
        void Layout2(Graphics g)
        {
            boxes = new RectangleF[Items.Length];
            float x = 0;
            using (var f = Tabs ? Theme.Semi(10.5f) : Theme.F(9f))
                for (int i = 0; i < Items.Length; i++)
                {
                    float w = g.MeasureString(Items[i], f).Width + Theme.D(Tabs ? 26 : 22);
                    boxes[i] = new RectangleF(x, 0, w, Height - 1);
                    x += w + Theme.D(Tabs ? 4 : 6);
                }
        }
        protected override void OnMouseMove(MouseEventArgs e) { int h = Array.FindIndex(boxes, b => b.Contains(e.Location)); if (h != hover) { hover = h; Invalidate(); } base.OnMouseMove(e); }
        protected override void OnMouseLeave(EventArgs e) { hover = -1; Invalidate(); base.OnMouseLeave(e); }
        protected override void OnMouseDown(MouseEventArgs e)
        {
            int h = Array.FindIndex(boxes, b => b.Contains(e.Location));
            if (h >= 0 && h != Selected) { Selected = h; Invalidate(); if (Changed != null) Changed(this, EventArgs.Empty); }
            base.OnMouseDown(e);
        }
        protected override void OnPaint(PaintEventArgs e)
        {
            var g = e.Graphics; Theme.Hq(g); Layout2(g);
            using (var f = Tabs ? Theme.Semi(10.5f) : Theme.F(9f))
                for (int i = 0; i < Items.Length; i++)
                {
                    var r = boxes[i]; bool sel = i == Selected;
                    if (Tabs)
                    {
                        if (sel || i == hover) using (var b = new SolidBrush(sel ? Theme.Panel2 : Theme.Panel)) using (var p = Theme.Round(r, Theme.D(8))) g.FillPath(b, p);
                        if (sel) using (var b = new SolidBrush(Theme.Cyan)) g.FillRectangle(b, r.X + Theme.D(12), r.Bottom - Theme.D(3), r.Width - Theme.D(24), Theme.D(3));
                    }
                    else using (var p = Theme.Round(new RectangleF(r.X, r.Y + 1, r.Width, r.Height - 2), r.Height / 2))
                        {
                            using (var b = new SolidBrush(sel ? Theme.Cyan : (i == hover ? Theme.Panel2 : Theme.Panel))) g.FillPath(b, p);
                            using (var pen = new Pen(sel ? Theme.Cyan : Theme.Line)) g.DrawPath(pen, p);
                        }
                    var c = Tabs ? (sel ? Theme.Text : Theme.Muted) : (sel ? Theme.Bg : Theme.Text);
                    TextRenderer.DrawText(g, Items[i], f, Rectangle.Round(r), c, TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter);
                }
        }
    }

    // ------------------------------------------------------------ history chart
    class Chart : Smooth
    {
        public string[] Labels = new string[0]; public long[] Total = new long[0], Blocked = new long[0];
        public string Caption = "";
        int hover = -1;
        public void SetData(string[] l, long[] t, long[] b, string cap) { Labels = l; Total = t; Blocked = b; Caption = cap; Invalidate(); }
        RectangleF Plot() { return new RectangleF(Theme.D(54), Theme.D(92), Width - Theme.D(74), Height - Theme.D(132)); }
        protected override void OnMouseMove(MouseEventArgs e)
        {
            var p = Plot(); int n = Labels.Length; int h = -1;
            if (n > 0 && p.Contains(e.Location)) h = Math.Min(n - 1, (int)((e.X - p.X) / (p.Width / n)));
            if (h != hover) { hover = h; Invalidate(); }
            base.OnMouseMove(e);
        }
        protected override void OnMouseLeave(EventArgs e) { hover = -1; Invalidate(); base.OnMouseLeave(e); }
        protected override void OnPaint(PaintEventArgs e)
        {
            var g = e.Graphics; Theme.Hq(g);
            var outer = new RectangleF(0, 0, Width - 1, Height - 1);
            using (var path = Theme.Round(outer, Theme.D(12))) { using (var b = new SolidBrush(Theme.Panel)) g.FillPath(b, path); using (var pn = new Pen(Theme.Line)) g.DrawPath(pn, path); }
            using (var f = Theme.Semi(11f)) using (var b = new SolidBrush(Theme.Text)) g.DrawString(Caption, f, b, Theme.D(16), Theme.D(14));
            // legend
            using (var f = Theme.F(8.5f))
            {
                float lx = Width - Theme.D(250);
                using (var b = new SolidBrush(Theme.Amber)) g.FillRectangle(b, lx, Theme.D(21), Theme.D(10), Theme.D(10));
                using (var b = new SolidBrush(Theme.Muted)) g.DrawString("Ads sunk", f, b, lx + Theme.D(14), Theme.D(17));
                using (var b = new SolidBrush(Color.FromArgb(46, 84, 130))) g.FillRectangle(b, lx + Theme.D(90), Theme.D(21), Theme.D(10), Theme.D(10));
                using (var b = new SolidBrush(Theme.Muted)) g.DrawString("Lookups let through", f, b, lx + Theme.D(104), Theme.D(17));
            }
            var p = Plot(); int n = Labels.Length; if (n == 0) return;
            long max = Math.Max(10, Total.Max());
            long step = NiceStep(max / 4.0); long top = ((max + step - 1) / step) * step;
            using (var f = Theme.F(8f)) using (var tb = new SolidBrush(Theme.Muted)) using (var gl = new Pen(Color.FromArgb(26, 44, 74)) { DashStyle = DashStyle.Dot })
            {
                for (long v = 0; v <= top; v += step)
                {
                    float y = p.Bottom - p.Height * v / top;
                    g.DrawLine(gl, p.X, y, p.Right, y);
                    var s = Short(v); var sz = g.MeasureString(s, f);
                    g.DrawString(s, f, tb, p.X - sz.Width - Theme.D(6), y - sz.Height / 2);
                }
                float bw = p.Width / n;
                int every = Math.Max(1, (int)Math.Ceiling(n / (p.Width / Theme.D(44))));
                for (int i = 0; i < n; i++)
                {
                    float x = p.X + i * bw, w = Math.Max(1, bw * 0.68f), x0 = x + (bw - w) / 2;
                    float ht = p.Height * Total[i] / top, hb = p.Height * Blocked[i] / top;
                    if (i == hover) using (var hb2 = new SolidBrush(Color.FromArgb(22, 255, 255, 255))) g.FillRectangle(hb2, x, p.Y, bw, p.Height);
                    using (var b = new SolidBrush(Color.FromArgb(46, 84, 130))) if (ht - hb > 0) g.FillRectangle(b, x0, p.Bottom - ht, w, ht - hb);
                    using (var b = new LinearGradientBrush(new RectangleF(x0, p.Bottom - hb - 1, w, hb + 2), Theme.Amber, Color.FromArgb(255, 120, 60), 90f)) if (hb > 0) g.FillRectangle(b, x0, p.Bottom - hb, w, hb);
                    if (i % every == 0)
                    {
                        var sz = g.MeasureString(Labels[i], f);
                        g.DrawString(Labels[i], f, tb, x + bw / 2 - sz.Width / 2, p.Bottom + Theme.D(6));
                    }
                }
                if (hover >= 0 && hover < n)
                {
                    string tip = Labels[hover] + "\n" + Theme.N(Blocked[hover]) + " ads sunk\n" + Theme.N(Total[hover]) + " lookups";
                    using (var tf = Theme.F(9f))
                    {
                        var sz = g.MeasureString(tip, tf);
                        float tx = Math.Min(p.X + hover * bw + bw + Theme.D(6), Width - sz.Width - Theme.D(24)), ty = p.Y + Theme.D(4);
                        var tr = new RectangleF(tx, ty, sz.Width + Theme.D(16), sz.Height + Theme.D(10));
                        using (var path = Theme.Round(tr, Theme.D(6))) { using (var b = new SolidBrush(Color.FromArgb(240, 18, 33, 60))) g.FillPath(b, path); using (var pn = new Pen(Theme.Cyan)) g.DrawPath(pn, path); }
                        using (var b = new SolidBrush(Theme.Text)) g.DrawString(tip, tf, b, tx + Theme.D(8), ty + Theme.D(5));
                    }
                }
            }
        }
        static long NiceStep(double raw) { double m = Math.Pow(10, Math.Floor(Math.Log10(Math.Max(1, raw)))); double r = raw / m; return (long)Math.Max(1, (r <= 1 ? 1 : r <= 2 ? 2 : r <= 5 ? 5 : 10) * m); }
        static string Short(long v) { return v >= 1000000 ? (v / 1000000.0).ToString("0.#") + "M" : v >= 10000 ? (v / 1000.0).ToString("0.#") + "k" : v.ToString("N0"); }
    }

    // ------------------------------------------------------------ ranked list (leaderboard)
    class Board : Smooth
    {
        public string Caption = "", Empty = "Nothing yet. Browse a little and come back.";
        public List<KeyValuePair<string, long>> Items = new List<KeyValuePair<string, long>>();
        public event Action<string> Picked;
        int hover = -1;
        public void SetData(List<KeyValuePair<string, long>> items) { Items = items; Invalidate(); }
        float RowH { get { return Theme.D(38); } }
        int RowAt(Point pt) { int i = (int)((pt.Y - Theme.D(50)) / RowH); return pt.Y >= Theme.D(50) && i < Items.Count ? i : -1; }
        protected override void OnMouseMove(MouseEventArgs e) { int h = Picked != null ? RowAt(e.Location) : -1; if (h != hover) { hover = h; Cursor = h >= 0 ? Cursors.Hand : Cursors.Default; Invalidate(); } base.OnMouseMove(e); }
        protected override void OnMouseLeave(EventArgs e) { hover = -1; Invalidate(); base.OnMouseLeave(e); }
        protected override void OnMouseClick(MouseEventArgs e) { int h = RowAt(e.Location); if (h >= 0 && Picked != null) Picked(Items[h].Key); base.OnMouseClick(e); }
        protected override void OnPaint(PaintEventArgs e)
        {
            var g = e.Graphics; Theme.Hq(g);
            var outer = new RectangleF(0, 0, Width - 1, Height - 1);
            using (var path = Theme.Round(outer, Theme.D(12))) { using (var b = new SolidBrush(Theme.Panel)) g.FillPath(b, path); using (var pn = new Pen(Theme.Line)) g.DrawPath(pn, path); }
            using (var f = Theme.Semi(11f)) using (var b = new SolidBrush(Theme.Text)) g.DrawString(Caption, f, b, Theme.D(16), Theme.D(14));
            if (Items.Count == 0) { using (var f = Theme.F(9.5f)) using (var b = new SolidBrush(Theme.Muted)) g.DrawString(Empty, f, b, new RectangleF(Theme.D(16), Theme.D(56), Width - Theme.D(32), Theme.D(60))); return; }
            long max = Math.Max(1, Items[0].Value);
            int fit = (int)((Height - Theme.D(58)) / RowH);
            using (var f = Theme.F(9.5f)) using (var fb = Theme.Semi(9.5f)) using (var fr = Theme.Semi(8.5f))
                for (int i = 0; i < Math.Min(fit, Items.Count); i++)
                {
                    float y = Theme.D(50) + i * RowH, x = Theme.D(14), w = Width - Theme.D(28);
                    if (i == hover) using (var b = new SolidBrush(Theme.Panel2)) using (var p = Theme.Round(new RectangleF(x - 4, y, w + 8, RowH - 2), Theme.D(6))) g.FillPath(b, p);
                    var medal = i == 0 ? Theme.Gold : i == 1 ? Theme.Silver : i == 2 ? Theme.Bronze : Theme.Line;
                    float d = Theme.D(22);
                    using (var b = new SolidBrush(medal)) g.FillEllipse(b, x, y + Theme.D(6), d, d);
                    TextRenderer.DrawText(g, (i + 1).ToString(), fr, new Rectangle((int)x, (int)(y + Theme.D(6)), (int)d, (int)d), i < 3 ? Theme.Bg : Theme.Text, TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter);
                    string count = Theme.N(Items[i].Value);
                    var cs = g.MeasureString(count, fb);
                    float tx = x + d + Theme.D(10), tw = w - d - Theme.D(14) - cs.Width;
                    TextRenderer.DrawText(g, Items[i].Key, f, new Rectangle((int)tx, (int)(y + Theme.D(2)), (int)tw, Theme.D(20)), Theme.Text, TextFormatFlags.EndEllipsis | TextFormatFlags.NoPrefix);
                    using (var b = new SolidBrush(Theme.Amber)) g.DrawString(count, fb, b, x + w - cs.Width, y + Theme.D(3));
                    float bw = Math.Max(Theme.D(3), (w - d - Theme.D(10)) * Items[i].Value / max);
                    using (var b = new SolidBrush(Theme.Panel2)) g.FillRectangle(b, tx, y + Theme.D(25), w - d - Theme.D(10), Theme.D(5));
                    using (var b = new LinearGradientBrush(new RectangleF(tx, 0, bw + 1, 10), Theme.Teal, Theme.Cyan, 0f)) g.FillRectangle(b, tx, y + Theme.D(25), bw, Theme.D(5));
                }
        }
    }

    // ------------------------------------------------------------ setting choice card
    class Choice : Smooth
    {
        public string Title = "", Info = ""; public bool Picked, Star;
        bool hover;
        public Choice() { Cursor = Cursors.Hand; }
        protected override void OnMouseEnter(EventArgs e) { hover = true; Invalidate(); base.OnMouseEnter(e); }
        protected override void OnMouseLeave(EventArgs e) { hover = false; Invalidate(); base.OnMouseLeave(e); }
        protected override void OnPaint(PaintEventArgs e)
        {
            var g = e.Graphics; Theme.Hq(g);
            var r = new RectangleF(1, 1, Width - 3, Height - 3);
            using (var path = Theme.Round(r, Theme.D(10)))
            {
                using (var b = new SolidBrush(Picked ? Theme.Panel2 : hover ? Color.FromArgb(15, 28, 52) : Theme.Panel)) g.FillPath(b, path);
                using (var p = new Pen(Picked ? Theme.Cyan : Theme.Line, Picked ? 2 : 1)) g.DrawPath(p, path);
            }
            float c = Theme.D(16), cx = Theme.D(14), cy = Theme.D(14);
            using (var p = new Pen(Picked ? Theme.Cyan : Theme.Muted, 2)) g.DrawEllipse(p, cx, cy, c, c);
            if (Picked) using (var b = new SolidBrush(Theme.Cyan)) g.FillEllipse(b, cx + 4, cy + 4, c - 8, c - 8);
            using (var f = Theme.Semi(10.5f)) using (var b = new SolidBrush(Theme.Text)) g.DrawString(Title + (Star ? "  ★ captain's pick" : ""), f, b, cx + c + Theme.D(10), Theme.D(10));
            using (var f = Theme.F(8.8f)) using (var b = new SolidBrush(Theme.Muted)) g.DrawString(Info, f, b, new RectangleF(cx + c + Theme.D(10), Theme.D(32), Width - c - Theme.D(44), Height - Theme.D(34)));
        }
    }

    // ------------------------------------------------------------ main window
    class MainForm : Form
    {
        readonly Server srv = new Server();
        Settings st;
        readonly bool startHidden;
        bool quitting, serverUp, applied;
        DateTime pauseUntil = DateTime.MinValue;

        Toggle toggle; Label stateLbl, stateSub; LinkLabel pauseLink;
        StatCard cToday, cAll, cQueries, cRate;
        Pills tabs; Panel[] pages;
        Chart chart; Pills chartRange; Board dashSites, dashDomains;
        DataGridView sitesGrid, siteDomGrid; Pills sitesRange; Label siteHead;
        Board lbDomains, lbSites; Pills lbRange;
        DataGridView logGrid; CheckBox onlyBlocked; TextBox search; List<LogEntry> logRows = new List<LogEntry>(); long logVersion = -1;
        Choice[] listChoices; CheckBox threats, autostart; ComboBox upstream; TextBox allowBox, blockBox; Label updLbl;
        NotifyIcon tray; ToolStripMenuItem trayToggle;
        readonly System.Windows.Forms.Timer uiTimer = new System.Windows.Forms.Timer { Interval = 1000 }, saveTimer = new System.Windows.Forms.Timer { Interval = 60000 }, netTimer = new System.Windows.Forms.Timer { Interval = 4000 };
        int tick;
        Image logoImg;

        public MainForm(bool hidden)
        {
            startHidden = hidden;
            using (var g = CreateGraphics()) Theme.S = g.DpiX / 96f;
            st = Paths.Load<Settings>("settings.json");
            Text = "Plank - ad blocker";
            BackColor = Theme.Bg; ForeColor = Theme.Text; Font = Theme.F(9.5f);
            AutoScaleMode = AutoScaleMode.None;
            ClientSize = new Size(Theme.D(1120), Theme.D(760));
            MinimumSize = new Size(Theme.D(940), Theme.D(640));
            StartPosition = FormStartPosition.CenterScreen;
            var asm = Assembly.GetExecutingAssembly();
            using (var s = asm.GetManifestResourceStream("plank.ico")) if (s != null) Icon = new Icon(s);
            using (var s = asm.GetManifestResourceStream("plank.png")) if (s != null) logoImg = Image.FromStream(new MemoryStream(ReadAll(s)));
            BuildUi();
            BuildTray();
            StartEngine();
            uiTimer.Tick += (s, e) => Tick(); uiTimer.Start();
            saveTimer.Tick += (s, e) => { Task.Run(() => srv.Stats.Save()); if (DateTime.Now.Minute == 0) RefreshListIfStale(); }; saveTimer.Start();
            netTimer.Tick += (s, e) => { netTimer.Stop(); if (applied) Task.Run(() => SystemDns.Apply(srv.Ipv6Up)); };
            NetworkChange.NetworkAddressChanged += (s, e) => { try { BeginInvoke((Action)(() => { netTimer.Stop(); netTimer.Start(); })); } catch { } };
            SystemEvents.SessionEnding += (s, e) => { srv.Stats.Save(); if (applied) SystemDns.Restore(); };
            if (ShotDir != null) { var shot = new System.Windows.Forms.Timer { Interval = 4000 }; shot.Tick += (s, e) => { shot.Stop(); SaveShots(); }; shot.Start(); }
        }

        public static string ShotDir;
        void SaveShots()
        {
            Directory.CreateDirectory(ShotDir);
            for (int i = 0; i < pages.Length; i++)
            {
                tabs.Selected = i; tabs.Invalidate(); ShowPage(i);
                if (i == 1 && sitesGrid.Rows.Count > 0) { sitesGrid.CurrentCell = sitesGrid.Rows[0].Cells[0]; sitesGrid.Rows[0].Selected = true; RefreshSiteDetail(); }
                UpdateCards(); Application.DoEvents(); Refresh();
                using (var full = new Bitmap(Width, Height))
                {
                    DrawToBitmap(full, new Rectangle(Point.Empty, Size));
                    var o = PointToScreen(Point.Empty);
                    using (var bmp = full.Clone(new Rectangle(o.X - Left, o.Y - Top, ClientSize.Width, ClientSize.Height), full.PixelFormat))
                        bmp.Save(Path.Combine(ShotDir, "tab" + i + ".png"));
                }
            }
            quitting = true; Close();
        }

        static byte[] ReadAll(Stream s) { var m = new MemoryStream(); s.CopyTo(m); return m.ToArray(); }

        protected override void SetVisibleCore(bool value)
        {
            if (startHidden && !IsHandleCreated) { CreateHandle(); value = false; }
            base.SetVisibleCore(value);
        }

        // -------------------------------------------------------- layout
        static Label L(string text, float pt, Color c, bool semi = false)
        {
            return new Label { Text = text, AutoSize = true, ForeColor = c, BackColor = Color.Transparent, Font = semi ? Theme.Semi(pt) : Theme.F(pt) };
        }
        static Button Btn(string text, bool primary = false)
        {
            var b = new Button { Text = text, FlatStyle = FlatStyle.Flat, BackColor = primary ? Theme.Cyan : Theme.Panel2, ForeColor = primary ? Theme.Bg : Theme.Text, Font = Theme.Semi(9.5f), Cursor = Cursors.Hand, AutoSize = true, Padding = new Padding(Theme.D(10), Theme.D(4), Theme.D(10), Theme.D(4)) };
            b.FlatAppearance.BorderColor = primary ? Theme.Cyan : Theme.Line;
            b.FlatAppearance.MouseOverBackColor = primary ? Color.FromArgb(120, 240, 255) : Theme.Line;
            return b;
        }
        static DataGridView Grid()
        {
            var g = new DataGridView
            {
                BackgroundColor = Theme.Panel, BorderStyle = BorderStyle.None, GridColor = Theme.Line, RowHeadersVisible = false,
                AllowUserToAddRows = false, AllowUserToDeleteRows = false, AllowUserToResizeRows = false, ReadOnly = true,
                SelectionMode = DataGridViewSelectionMode.FullRowSelect, MultiSelect = false, EnableHeadersVisualStyles = false,
                CellBorderStyle = DataGridViewCellBorderStyle.SingleHorizontal, ColumnHeadersBorderStyle = DataGridViewHeaderBorderStyle.None,
                AutoSizeColumnsMode = DataGridViewAutoSizeColumnsMode.Fill, ColumnHeadersHeightSizeMode = DataGridViewColumnHeadersHeightSizeMode.DisableResizing,
                ColumnHeadersHeight = Theme.D(34), Font = Theme.F(9.5f)
            };
            g.RowTemplate.Height = Theme.D(30);
            g.DefaultCellStyle.BackColor = Theme.Panel; g.DefaultCellStyle.ForeColor = Theme.Text;
            g.DefaultCellStyle.SelectionBackColor = Theme.Panel2; g.DefaultCellStyle.SelectionForeColor = Theme.Cyan;
            g.DefaultCellStyle.Padding = new Padding(Theme.D(6), 0, Theme.D(6), 0);
            g.AlternatingRowsDefaultCellStyle.BackColor = Color.FromArgb(14, 26, 48);
            g.ColumnHeadersDefaultCellStyle.BackColor = Theme.Bg; g.ColumnHeadersDefaultCellStyle.ForeColor = Theme.Muted;
            g.ColumnHeadersDefaultCellStyle.SelectionBackColor = Theme.Bg; g.ColumnHeadersDefaultCellStyle.Font = Theme.Semi(9f);
            g.ColumnHeadersDefaultCellStyle.Padding = new Padding(Theme.D(6), 0, 0, 0);
            typeof(DataGridView).GetProperty("DoubleBuffered", BindingFlags.Instance | BindingFlags.NonPublic).SetValue(g, true, null);
            return g;
        }
        static DataGridViewTextBoxColumn Col(string name, float weight, bool right = false)
        {
            var c = new DataGridViewTextBoxColumn { HeaderText = name, FillWeight = weight, SortMode = DataGridViewColumnSortMode.NotSortable };
            if (right) c.DefaultCellStyle.Alignment = DataGridViewContentAlignment.MiddleRight;
            return c;
        }

        void BuildUi()
        {
            int pad = Theme.D(22);
            // header
            var header = new Panel { Dock = DockStyle.Top, Height = Theme.D(104), BackColor = Theme.Bg };
            header.Paint += (s, e) =>
            {
                var g = e.Graphics; Theme.Hq(g);
                if (logoImg != null) g.DrawImage(logoImg, pad, Theme.D(18), Theme.D(68), Theme.D(68));
                using (var f = Theme.Semi(22f)) using (var b = new SolidBrush(Theme.Text)) g.DrawString("Plank", f, b, pad + Theme.D(78), Theme.D(16));
                using (var f = Theme.F(9.5f)) using (var b = new SolidBrush(Theme.Muted)) g.DrawString("Makes the ads walk the plank, for every app and browser on this PC", f, b, pad + Theme.D(82), Theme.D(58));
                using (var pn = new Pen(Theme.Line)) g.DrawLine(pn, pad, header.Height - 1, header.Width - pad, header.Height - 1);
            };
            toggle = new Toggle { Size = new Size(Theme.D(128), Theme.D(54)), Anchor = AnchorStyles.Top | AnchorStyles.Right };
            toggle.Toggled += (s, e) => { pauseUntil = DateTime.MinValue; SetShields(toggle.On); };
            stateLbl = L("Starting…", 15f, Theme.Text, true); stateLbl.Anchor = AnchorStyles.Top | AnchorStyles.Right; stateLbl.AutoSize = false; stateLbl.TextAlign = ContentAlignment.MiddleRight;
            stateSub = L("", 9f, Theme.Muted); stateSub.Anchor = AnchorStyles.Top | AnchorStyles.Right; stateSub.AutoSize = false; stateSub.TextAlign = ContentAlignment.TopRight;
            pauseLink = new LinkLabel { Text = "Pause 10 min", AutoSize = true, LinkColor = Theme.Cyan, ActiveLinkColor = Theme.Text, BackColor = Color.Transparent, Font = Theme.F(9f), Anchor = AnchorStyles.Top | AnchorStyles.Right, LinkBehavior = LinkBehavior.HoverUnderline };
            pauseLink.LinkClicked += (s, e) => { if (applied) Pause(10); else if (pauseUntil > DateTime.Now) { pauseUntil = DateTime.MinValue; SetShields(true); } };
            header.Controls.AddRange(new Control[] { toggle, stateLbl, stateSub, pauseLink });
            header.Resize += (s, e) =>
            {
                toggle.Location = new Point(header.Width - pad - toggle.Width, Theme.D(24));
                stateLbl.SetBounds(toggle.Left - Theme.D(420), Theme.D(18), Theme.D(404), Theme.D(32));
                stateSub.SetBounds(toggle.Left - Theme.D(420), Theme.D(50), Theme.D(404), Theme.D(22));
                pauseLink.Location = new Point(toggle.Left - Theme.D(16) - pauseLink.Width, Theme.D(74));
                header.Invalidate();
            };

            // number cards
            var cards = new TableLayoutPanel { Dock = DockStyle.Top, Height = Theme.D(140), ColumnCount = 4, RowCount = 1, BackColor = Theme.Bg, Padding = new Padding(pad - Theme.D(5), Theme.D(14), pad - Theme.D(5), Theme.D(4)) };
            for (int i = 0; i < 4; i++) cards.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 25));
            cToday = new StatCard { Title = "Ads sunk today", Accent = Theme.Amber, Dock = DockStyle.Fill, Margin = new Padding(Theme.D(5)) };
            cAll = new StatCard { Title = "Ads sunk, all time", Accent = Theme.Red, Dock = DockStyle.Fill, Margin = new Padding(Theme.D(5)) };
            cQueries = new StatCard { Title = "Lookups today", Accent = Theme.Cyan, Dock = DockStyle.Fill, Margin = new Padding(Theme.D(5)) };
            cRate = new StatCard { Title = "Share blocked today", Accent = Theme.Teal, Dock = DockStyle.Fill, Margin = new Padding(Theme.D(5)) };
            cards.Controls.Add(cToday, 0, 0); cards.Controls.Add(cAll, 1, 0); cards.Controls.Add(cQueries, 2, 0); cards.Controls.Add(cRate, 3, 0);

            // tabs
            var tabBar = new Panel { Dock = DockStyle.Top, Height = Theme.D(52), BackColor = Theme.Bg, Padding = new Padding(pad, Theme.D(10), pad, 0) };
            tabs = new Pills { Tabs = true, Items = new[] { "Dashboard", "Sites", "Leaderboard", "Live log", "Settings" }, Dock = DockStyle.Fill };
            tabs.Changed += (s, e) => ShowPage(tabs.Selected);
            tabBar.Controls.Add(tabs);

            var content = new Panel { Dock = DockStyle.Fill, BackColor = Theme.Bg, Padding = new Padding(pad, Theme.D(8), pad, pad) };
            pages = new Panel[5];
            for (int i = 0; i < 5; i++) { pages[i] = new Panel { Dock = DockStyle.Fill, BackColor = Theme.Bg, Visible = i == 0 }; content.Controls.Add(pages[i]); }
            BuildDashboard(pages[0]); BuildSites(pages[1]); BuildLeaderboard(pages[2]); BuildLog(pages[3]); BuildSettings(pages[4]);

            Controls.Add(content); Controls.Add(tabBar); Controls.Add(cards); Controls.Add(header);
        }

        void BuildDashboard(Panel p)
        {
            var grid = new TableLayoutPanel { Dock = DockStyle.Fill, ColumnCount = 2, RowCount = 1, BackColor = Theme.Bg };
            grid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 64)); grid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 36));
            var left = new Panel { Dock = DockStyle.Fill, Margin = new Padding(0, 0, Theme.D(8), 0) };
            chart = new Chart { Dock = DockStyle.Fill };
            chartRange = new Pills { Items = new[] { "24 hours", "7 days", "30 days" }, Size = new Size(Theme.D(250), Theme.D(26)), Anchor = AnchorStyles.Top | AnchorStyles.Left, BackColor = Theme.Panel };
            chartRange.Changed += (s, e) => RefreshChart();
            left.Controls.Add(chart); chart.Controls.Add(chartRange);
            chartRange.Location = new Point(Theme.D(16), Theme.D(46));
            var right = new TableLayoutPanel { Dock = DockStyle.Fill, RowCount = 2, ColumnCount = 1, Margin = new Padding(Theme.D(8), 0, 0, 0) };
            right.RowStyles.Add(new RowStyle(SizeType.Percent, 50)); right.RowStyles.Add(new RowStyle(SizeType.Percent, 50));
            dashSites = new Board { Caption = "Most ads today, by site", Dock = DockStyle.Fill, Margin = new Padding(0, 0, 0, Theme.D(8)) };
            dashSites.Picked += site => { tabs.Selected = 1; tabs.Invalidate(); ShowPage(1); SelectSite(site); };
            dashDomains = new Board { Caption = "Busiest ad servers today", Dock = DockStyle.Fill, Margin = new Padding(0, Theme.D(8), 0, 0) };
            right.Controls.Add(dashSites, 0, 0); right.Controls.Add(dashDomains, 0, 1);
            grid.Controls.Add(left, 0, 0); grid.Controls.Add(right, 1, 0);
            p.Controls.Add(grid);
        }

        void BuildSites(Panel p)
        {
            var top = new Panel { Dock = DockStyle.Top, Height = Theme.D(40) };
            var info = L("Ads are counted for the site you had open when they were stopped. Apps in the background are grouped together.", 9f, Theme.Muted);
            info.Location = new Point(Theme.D(280), Theme.D(5));
            sitesRange = new Pills { Items = new[] { "Today", "7 days", "All time" }, Size = new Size(Theme.D(250), Theme.D(26)), Location = new Point(0, 0) };
            sitesRange.Changed += (s, e) => RefreshSites();
            top.Controls.Add(sitesRange); top.Controls.Add(info);

            var split = new SplitContainer { Dock = DockStyle.Fill, BackColor = Theme.Bg, SplitterWidth = Theme.D(12), FixedPanel = FixedPanel.None };
            sitesGrid = Grid();
            sitesGrid.Columns.AddRange(Col("Site", 34), Col("Ads sunk", 14, true), Col("Top ad servers", 52));
            sitesGrid.Dock = DockStyle.Fill;
            sitesGrid.SelectionChanged += (s, e) => RefreshSiteDetail();
            split.Panel1.Controls.Add(sitesGrid);

            var detail = new Panel { Dock = DockStyle.Fill };
            siteHead = L("Pick a site to see what was stopped there.", 10.5f, Theme.Text, true); siteHead.Dock = DockStyle.Top; siteHead.AutoSize = false; siteHead.Height = Theme.D(30);
            siteDomGrid = Grid(); siteDomGrid.Dock = DockStyle.Fill;
            siteDomGrid.Columns.AddRange(Col("Ad server stopped on this site", 70), Col("Times", 30, true));
            var bar = new FlowLayoutPanel { Dock = DockStyle.Bottom, Height = Theme.D(48), Padding = new Padding(0, Theme.D(8), 0, 0), BackColor = Theme.Bg };
            var allowBtn = Btn("Allow this one (if the site broke)");
            allowBtn.Click += (s, e) => { if (siteDomGrid.CurrentRow != null) AllowDomain((string)siteDomGrid.CurrentRow.Cells[0].Value); };
            bar.Controls.Add(allowBtn);
            detail.Controls.Add(siteDomGrid); detail.Controls.Add(bar); detail.Controls.Add(siteHead);
            split.Panel2.Controls.Add(detail);
            p.Controls.Add(split); p.Controls.Add(top);
            p.Layout += (s, e) => { try { split.SplitterDistance = (int)(split.Width * 0.55); } catch { } };
        }

        void BuildLeaderboard(Panel p)
        {
            var top = new Panel { Dock = DockStyle.Top, Height = Theme.D(40) };
            lbRange = new Pills { Items = new[] { "Today", "7 days", "All time" }, Size = new Size(Theme.D(250), Theme.D(26)), Selected = 2 };
            lbRange.Changed += (s, e) => RefreshBoards();
            top.Controls.Add(lbRange);
            var grid = new TableLayoutPanel { Dock = DockStyle.Fill, ColumnCount = 2, RowCount = 1 };
            grid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 50)); grid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 50));
            lbDomains = new Board { Caption = "Most wanted: ad servers stopped most often", Dock = DockStyle.Fill, Margin = new Padding(0, 0, Theme.D(8), 0) };
            lbSites = new Board { Caption = "Worst offenders: sites with the most ads", Dock = DockStyle.Fill, Margin = new Padding(Theme.D(8), 0, 0, 0) };
            lbSites.Picked += site => { tabs.Selected = 1; tabs.Invalidate(); ShowPage(1); SelectSite(site); };
            grid.Controls.Add(lbDomains, 0, 0); grid.Controls.Add(lbSites, 1, 0);
            p.Controls.Add(grid); p.Controls.Add(top);
        }

        void BuildLog(Panel p)
        {
            var top = new FlowLayoutPanel { Dock = DockStyle.Top, Height = Theme.D(46), BackColor = Theme.Bg, WrapContents = false };
            onlyBlocked = new CheckBox { Text = "Only stopped ads", ForeColor = Theme.Text, AutoSize = true, Margin = new Padding(0, Theme.D(7), Theme.D(16), 0) };
            onlyBlocked.CheckedChanged += (s, e) => { logVersion = -1; RefreshLog(); };
            var sl = L("Search", 9.5f, Theme.Muted); sl.Margin = new Padding(0, Theme.D(8), Theme.D(6), 0);
            search = new TextBox { Width = Theme.D(220), BackColor = Theme.Panel2, ForeColor = Theme.Text, BorderStyle = BorderStyle.FixedSingle, Margin = new Padding(0, Theme.D(5), Theme.D(16), 0) };
            search.TextChanged += (s, e) => { logVersion = -1; RefreshLog(); };
            var allow = Btn("Allow domain"); allow.Margin = new Padding(0, 0, Theme.D(8), 0);
            allow.Click += (s, e) => { var d = LogSel(); if (d != null) AllowDomain(d); };
            var block = Btn("Block domain"); block.Margin = new Padding(0, 0, Theme.D(8), 0);
            block.Click += (s, e) => { var d = LogSel(); if (d != null) BlockDomain(d); };
            top.Controls.AddRange(new Control[] { onlyBlocked, sl, search, allow, block });
            logGrid = Grid(); logGrid.Dock = DockStyle.Fill; logGrid.VirtualMode = true;
            logGrid.Columns.AddRange(Col("Time", 11), Col("Domain", 44), Col("Kind", 9), Col("Result", 14), Col("Likely site", 22));
            logGrid.CellValueNeeded += (s, e) =>
            {
                if (e.RowIndex >= logRows.Count) return;
                var r = logRows[e.RowIndex];
                switch (e.ColumnIndex)
                {
                    case 0: e.Value = r.Time.ToString("HH:mm:ss"); break;
                    case 1: e.Value = r.Domain; break;
                    case 2: e.Value = TypeName(r.Type); break;
                    case 3: e.Value = r.Verdict == 1 ? "Sunk" : r.Verdict == 2 ? "Sunk (your list)" : "Let through"; break;
                    case 4: e.Value = r.Site ?? ""; break;
                }
            };
            logGrid.CellFormatting += (s, e) =>
            {
                if (e.RowIndex < logRows.Count && e.ColumnIndex == 3) e.CellStyle.ForeColor = logRows[e.RowIndex].Verdict != 0 ? Theme.Amber : Theme.Muted;
            };
            var hint = L("The list pauses while you have a row picked. Click Allow if a site or app stopped working because of a stopped domain.", 8.5f, Theme.Muted);
            hint.Dock = DockStyle.Bottom; hint.Padding = new Padding(0, Theme.D(8), 0, 0);
            p.Controls.Add(logGrid); p.Controls.Add(hint); p.Controls.Add(top);
        }

        void BuildSettings(Panel p)
        {
            var sc = new Panel { Dock = DockStyle.Fill, AutoScroll = true, BackColor = Theme.Bg };
            int y = 0, x = 0, w = Theme.D(620);
            var h1 = L("How fierce be yer guard?", 12f, Theme.Text, true); h1.Location = new Point(x, y); sc.Controls.Add(h1); y += Theme.D(30);
            var h1s = L("Pick yer crew. The First Mate sinks the ads and keeps every site sailing.", 9f, Theme.Muted); h1s.Location = new Point(x, y); sc.Controls.Add(h1s); y += Theme.D(26);
            listChoices = new Choice[Lists.Ids.Length];
            for (int i = 0; i < Lists.Ids.Length; i++)
            {
                int ii = i;
                var c = new Choice { Title = Lists.Names[i], Info = Lists.Info[i], Star = Lists.Ids[i] == "pro", Picked = st.List == Lists.Ids[i], Bounds = new Rectangle(x, y, w, Theme.D(58)), BackColor = Theme.Bg };
                c.Click += (s, e) => PickList(ii);
                listChoices[i] = c; sc.Controls.Add(c); y += Theme.D(64);
            }
            threats = new CheckBox { Text = "Scam Guard: also fire on malware, phishing and scam ships", Checked = st.Threats, ForeColor = Theme.Text, AutoSize = true, Location = new Point(x, y + Theme.D(4)) };
            threats.CheckedChanged += (s, e) => { st.Threats = threats.Checked; SaveSettings(); ReloadList(false); };
            sc.Controls.Add(threats); y += Theme.D(36);
            updLbl = L("", 9f, Theme.Muted); updLbl.Location = new Point(x, y + Theme.D(6)); sc.Controls.Add(updLbl);
            var upd = Btn("Update lists now"); upd.Location = new Point(x + w - Theme.D(150), y); upd.Click += (s, e) => ReloadList(true); sc.Controls.Add(upd);
            y += Theme.D(52);

            var h2 = L("Your own lists", 12f, Theme.Text, true); h2.Location = new Point(x, y); sc.Controls.Add(h2); y += Theme.D(30);
            var a1 = L("Always allow (one domain per line, covers its subdomains)", 9f, Theme.Muted); a1.Location = new Point(x, y); sc.Controls.Add(a1);
            var b1 = L("Always block", 9f, Theme.Muted); b1.Location = new Point(x + w / 2 + Theme.D(8), y); sc.Controls.Add(b1); y += Theme.D(22);
            allowBox = new TextBox { Multiline = true, ScrollBars = ScrollBars.Vertical, BackColor = Theme.Panel2, ForeColor = Theme.Text, BorderStyle = BorderStyle.FixedSingle, Bounds = new Rectangle(x, y, w / 2 - Theme.D(8), Theme.D(120)), Text = string.Join(Environment.NewLine, st.Allow) };
            blockBox = new TextBox { Multiline = true, ScrollBars = ScrollBars.Vertical, BackColor = Theme.Panel2, ForeColor = Theme.Text, BorderStyle = BorderStyle.FixedSingle, Bounds = new Rectangle(x + w / 2 + Theme.D(8), y, w / 2 - Theme.D(8), Theme.D(120)), Text = string.Join(Environment.NewLine, st.Block) };
            sc.Controls.Add(allowBox); sc.Controls.Add(blockBox); y += Theme.D(128);
            var saveLists = Btn("Save my lists", true); saveLists.Location = new Point(x, y);
            saveLists.Click += (s, e) =>
            {
                st.Allow = Lines(allowBox.Text); st.Block = Lines(blockBox.Text);
                ApplyUserLists();
                MessageBox.Show(this, "Saved. Changes work right away.", "Plank", MessageBoxButtons.OK, MessageBoxIcon.Information);
            };
            sc.Controls.Add(saveLists); y += Theme.D(56);

            var h3 = L("Connection", 12f, Theme.Text, true); h3.Location = new Point(x, y); sc.Controls.Add(h3); y += Theme.D(32);
            var ul = L("Everything that is not an ad is looked up through encrypted DNS (DNS over HTTPS) at:", 9f, Theme.Muted); ul.Location = new Point(x, y); sc.Controls.Add(ul); y += Theme.D(24);
            upstream = new ComboBox { DropDownStyle = ComboBoxStyle.DropDownList, FlatStyle = FlatStyle.Flat, BackColor = Theme.Panel2, ForeColor = Theme.Text, Width = Theme.D(260), Location = new Point(x, y) };
            upstream.Items.AddRange(Upstreams.Names);
            upstream.SelectedIndex = Math.Max(0, Array.IndexOf(Upstreams.Ids, st.Upstream));
            upstream.SelectedIndexChanged += (s, e) => { st.Upstream = Upstreams.Ids[upstream.SelectedIndex]; srv.Upstream = st.Upstream; srv.ClearCache(); SaveSettings(); };
            sc.Controls.Add(upstream); y += Theme.D(40);
            autostart = new CheckBox { Text = "Start with Windows (quietly, in the tray)", Checked = st.Autostart, ForeColor = Theme.Text, AutoSize = true, Location = new Point(x, y) };
            autostart.CheckedChanged += (s, e) => { st.Autostart = autostart.Checked; SaveSettings(); bool on = st.Autostart; Task.Run(() => Autostart.Set(on)); };
            sc.Controls.Add(autostart); y += Theme.D(46);

            var h4 = L("Housekeeping", 12f, Theme.Text, true); h4.Location = new Point(x, y); sc.Controls.Add(h4); y += Theme.D(34);
            var reset = Btn("Reset statistics"); reset.Location = new Point(x, y);
            reset.Click += (s, e) => { if (MessageBox.Show(this, "Clear the history, sites and leaderboard? This cannot be undone.", "Plank", MessageBoxButtons.YesNo, MessageBoxIcon.Question) == DialogResult.Yes) { srv.Stats.Reset(); logVersion = -1; RefreshAll(); } };
            var quit = Btn("Put Windows DNS back and quit"); quit.Location = new Point(x + Theme.D(170), y); quit.Click += (s, e) => Quit();
            var folder = Btn("Open data folder"); folder.Location = new Point(x + Theme.D(430), y); folder.Click += (s, e) => Process.Start("explorer.exe", Paths.Dir);
            sc.Controls.Add(reset); sc.Controls.Add(quit); sc.Controls.Add(folder); y += Theme.D(56);
            var about = L("Plank 1.0.1 · MIT License · github.com/Succuby/plank\nBlocklists: HaGeZi DNS Blocklists (github.com/hagezi/dns-blocklists, GPL-3.0), downloaded at runtime.\nOnly DNS names are seen. No page content, no accounts, nothing leaves this PC except the lookups themselves.", 8.5f, Theme.Muted);
            about.Location = new Point(x, y); sc.Controls.Add(about); y += Theme.D(70);
            sc.Controls.Add(new Label { Location = new Point(0, y), Size = new Size(1, Theme.D(10)) });
            p.Controls.Add(sc);
        }

        static List<string> Lines(string t) { return t.Split(new[] { '\r', '\n' }, StringSplitOptions.RemoveEmptyEntries).Select(Blocklist.Clean).Where(s => s.Length > 0).Distinct().ToList(); }
        static string TypeName(int t)
        {
            switch (t) { case 1: return "A"; case 28: return "AAAA"; case 65: return "HTTPS"; case 64: return "SVCB"; case 5: return "CNAME"; case 12: return "PTR"; case 15: return "MX"; case 16: return "TXT"; case 33: return "SRV"; default: return t.ToString(); }
        }

        // -------------------------------------------------------- tray
        void BuildTray()
        {
            var menu = new ContextMenuStrip { BackColor = Theme.Panel, ForeColor = Theme.Text, ShowImageMargin = false, Renderer = new ToolStripProfessionalRenderer(new DarkColors()) };
            trayToggle = new ToolStripMenuItem("Shields up (blocking ads)") { ForeColor = Theme.Text };
            trayToggle.Click += (s, e) => { pauseUntil = DateTime.MinValue; SetShields(!applied); };
            var p10 = new ToolStripMenuItem("Pause 10 minutes") { ForeColor = Theme.Text }; p10.Click += (s, e) => Pause(10);
            var p60 = new ToolStripMenuItem("Pause 1 hour") { ForeColor = Theme.Text }; p60.Click += (s, e) => Pause(60);
            var open = new ToolStripMenuItem("Open Plank") { ForeColor = Theme.Text, Font = Theme.Semi(9f) }; open.Click += (s, e) => ShowMain();
            var quit = new ToolStripMenuItem("Quit (puts Windows DNS back)") { ForeColor = Theme.Text }; quit.Click += (s, e) => Quit();
            menu.Items.AddRange(new ToolStripItem[] { open, new ToolStripSeparator(), trayToggle, p10, p60, new ToolStripSeparator(), quit });
            tray = new NotifyIcon { Icon = Icon, Text = "Plank", ContextMenuStrip = menu, Visible = true };
            tray.MouseClick += (s, e) => { if (e.Button == MouseButtons.Left) ShowMain(); };
        }
        class DarkColors : ProfessionalColorTable
        {
            public override Color MenuItemSelected { get { return Theme.Panel2; } }
            public override Color MenuItemBorder { get { return Theme.Line; } }
            public override Color MenuBorder { get { return Theme.Line; } }
            public override Color ToolStripDropDownBackground { get { return Theme.Panel; } }
            public override Color SeparatorDark { get { return Theme.Line; } }
            public override Color SeparatorLight { get { return Theme.Panel; } }
        }

        public void ShowMain()
        {
            if (!Visible) Show();
            if (WindowState == FormWindowState.Minimized) WindowState = FormWindowState.Normal;
            Activate(); BringToFront();
            RefreshAll();
        }

        protected override void OnFormClosing(FormClosingEventArgs e)
        {
            if (!quitting && e.CloseReason == CloseReason.UserClosing)
            {
                e.Cancel = true; Hide();
                if (!st.TrayHintShown) { st.TrayHintShown = true; SaveSettings(); tray.ShowBalloonTip(5000, "Plank keeps blocking", "Plank is still guarding this PC from the tray. Right-click the icon to pause or quit.", ToolTipIcon.Info); }
                return;
            }
            base.OnFormClosing(e);
        }

        // -------------------------------------------------------- engine control
        void StartEngine()
        {
            srv.Upstream = st.Upstream;
            srv.List.SetUser(st.Allow, st.Block);
            serverUp = srv.Start();
            if (!serverUp)
            {
                if (SystemDns.BackupExists()) Task.Run(() => SystemDns.Restore());
                toggle.Enabled = false;
                if (!startHidden) BeginInvoke((Action)(() => MessageBox.Show(this, srv.Error, "Plank can't start", MessageBoxButtons.OK, MessageBoxIcon.Warning)));
                UpdateState();
                return;
            }
            ReloadList(false);
            if (st.Enabled) SetShields(true);
            else if (SystemDns.BackupExists()) Task.Run(() => SystemDns.Restore());
            if (st.Autostart) Task.Run(() => Autostart.Set(true));
            UpdateState();
        }

        void SetShields(bool on)
        {
            if (!serverUp) return;
            applied = on;
            srv.Active = on;
            if (pauseUntil == DateTime.MinValue) { st.Enabled = on; SaveSettings(); }
            toggle.Set(on, true);
            srv.ClearCache();
            bool v6 = srv.Ipv6Up;
            stateSub.Text = on ? "Pointing Windows at Plank…" : "Putting Windows DNS back…";
            Task.Run(() =>
            {
                try { if (on) SystemDns.Apply(v6); else SystemDns.Restore(); } catch { }
                try { BeginInvoke((Action)UpdateState); } catch { }
            });
            UpdateState();
        }

        void Pause(int minutes)
        {
            pauseUntil = DateTime.Now.AddMinutes(minutes);
            SetShields(false);
            pauseUntil = DateTime.Now.AddMinutes(minutes);
        }

        void ReloadList(bool force)
        {
            updLbl.Text = "Loading the blocklist…";
            var s = st;
            Task.Run(async () =>
            {
                await srv.List.Load(s, force);
                srv.ClearCache();
                SaveSettings();
                try { BeginInvoke((Action)UpdateState); } catch { }
            });
        }
        void RefreshListIfStale()
        {
            DateTime last;
            if (!DateTime.TryParse(st.LastUpdate, out last) || (DateTime.Now - last).TotalHours > 24) ReloadList(false);
        }

        void PickList(int i)
        {
            for (int k = 0; k < listChoices.Length; k++) { listChoices[k].Picked = k == i; listChoices[k].Invalidate(); }
            if (st.List == Lists.Ids[i]) return;
            st.List = Lists.Ids[i]; SaveSettings(); ReloadList(false);
        }

        void ApplyUserLists()
        {
            srv.List.SetUser(st.Allow, st.Block);
            srv.ClearCache(); SystemDns.Flush(); SaveSettings();
            allowBox.Text = string.Join(Environment.NewLine, st.Allow); blockBox.Text = string.Join(Environment.NewLine, st.Block);
            logVersion = -1;
        }
        void AllowDomain(string d)
        {
            if (string.IsNullOrEmpty(d)) return;
            if (MessageBox.Show(this, "Always allow " + d + " and everything under it?\n\nDo this when a site or app broke because Plank stopped this domain.", "Allow domain", MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) return;
            st.Block.Remove(d); if (!st.Allow.Contains(d)) st.Allow.Add(d);
            ApplyUserLists();
        }
        void BlockDomain(string d)
        {
            if (string.IsNullOrEmpty(d)) return;
            st.Allow.Remove(d); if (!st.Block.Contains(d)) st.Block.Add(d);
            ApplyUserLists();
        }
        string LogSel() { return logGrid.CurrentRow != null && logGrid.CurrentRow.Index < logRows.Count ? logRows[logGrid.CurrentRow.Index].Domain : null; }

        readonly object saveLock = new object();
        void SaveSettings() { lock (saveLock) try { Paths.Save("settings.json", st); } catch { } }

        void Quit()
        {
            quitting = true;
            uiTimer.Stop();
            Cursor = Cursors.WaitCursor;
            try { if (applied || SystemDns.BackupExists()) SystemDns.Restore(); } catch { }
            srv.Stats.Save(); SaveSettings(); srv.Stop();
            tray.Visible = false;
            Application.Exit();
        }

        // -------------------------------------------------------- refresh
        void Tick()
        {
            tick++;
            if (pauseUntil != DateTime.MinValue && DateTime.Now >= pauseUntil) { pauseUntil = DateTime.MinValue; SetShields(true); }
            UpdateState();
            if (!Visible) return;
            UpdateCards();
            int page = tabs.Selected;
            if (page == 3) RefreshLog();
            else if (tick % 5 == 0) { if (page == 0) RefreshDashboard(); else if (page == 1) RefreshSites(); else if (page == 2) RefreshBoards(); }
        }

        void UpdateState()
        {
            string s, sub;
            if (!serverUp) { s = "Can't start"; sub = "Port 53 is busy, see Settings"; }
            else if (pauseUntil > DateTime.Now) { var left = pauseUntil - DateTime.Now; s = "Paused"; sub = "Shields back up in " + (left.TotalMinutes >= 1 ? ((int)Math.Ceiling(left.TotalMinutes)) + " min" : ((int)left.TotalSeconds) + " s"); }
            else if (applied) { s = "Shields up"; sub = "Ads are walking the plank on this whole PC"; }
            else { s = "Shields down"; sub = "Ads get through. Flip the switch to stop them."; }
            if (stateLbl.Text != s) { stateLbl.Text = s; stateLbl.ForeColor = applied ? Theme.Cyan : pauseUntil > DateTime.Now ? Theme.Amber : Theme.Muted; }
            if (stateSub.Text != sub && !stateSub.Text.EndsWith("…") || stateSub.Text.EndsWith("…") && tick % 2 == 0) stateSub.Text = sub;
            string pl = pauseUntil > DateTime.Now ? "Resume now" : "Pause 10 min";
            if (pauseLink.Text != pl) { pauseLink.Text = pl; pauseLink.Left = toggle.Left - Theme.D(16) - pauseLink.Width; }
            pauseLink.Visible = serverUp && (applied || pauseUntil > DateTime.Now);
            if (toggle.On != applied) toggle.Set(applied, true);
            string upd = srv.List.Status + (st.LastUpdate.Length > 0 ? "  ·  updated " + st.LastUpdate : "") + "  ·  " + Lists.Name(st.List) + (st.Threats ? " + Scam Guard" : "");
            if (updLbl.Text != upd) updLbl.Text = upd;
            trayToggle.Checked = applied;
            string tip = "Plank - " + s + " · " + Theme.N(srv.Stats.Day(1, 0)) + " ads today";
            tray.Text = tip.Length > 63 ? tip.Substring(0, 63) : tip;
        }

        void UpdateCards()
        {
            long q = srv.Stats.Day(0, 0), b = srv.Stats.Day(1, 0);
            long yb = srv.Stats.Day(1, 1);
            cToday.Set(Theme.N(b), yb > 0 ? "Yesterday: " + Theme.N(yb) : "Since midnight");
            long allB; string since;
            lock (srv.Stats.Lock) { allB = srv.Stats.D.TotalBlocked; since = srv.Stats.D.Since; }
            cAll.Set(Theme.N(allB), "Since " + since);
            cQueries.Set(Theme.N(q), "Every name any app looked up");
            cRate.Set(q > 0 ? (100.0 * b / q).ToString("0.0") + " %" : "0 %", "of today's lookups were ads or trackers");
        }

        void RefreshAll() { UpdateCards(); RefreshDashboard(); RefreshSites(); RefreshBoards(); logVersion = -1; RefreshLog(); UpdateState(); }

        void ShowPage(int i)
        {
            for (int k = 0; k < pages.Length; k++) pages[k].Visible = k == i;
            if (i == 0) RefreshDashboard(); else if (i == 1) RefreshSites(); else if (i == 2) RefreshBoards(); else if (i == 3) { logVersion = -1; RefreshLog(); }
        }

        void RefreshDashboard()
        {
            RefreshChart();
            dashSites.SetData(srv.Stats.Top(true, 0, 12));
            dashDomains.SetData(srv.Stats.Top(false, 0, 12));
        }

        void RefreshChart()
        {
            var now = DateTime.Now;
            if (chartRange.Selected == 0)
            {
                var l = new string[24]; var t = new long[24]; var b = new long[24];
                var h0 = new DateTime(now.Year, now.Month, now.Day, now.Hour, 0, 0).AddHours(-23);
                for (int i = 0; i < 24; i++) { var h = h0.AddHours(i); var v = srv.Stats.Hour(h); l[i] = h.ToString("HH:00"); t[i] = v[0]; b[i] = v[1]; }
                chart.SetData(l, t, b, "History, last 24 hours");
            }
            else
            {
                int n = chartRange.Selected == 1 ? 7 : 30;
                var l = new string[n]; var t = new long[n]; var b = new long[n];
                for (int i = 0; i < n; i++) { int ago = n - 1 - i; l[i] = now.AddDays(-ago).ToString(n == 7 ? "ddd d" : "d MMM"); t[i] = srv.Stats.Day(0, ago); b[i] = srv.Stats.Day(1, ago); }
                chart.SetData(l, t, b, "History, last " + n + " days");
            }
        }

        void RefreshSites()
        {
            string keep = sitesGrid.CurrentRow != null ? sitesGrid.CurrentRow.Cells[0].Value as string : null;
            var top = srv.Stats.Top(true, sitesRange.Selected, 400);
            sitesGrid.SuspendLayout();
            sitesGrid.Rows.Clear();
            foreach (var kv in top)
            {
                var doms = string.Join(", ", srv.Stats.SiteTop(kv.Key, 3).Select(d => d.Key));
                sitesGrid.Rows.Add(kv.Key, Theme.N(kv.Value), doms);
            }
            sitesGrid.ResumeLayout();
            if (keep != null) SelectSite(keep, false);
            else if (sitesGrid.Rows.Count > 0) { sitesGrid.ClearSelection(); siteDomGrid.Rows.Clear(); siteHead.Text = "Pick a site to see what was stopped there."; }
        }

        void SelectSite(string site, bool refresh = true)
        {
            if (refresh && sitesRange.Selected != 2 && !srv.Stats.Top(true, sitesRange.Selected, 400).Any(kv => kv.Key == site)) { sitesRange.Selected = 2; sitesRange.Invalidate(); RefreshSites(); }
            foreach (DataGridViewRow r in sitesGrid.Rows)
                if ((string)r.Cells[0].Value == site) { sitesGrid.CurrentCell = r.Cells[0]; r.Selected = true; sitesGrid.FirstDisplayedScrollingRowIndex = Math.Max(0, r.Index - 3); break; }
            RefreshSiteDetail();
        }

        void RefreshSiteDetail()
        {
            if (sitesGrid.CurrentRow == null || !sitesGrid.CurrentRow.Selected) return;
            string site = sitesGrid.CurrentRow.Cells[0].Value as string;
            if (site == null) return;
            string last = srv.Stats.LastSeen(site);
            siteHead.Text = site + (last.Length > 0 && site != Stats.Background ? "   ·   last visit " + last : "");
            siteDomGrid.Rows.Clear();
            foreach (var kv in srv.Stats.SiteTop(site, 200)) siteDomGrid.Rows.Add(kv.Key, Theme.N(kv.Value));
        }

        void RefreshBoards()
        {
            lbDomains.SetData(srv.Stats.Top(false, lbRange.Selected, 30));
            lbSites.SetData(srv.Stats.Top(true, lbRange.Selected, 30).Where(kv => kv.Key != Stats.Background).ToList());
        }

        void RefreshLog()
        {
            if (logGrid.Focused && logGrid.SelectedRows.Count > 0 && logVersion >= 0) return;
            long v; lock (srv.Stats.Lock) v = srv.Stats.Version;
            if (v == logVersion) return;
            logVersion = v;
            string q = search.Text.Trim().ToLowerInvariant();
            var rows = srv.Stats.Recent(3000).Where(r => (!onlyBlocked.Checked || r.Verdict != 0) && (q.Length == 0 || r.Domain.Contains(q))).Take(800).ToList();
            logRows = rows;
            logGrid.RowCount = 0;
            logGrid.RowCount = rows.Count;
            logGrid.ClearSelection();
            logGrid.Invalidate();
        }
    }

    static class Program
    {
        [STAThread]
        static void Main(string[] args)
        {
            if (args.Contains("--restore")) { SystemDns.Restore(); return; }
            // --preview <dataDir> [--shot <outDir>]: try the UI on port 5399 without touching Windows (for development)
            int pv = Array.IndexOf(args, "--preview");
            if (pv >= 0 && pv + 1 < args.Length) { SystemDns.Preview = true; Server.Port = 5399; Paths.Dir = args[pv + 1]; }
            int sh = Array.IndexOf(args, "--shot");
            if (sh >= 0 && sh + 1 < args.Length && SystemDns.Preview) MainForm.ShotDir = args[sh + 1];
            bool created;
            var mutex = new Mutex(true, SystemDns.Preview ? "Local\\PlankPreview" : "Global\\PlankAdBlocker", out created);
            EventWaitHandle showEvt;
            try { showEvt = new EventWaitHandle(false, EventResetMode.AutoReset, SystemDns.Preview ? "Local\\PlankPreviewShow" : "Global\\PlankAdBlockerShow"); }
            catch { showEvt = new EventWaitHandle(false, EventResetMode.AutoReset); }
            if (!created) { showEvt.Set(); return; }
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            var form = new MainForm(args.Contains("--tray"));
            var waiter = new Thread(() => { while (true) { showEvt.WaitOne(); try { form.BeginInvoke((Action)form.ShowMain); } catch { } } }) { IsBackground = true };
            waiter.Start();
            Application.Run(form);
            GC.KeepAlive(mutex);
        }
    }
}
