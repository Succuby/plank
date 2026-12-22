package quest.bootybay.plank;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// The Windows Plank look, drawn by hand for Android: same colours, cards, pills, chart and boards.
final class Ui {
    private Ui() {}

    // ------------------------------------------------------------ theme
    static final int BG = 0xFF060D1B, PANEL = 0xFF0C172B, PANEL2 = 0xFF12213C, LINE = 0xFF20365A, CYAN = 0xFF00E5FF, TEAL = 0xFF00B8A0,
            AMBER = 0xFFFFB547, RED = 0xFFFF5D6C, TEXT = 0xFFE8E2D0, MUTED = 0xFF8FA3BF, GOLD = 0xFFFFC846, SILVER = 0xFFC8D2DE,
            BRONZE = 0xFFCD7F46, ALT = 0xFF0E1A30, BAR = 0xFF2E5482, HOVER = 0xFF0F1C34, GRID = 0xFF1A2C4A;
    static float d = 1, sd = 1;
    static final Typeface REG = Typeface.create("sans-serif", Typeface.NORMAL), SEMI = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    static void init(Context c) {
        DisplayMetrics m = c.getResources().getDisplayMetrics();
        d = m.density;
        sd = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1, m);
    }
    static int dp(float v) { return Math.round(v * d); }
    static float sp(float v) { return v * sd; }

    static TextPaint text(float spSize, int color, boolean semi) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(sp(spSize)); p.setColor(color); p.setTypeface(semi ? SEMI : REG);
        return p;
    }
    static Paint fill(int c) { Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); p.setColor(c); return p; }
    static Paint stroke(int c, float wdp) { Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); p.setColor(c); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(wdp)); return p; }
    static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255, br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return 0xFF000000 | ((int) (ar + (br - ar) * t) << 16) | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }
    static String n(long v) { return String.format(Locale.getDefault(), "%,d", v); }
    static String fit(String s, TextPaint p, float w) { return w <= 0 ? "" : TextUtils.ellipsize(s == null ? "" : s, p, w, TextUtils.TruncateAt.END).toString(); }
    static float base(TextPaint p, float top) { return top - p.ascent(); }
    static GradientDrawable box(int fillC, int strokeC, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fillC); g.setCornerRadius(dp(radius));
        if (strokeC != 0) g.setStroke(Math.max(1, dp(1)), strokeC);
        return g;
    }
    static void panel(Canvas c, float w, float h) {
        RectF r = new RectF(dp(0.5f), dp(0.5f), w - dp(0.5f), h - dp(0.5f));
        c.drawRoundRect(r, dp(12), dp(12), fill(PANEL));
        c.drawRoundRect(r, dp(12), dp(12), stroke(LINE, 1));
    }

    static TextView label(Context c, String s, float spSize, int color, boolean semi) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextColor(color); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, spSize); t.setTypeface(semi ? SEMI : REG);
        return t;
    }
    static TextView button(Context c, String s, boolean primary) {
        TextView b = label(c, s, 14, primary ? BG : TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        b.setBackground(box(primary ? CYAN : PANEL2, primary ? CYAN : LINE, 8));
        b.setClickable(true); b.setFocusable(true);
        b.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) v.setAlpha(0.7f);
            else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) v.setAlpha(1f);
            return false;
        });
        return b;
    }
    static EditText edit(Context c, String hint, boolean multi) {
        EditText e = new EditText(c);
        e.setTextColor(TEXT); e.setHintTextColor(0xFF5D7290); e.setHint(hint);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        e.setBackground(box(PANEL2, LINE, 6));
        e.setPadding(dp(10), dp(8), dp(10), dp(8));
        if (multi) { e.setSingleLine(false); e.setGravity(Gravity.TOP | Gravity.START); e.setMinLines(5); e.setMaxLines(9); e.setVerticalScrollBarEnabled(true); }
        else e.setSingleLine(true);
        return e;
    }
    static CheckBox check(Context c, String s, boolean on) {
        CheckBox b = new CheckBox(c);
        b.setText(s); b.setChecked(on); b.setTextColor(TEXT); b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setButtonTintList(ColorStateList.valueOf(CYAN));
        return b;
    }

    interface Pick { void on(int i); }
    interface PickKey { void on(String key); }

    // ------------------------------------------------------------ the big switch
    static final class ToggleView extends View {
        boolean on; float pos; Runnable onToggle;
        private ValueAnimator anim;
        ToggleView(Context c) { super(c); setClickable(true); setFocusable(true); setContentDescription("Shields on or off"); }
        void set(boolean v, boolean animate) {
            on = v;
            if (anim != null) anim.cancel();
            if (!animate) { pos = v ? 1 : 0; invalidate(); return; }
            anim = ValueAnimator.ofFloat(pos, v ? 1 : 0);
            anim.setDuration(180);
            anim.addUpdateListener(a -> { pos = (float) a.getAnimatedValue(); invalidate(); });
            anim.start();
        }
        @Override public boolean performClick() {
            super.performClick();
            if (!isEnabled()) return true;
            set(!on, true);
            if (onToggle != null) onToggle.run();
            return true;
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_UP) performClick();
            return true;
        }
        @Override protected void onDraw(Canvas c) {
            RectF r = new RectF(dp(2), dp(2), getWidth() - dp(3), getHeight() - dp(3));
            float h = r.height();
            int offC = isEnabled() ? 0xFF2C3C58 : 0xFF1E2634;
            Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);
            g.setShader(new LinearGradient(r.left, 0, r.right, 0, mix(offC, TEAL, pos), mix(offC, CYAN, pos), Shader.TileMode.CLAMP));
            c.drawRoundRect(r, h / 2, h / 2, g);
            TextPaint tp = text(15, pos > 0.5f ? BG : MUTED, true);
            String txt = pos > 0.5f ? "ON" : "OFF";
            float tw = tp.measureText(txt);
            float x = pos > 0.5f ? r.left + h * 0.42f : r.right - h * 0.42f - tw;
            c.drawText(txt, x, r.centerY() - (tp.ascent() + tp.descent()) / 2, tp);
            float k = h - dp(8), kx = r.left + dp(4) + (r.width() - k - dp(8)) * pos;
            c.drawOval(new RectF(kx + 1, r.top + dp(6), kx + 1 + k, r.top + dp(6) + k), fill(0x46000000));
            c.drawOval(new RectF(kx, r.top + dp(4), kx + k, r.top + dp(4) + k), fill(isEnabled() ? TEXT : MUTED));
            Paint m = stroke(pos > 0.5f ? TEAL : MUTED, 2.6f);
            m.setStrokeCap(Paint.Cap.ROUND); m.setStrokeJoin(Paint.Join.ROUND);
            float cx = kx + k / 2, cy = r.top + dp(4) + k / 2;
            if (pos > 0.5f) {
                android.graphics.Path p = new android.graphics.Path();
                p.moveTo(cx - k * .2f, cy); p.lineTo(cx - k * .05f, cy + k * .15f); p.lineTo(cx + k * .22f, cy - k * .15f);
                c.drawPath(p, m);
            } else c.drawLine(cx - k * .18f, cy, cx + k * .18f, cy, m);
        }
    }

    // ------------------------------------------------------------ number card
    static final class StatCard extends View {
        String title = "", value = "0", sub = ""; int accent = CYAN;
        StatCard(Context c, String t, int a) { super(c); title = t; accent = a; }
        void set(String v, String s) { if (v.equals(value) && s.equals(sub)) return; value = v; sub = s; invalidate(); }
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), dp(104)); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            panel(c, w, h);
            c.drawRect(dp(14), dp(14), dp(40), dp(17), fill(accent));
            TextPaint t = text(12, MUTED, false);
            c.drawText(fit(title, t, w - dp(24)), dp(12), base(t, dp(24)), t);
            TextPaint v = text(24, TEXT, true);
            c.drawText(fit(value, v, w - dp(20)), dp(11), base(v, dp(42)), v);
            TextPaint s = text(11, MUTED, false);
            c.drawText(fit(sub, s, w - dp(24)), dp(12), h - dp(12), s);
        }
    }

    // ------------------------------------------------------------ pill / tab selector
    static final class Pills extends View {
        String[] items; int selected; final boolean tabs; Pick onPick;
        private RectF[] boxes = new RectF[0];
        Pills(Context c, String[] items, boolean tabs) { super(c); this.items = items; this.tabs = tabs; }
        private TextPaint tp(boolean sel) { return tabs ? text(14, sel ? TEXT : MUTED, true) : text(12.5f, sel ? BG : TEXT, false); }
        private void layoutBoxes() {
            boxes = new RectF[items.length];
            float x = 0;
            for (int i = 0; i < items.length; i++) {
                float w = tp(false).measureText(items[i]) + dp(tabs ? 26 : 24);
                boxes[i] = new RectF(x, 0, x + w, getHeight() - 1);
                x += w + dp(tabs ? 4 : 6);
            }
        }
        @Override protected void onMeasure(int ws, int hs) {
            float x = 0;
            for (String s : items) x += tp(false).measureText(s) + dp(tabs ? 30 : 30);
            setMeasuredDimension(Math.round(x), dp(tabs ? 44 : 32));
        }
        void select(int i) { if (i != selected) { selected = i; invalidate(); } }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_UP) {
                layoutBoxes();
                for (int i = 0; i < boxes.length; i++)
                    if (boxes[i].contains(e.getX(), Math.min(e.getY(), getHeight() - 2)) && i != selected) {
                        selected = i; invalidate();
                        if (onPick != null) onPick.on(i);
                        break;
                    }
            }
            return true;
        }
        @Override protected void onDraw(Canvas c) {
            layoutBoxes();
            for (int i = 0; i < items.length; i++) {
                RectF r = boxes[i]; boolean sel = i == selected;
                if (tabs) {
                    if (sel) {
                        c.drawRoundRect(r, dp(8), dp(8), fill(PANEL2));
                        c.drawRect(r.left + dp(12), r.bottom - dp(3), r.right - dp(12), r.bottom, fill(CYAN));
                    }
                } else {
                    RectF rr = new RectF(r.left + 1, r.top + 1, r.right - 1, r.bottom - 1);
                    c.drawRoundRect(rr, rr.height() / 2, rr.height() / 2, fill(sel ? CYAN : PANEL));
                    c.drawRoundRect(rr, rr.height() / 2, rr.height() / 2, stroke(sel ? CYAN : LINE, 1));
                }
                TextPaint t = tp(sel);
                c.drawText(items[i], r.centerX() - t.measureText(items[i]) / 2, r.centerY() - (t.ascent() + t.descent()) / 2, t);
            }
        }
    }

    // ------------------------------------------------------------ history chart
    static final class ChartView extends View {
        String[] labels = new String[0]; long[] total = new long[0], blocked = new long[0]; String caption = "";
        private int hover = -1;
        ChartView(Context c) { super(c); }
        void setData(String[] l, long[] t, long[] b, String cap) { labels = l; total = t; blocked = b; caption = cap; if (hover >= l.length) hover = -1; invalidate(); }
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), dp(310)); }
        private RectF plot() { return new RectF(dp(46), dp(118), getWidth() - dp(14), getHeight() - dp(34)); }
        @Override public boolean onTouchEvent(MotionEvent e) {
            RectF p = plot(); int n = labels.length;
            if (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_MOVE) {
                int h = -1;
                if (n > 0 && e.getX() >= p.left && e.getX() <= p.right && e.getY() >= p.top - dp(20) && e.getY() <= p.bottom + dp(20))
                    h = Math.min(n - 1, Math.max(0, (int) ((e.getX() - p.left) / (p.width() / n))));
                if (h != hover) { hover = h; invalidate(); }
            }
            return true;
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), hh = getHeight();
            panel(c, w, hh);
            TextPaint cap = text(15, TEXT, true);
            c.drawText(fit(caption, cap, w - dp(32)), dp(16), base(cap, dp(14)), cap);
            TextPaint lg = text(11.5f, MUTED, false);
            float ly = dp(90);
            c.drawRect(dp(16), ly, dp(26), ly + dp(10), fill(AMBER));
            c.drawText("Ads sunk", dp(30), ly + dp(9), lg);
            float lx2 = dp(30) + lg.measureText("Ads sunk") + dp(16);
            c.drawRect(lx2, ly, lx2 + dp(10), ly + dp(10), fill(BAR));
            c.drawText("Lookups let through", lx2 + dp(14), ly + dp(9), lg);
            RectF p = plot(); int n = labels.length;
            if (n == 0) return;
            long max = 10; for (long v : total) max = Math.max(max, v);
            long step = niceStep(max / 4.0), top = ((max + step - 1) / step) * step;
            TextPaint tb = text(10.5f, MUTED, false);
            Paint gl = stroke(GRID, 1);
            for (long v = 0; v <= top; v += step) {
                float y = p.bottom - p.height() * v / top;
                c.drawLine(p.left, y, p.right, y, gl);
                String s = shortN(v);
                c.drawText(s, p.left - tb.measureText(s) - dp(6), y - (tb.ascent() + tb.descent()) / 2, tb);
            }
            float bw = p.width() / n;
            int every = Math.max(1, (int) Math.ceil(n / (p.width() / dp(48))));
            for (int i = 0; i < n; i++) {
                float x = p.left + i * bw, bwid = Math.max(1, bw * 0.68f), x0 = x + (bw - bwid) / 2;
                float ht = p.height() * total[i] / top, hb = p.height() * blocked[i] / top;
                if (i == hover) c.drawRect(x, p.top, x + bw, p.bottom, fill(0x16FFFFFF));
                if (ht - hb > 0) c.drawRect(x0, p.bottom - ht, x0 + bwid, p.bottom - hb, fill(BAR));
                if (hb > 0) {
                    Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);
                    g.setShader(new LinearGradient(0, p.bottom - hb, 0, p.bottom, AMBER, 0xFFFF783C, Shader.TileMode.CLAMP));
                    c.drawRect(x0, p.bottom - hb, x0 + bwid, p.bottom, g);
                }
                if (i % every == 0) c.drawText(labels[i], x + bw / 2 - tb.measureText(labels[i]) / 2, p.bottom + dp(18), tb);
            }
            if (hover >= 0 && hover < n) {
                String[] tip = { labels[hover], n(blocked[hover]) + " ads sunk", n(total[hover]) + " lookups" };
                TextPaint tf = text(12, TEXT, false);
                float tw = 0; for (String s : tip) tw = Math.max(tw, tf.measureText(s));
                float lh = tf.getFontSpacing(), th = lh * 3 + dp(12);
                float tx = Math.min(p.left + hover * bw + bw + dp(6), w - tw - dp(30)), ty = p.top + dp(4);
                if (tx < dp(8)) tx = dp(8);
                RectF tr = new RectF(tx, ty, tx + tw + dp(16), ty + th);
                c.drawRoundRect(tr, dp(6), dp(6), fill(0xF012213C));
                c.drawRoundRect(tr, dp(6), dp(6), stroke(CYAN, 1));
                for (int i = 0; i < 3; i++) c.drawText(tip[i], tx + dp(8), base(tf, ty + dp(6) + i * lh), tf);
            }
        }
        static long niceStep(double raw) {
            double m = Math.pow(10, Math.floor(Math.log10(Math.max(1, raw)))); double r = raw / m;
            return (long) Math.max(1, (r <= 1 ? 1 : r <= 2 ? 2 : r <= 5 ? 5 : 10) * m);
        }
        static String shortN(long v) {
            return v >= 1000000 ? String.format(Locale.getDefault(), "%.1fM", v / 1e6) : v >= 10000 ? String.format(Locale.getDefault(), "%.1fk", v / 1e3) : n(v);
        }
    }

    // ------------------------------------------------------------ ranked list (leaderboard)
    static final class Board extends View {
        String caption, empty = "Nothing yet. Use your phone a little and come back.";
        List<Stats.KV> items = new ArrayList<>(); PickKey onPick;
        private int pressed = -1;
        Board(Context c, String cap) { super(c); caption = cap; }
        void setData(List<Stats.KV> l) {
            boolean sizeChanged = l.size() != items.size();
            items = l;
            if (sizeChanged) requestLayout();
            invalidate();
        }
        private float rowH() { return dp(42); }
        @Override protected void onMeasure(int w, int h) {
            int rows = items.size();
            setMeasuredDimension(MeasureSpec.getSize(w), rows == 0 ? dp(112) : dp(54) + Math.round(rows * rowH()) + dp(6));
        }
        private int rowAt(float y) { int i = (int) ((y - dp(54)) / rowH()); return y >= dp(54) && i < items.size() ? i : -1; }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (onPick == null) return false;
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN: pressed = rowAt(e.getY()); invalidate(); return true;
                case MotionEvent.ACTION_UP:
                    int r = rowAt(e.getY());
                    if (r >= 0 && r == pressed) { playSoundEffect(android.view.SoundEffectConstants.CLICK); onPick.on(items.get(r).k); }
                    pressed = -1; invalidate(); return true;
                case MotionEvent.ACTION_CANCEL: pressed = -1; invalidate(); return true;
            }
            return true;
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            panel(c, w, h);
            TextPaint cap = text(15, TEXT, true);
            c.drawText(fit(caption, cap, w - dp(32)), dp(16), base(cap, dp(14)), cap);
            if (items.isEmpty()) {
                TextPaint e = text(13, MUTED, false);
                StaticLayout sl = new StaticLayout(empty, e, (int) (w - dp(32)), Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false);
                c.save(); c.translate(dp(16), dp(56)); sl.draw(c); c.restore();
                return;
            }
            long max = Math.max(1, items.get(0).v);
            TextPaint f = text(13, TEXT, false), fb = text(13, AMBER, true), fr = text(11.5f, BG, true);
            float x = dp(14), rw = w - dp(28), dd = dp(24);
            for (int i = 0; i < items.size(); i++) {
                float y = dp(54) + i * rowH();
                if (i == pressed) c.drawRoundRect(new RectF(x - dp(4), y, x + rw + dp(4), y + rowH() - dp(2)), dp(6), dp(6), fill(PANEL2));
                int medal = i == 0 ? GOLD : i == 1 ? SILVER : i == 2 ? BRONZE : LINE;
                c.drawOval(new RectF(x, y + dp(6), x + dd, y + dp(6) + dd), fill(medal));
                fr.setColor(i < 3 ? BG : TEXT);
                String num = String.valueOf(i + 1);
                c.drawText(num, x + dd / 2 - fr.measureText(num) / 2, y + dp(6) + dd / 2 - (fr.ascent() + fr.descent()) / 2, fr);
                String count = n(items.get(i).v);
                float cw = fb.measureText(count);
                float tx = x + dd + dp(10), tw = rw - dd - dp(14) - cw;
                c.drawText(fit(items.get(i).k, f, tw), tx, base(f, y + dp(4)), f);
                c.drawText(count, x + rw - cw, base(fb, y + dp(4)), fb);
                float full = rw - dd - dp(10), bwid = Math.max(dp(3), full * items.get(i).v / max);
                c.drawRect(tx, y + dp(27), tx + full, y + dp(32), fill(PANEL2));
                Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);
                g.setShader(new LinearGradient(tx, 0, tx + bwid + 1, 0, TEAL, CYAN, Shader.TileMode.CLAMP));
                c.drawRect(tx, y + dp(27), tx + bwid, y + dp(32), g);
            }
        }
    }

    // ------------------------------------------------------------ setting choice card
    static final class ChoiceView extends View {
        String title, info; boolean picked, star; Runnable onPick;
        private StaticLayout infoL; private int infoW = -1;
        ChoiceView(Context c, String t, String i, boolean star) { super(c); title = t; info = i; this.star = star; setClickable(true); }
        private StaticLayout lay(int w) {
            int iw = Math.max(dp(80), w - dp(16) - dp(14) - dp(10) - dp(16));
            if (infoL == null || infoW != iw) { infoL = new StaticLayout(info, text(12.5f, MUTED, false), iw, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false); infoW = iw; }
            return infoL;
        }
        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws);
            setMeasuredDimension(w, dp(38) + lay(w).getHeight() + dp(12));
        }
        @Override public boolean performClick() { super.performClick(); if (onPick != null) onPick.run(); return true; }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) { setAlpha(0.85f); return true; }
            if (e.getAction() == MotionEvent.ACTION_UP) { setAlpha(1f); performClick(); return true; }
            if (e.getAction() == MotionEvent.ACTION_CANCEL) setAlpha(1f);
            return true;
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            RectF r = new RectF(dp(1), dp(1), w - dp(1), h - dp(1));
            c.drawRoundRect(r, dp(10), dp(10), fill(picked ? PANEL2 : PANEL));
            c.drawRoundRect(r, dp(10), dp(10), stroke(picked ? CYAN : LINE, picked ? 2 : 1));
            float cs = dp(16), cx = dp(14), cy = dp(14);
            c.drawOval(new RectF(cx, cy, cx + cs, cy + cs), stroke(picked ? CYAN : MUTED, 2));
            if (picked) c.drawOval(new RectF(cx + dp(4), cy + dp(4), cx + cs - dp(4), cy + cs - dp(4)), fill(CYAN));
            TextPaint t = text(14, TEXT, true);
            float tx = cx + cs + dp(10);
            c.drawText(title, tx, base(t, dp(11)), t);
            if (star) { TextPaint s = text(12, GOLD, true); c.drawText("  ★ captain's pick", tx + t.measureText(title), base(t, dp(11)) , s); }
            c.save(); c.translate(tx, dp(36)); lay((int) w).draw(c); c.restore();
        }
    }

    // ------------------------------------------------------------ table (sites, ad servers, live log)
    interface Colorer { int color(int row, int col); }

    static final class Table extends View {
        final String[] heads; final float[] weights; final boolean[] right;
        List<String[]> rows = new ArrayList<>(); int selected = -1; Pick onPick; Colorer colorer; String empty = "";
        private int pressed = -1;
        Table(Context c, String[] heads, float[] weights, boolean[] right) { super(c); this.heads = heads; this.weights = weights; this.right = right; }
        void setRows(List<String[]> r) { boolean ch = r.size() != rows.size(); rows = r; if (selected >= r.size()) selected = -1; if (ch) requestLayout(); invalidate(); }
        private float rowH() { return dp(40); }
        @Override protected void onMeasure(int ws, int hs) {
            int body = rows.isEmpty() ? dp(56) : Math.round(rows.size() * rowH());
            setMeasuredDimension(MeasureSpec.getSize(ws), dp(36) + body + dp(4));
        }
        private int rowAt(float y) { int i = (int) ((y - dp(36)) / rowH()); return y >= dp(36) && i < rows.size() ? i : -1; }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (onPick == null) return false;
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN: pressed = rowAt(e.getY()); invalidate(); return true;
                case MotionEvent.ACTION_UP:
                    int r = rowAt(e.getY());
                    if (r >= 0 && r == pressed) { selected = r; playSoundEffect(android.view.SoundEffectConstants.CLICK); onPick.on(r); }
                    pressed = -1; invalidate(); return true;
                case MotionEvent.ACTION_CANCEL: pressed = -1; invalidate(); return true;
            }
            return true;
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            RectF r = new RectF(dp(0.5f), dp(0.5f), w - dp(0.5f), h - dp(0.5f));
            c.drawRoundRect(r, dp(10), dp(10), fill(PANEL));
            c.save();
            android.graphics.Path clip = new android.graphics.Path(); clip.addRoundRect(r, dp(10), dp(10), android.graphics.Path.Direction.CW); c.clipPath(clip);
            c.drawRect(0, 0, w, dp(36), fill(BG));
            float tot = 0; for (float x : weights) tot += x;
            float[] xs = new float[weights.length + 1];
            float pad = dp(8), x0 = dp(4);
            xs[0] = x0;
            for (int i = 0; i < weights.length; i++) xs[i + 1] = xs[i] + (w - dp(8)) * weights[i] / tot;
            TextPaint hp = text(12, MUTED, true);
            for (int i = 0; i < heads.length; i++) {
                float cw = xs[i + 1] - xs[i] - pad * 2;
                String s = fit(heads[i], hp, cw);
                float tx = right[i] ? xs[i + 1] - pad - hp.measureText(s) : xs[i] + pad;
                c.drawText(s, tx, dp(18) - (hp.ascent() + hp.descent()) / 2, hp);
            }
            if (rows.isEmpty()) {
                TextPaint e = text(13, MUTED, false);
                c.drawText(fit(empty, e, w - dp(32)), dp(16), dp(36) + dp(28) - (e.ascent() + e.descent()) / 2, e);
                c.restore();
                c.drawRoundRect(r, dp(10), dp(10), stroke(LINE, 1));
                return;
            }
            Rect clipB = c.getClipBounds();
            TextPaint tp = text(13, TEXT, false);
            Paint line = fill(LINE);
            for (int i = 0; i < rows.size(); i++) {
                float y = dp(36) + i * rowH();
                if (y + rowH() < clipB.top || y > clipB.bottom) continue;
                int bg = i == pressed ? HOVER : i == selected ? PANEL2 : (i % 2 == 1 ? ALT : PANEL);
                c.drawRect(0, y, w, y + rowH(), fill(bg));
                c.drawRect(0, y + rowH() - 1, w, y + rowH(), line);
                String[] row = rows.get(i);
                for (int k = 0; k < heads.length && k < row.length; k++) {
                    int col = colorer != null ? colorer.color(i, k) : 0;
                    tp.setColor(col != 0 ? col : (i == selected ? CYAN : TEXT));
                    float cw = xs[k + 1] - xs[k] - pad * 2;
                    String s = fit(row[k], tp, cw);
                    float tx = right[k] ? xs[k + 1] - pad - tp.measureText(s) : xs[k] + pad;
                    c.drawText(s, tx, y + rowH() / 2 - (tp.ascent() + tp.descent()) / 2, tp);
                }
            }
            c.restore();
            c.drawRoundRect(r, dp(10), dp(10), stroke(LINE, 1));
        }
    }
}
