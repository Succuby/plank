package quest.bootybay.plank;

// DNS wire helpers (same logic as the Windows Engine.cs).
final class Dns {
    private Dns() {}

    static final class Q { String name; int type; int end; }

    static Q parse(byte[] m, int off, int len) {
        if (len < 17) return null;
        if ((((m[off + 4] & 0xFF) << 8) | (m[off + 5] & 0xFF)) < 1) return null;
        StringBuilder sb = new StringBuilder();
        int p = 12;
        while (true) {
            if (p >= len) return null;
            int l = m[off + p] & 0xFF;
            if (l == 0) { p++; break; }
            if ((l & 0xC0) != 0 || l > 63 || p + 1 + l > len) return null;
            if (sb.length() > 0) sb.append('.');
            for (int i = 0; i < l; i++) { char c = (char) (m[off + p + 1 + i] & 0xFF); sb.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c); }
            p += 1 + l;
        }
        if (p + 4 > len) return null;
        Q q = new Q();
        q.type = ((m[off + p] & 0xFF) << 8) | (m[off + p + 1] & 0xFF);
        q.end = p + 4;
        q.name = sb.toString();
        return q;
    }

    // Max UDP answer size the client accepts (EDNS OPT in the additional section, else 512).
    static int udpSize(byte[] m, int len, int qend) {
        int ar = ((m[10] & 0xFF) << 8) | (m[11] & 0xFF);
        if (ar > 0 && qend + 11 <= len && m[qend] == 0 && m[qend + 1] == 0 && m[qend + 2] == 41)
            return Math.max(512, ((m[qend + 3] & 0xFF) << 8) | (m[qend + 4] & 0xFF));
        return 512;
    }

    private static byte[] head(byte[] q, int qend, int rcode, int ancount) {
        byte[] r = new byte[qend];
        System.arraycopy(q, 0, r, 0, qend);
        r[2] = (byte) (0x80 | (q[2] & 0x79));   // QR, keep opcode + RD
        r[3] = (byte) (0x80 | rcode);            // RA
        r[4] = 0; r[5] = 1; r[6] = 0; r[7] = (byte) ancount;
        r[8] = r[9] = r[10] = r[11] = 0;
        return r;
    }

    static byte[] blocked(byte[] q, int qend, int qtype) {
        int rdlen = qtype == 1 ? 4 : qtype == 28 ? 16 : 0;
        byte[] h = head(q, qend, 0, rdlen > 0 ? 1 : 0);
        if (rdlen == 0) return h;
        byte[] r = new byte[h.length + 12 + rdlen];
        System.arraycopy(h, 0, r, 0, h.length);
        int p = h.length;
        r[p++] = (byte) 0xC0; r[p++] = 12;                       // name -> question
        r[p++] = 0; r[p++] = (byte) qtype; r[p++] = 0; r[p++] = 1;
        r[p++] = 0; r[p++] = 0; r[p++] = 0; r[p++] = 10;          // TTL 10 s, so switching off is quick
        r[p++] = 0; r[p] = (byte) rdlen;                          // 0.0.0.0 / ::
        return r;
    }

    static byte[] rcode(byte[] q, int qend, int rcode) { return head(q, qend, rcode, 0); }

    private static int skipName(byte[] m, int p) {
        while (p < m.length) {
            int l = m[p] & 0xFF;
            if (l == 0) return p + 1;
            if ((l & 0xC0) == 0xC0) return p + 2;
            p += 1 + l;
        }
        return -1;
    }

    static final class Ttl { int[] offs; long min; }

    // Offsets of every TTL field (OPT records excluded) and the smallest TTL.
    static Ttl ttls(byte[] m) {
        try {
            int qd = ((m[4] & 0xFF) << 8) | (m[5] & 0xFF);
            int rr = (((m[6] & 0xFF) << 8) | (m[7] & 0xFF)) + (((m[8] & 0xFF) << 8) | (m[9] & 0xFF)) + (((m[10] & 0xFF) << 8) | (m[11] & 0xFF));
            int p = 12;
            for (int i = 0; i < qd; i++) { p = skipName(m, p); if (p < 0) return null; p += 4; }
            int[] offs = new int[rr]; int n = 0; long min = 3600;
            for (int i = 0; i < rr; i++) {
                p = skipName(m, p);
                if (p < 0 || p + 10 > m.length) return null;
                int type = ((m[p] & 0xFF) << 8) | (m[p + 1] & 0xFF);
                if (type != 41) {
                    offs[n++] = p + 4;
                    long t = ((long) (m[p + 4] & 0xFF) << 24) | ((m[p + 5] & 0xFF) << 16) | ((m[p + 6] & 0xFF) << 8) | (m[p + 7] & 0xFF);
                    if (t < min) min = t;
                }
                p += 10 + (((m[p + 8] & 0xFF) << 8) | (m[p + 9] & 0xFF));
            }
            if (p > m.length) return null;
            Ttl t = new Ttl();
            t.offs = java.util.Arrays.copyOf(offs, n);
            t.min = min;
            return t;
        } catch (RuntimeException e) { return null; }
    }

    static long u32(byte[] m, int o) { return ((long) (m[o] & 0xFF) << 24) | ((m[o + 1] & 0xFF) << 16) | ((m[o + 2] & 0xFF) << 8) | (m[o + 3] & 0xFF); }
    static void put32(byte[] m, int o, long v) { m[o] = (byte) (v >> 24); m[o + 1] = (byte) (v >> 16); m[o + 2] = (byte) (v >> 8); m[o + 3] = (byte) v; }

    static String typeName(int t) {
        switch (t) {
            case 1: return "A"; case 28: return "AAAA"; case 65: return "HTTPS"; case 64: return "SVCB"; case 5: return "CNAME";
            case 12: return "PTR"; case 15: return "MX"; case 16: return "TXT"; case 33: return "SRV"; default: return String.valueOf(t);
        }
    }
}
