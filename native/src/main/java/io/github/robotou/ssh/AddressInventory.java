package io.github.robotou.ssh;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.json.*;

/** Worker-owned inventory. Missing rows mean unchanged, an empty list clears the cache. */
final class AddressInventory {
    record Entry(String name, InetAddress address) {}
    private static final int MAX_ENTRIES = 256;
    private static final long REFRESH_MS = 60_000L;
    private List<Entry> entries = Collections.emptyList();
    private long token = 0L, lastRequestMs = 0L;
    private boolean requested;

    void legacy(String text) {
        List<Entry> rows=new ArrayList<>();
        for (String line:text.split("\n")) {
            int split=line.indexOf(' ');
            if (split<=0 || split>48 || line.length()>96 || RemoteFiles.unsafe(line)) continue;
            InetAddress ip=parseNumericIp(line.substring(split+1));
            if (ip!=null) rows.add(new Entry(line.substring(0,split),ip));
            if (rows.size()==MAX_ENTRIES) break;
        }
        entries=Collections.unmodifiableList(rows);
    }

    void update(JSONObject metrics) {
        if (metrics == null || !metrics.has("network_addresses") || metrics.isNull("network_addresses")) return;
        if (!(metrics.opt("network_addresses") instanceof JSONArray arr)) {entries=Collections.emptyList();token=0;return;}
        int limit = Math.min(arr.length(), MAX_ENTRIES);
        List<Entry> next = new ArrayList<>(limit);
        List<String[]> rows = new ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            if (!(arr.opt(i) instanceof JSONArray row) || row.length() != 2) continue;
            if (!(row.opt(0) instanceof String name) || !(row.opt(1) instanceof String ip) || name.isEmpty() || name.length() > 48 || RemoteFiles.unsafe(name)) continue;
            InetAddress addr = parseNumericIp(ip); if (addr == null) continue;
            next.add(new Entry(name, addr));
            rows.add(new String[] {name, ip});
        }
        entries = Collections.unmodifiableList(next);
        token = rows.size()==arr.length()?hashRows(rows):0;
    }
    List<Entry> entries() { return entries; }
    String request(long nowMs) {
        if (requested && nowMs - lastRequestMs < REFRESH_MS) return null;
        requested = true;
        lastRequestMs = nowMs;
        return Long.toUnsignedString(token);
    }
    private static long hashRows(List<String[]> rows) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append('['); appendJsonString(sb, rows.get(i)[0]); sb.append(','); appendJsonString(sb, rows.get(i)[1]); sb.append(']');
        }
        sb.append(']');
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            long v = 0L;
            for (int i = 0; i < 8; i++) v = (v << 8) | (d[i] & 0xFFL);
            return v == 0L ? 1L : v;
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    // Names containing control characters have already been discarded. Like serde_json,
    // preserve slashes and UTF-8 verbatim instead of using Android JSONObject.quote.
    private static void appendJsonString(StringBuilder sb,String s) {
        sb.append('"').append(s.replace("\\","\\\\").replace("\"","\\\"")).append('"');
    }

    static InetAddress parseNumericIp(String s) {
        if (s.isEmpty() || s.length() > 45 || s.contains(":::")) return null;
        try {
            if (s.indexOf(':') < 0) { byte[] v4 = parseIpv4(s, 0, s.length()); return v4 == null ? null : InetAddress.getByAddress(v4); }
            int dc = s.indexOf("::");
            if (dc >= 0 && s.indexOf("::", dc + 2) >= 0) return null;
            byte[] left = new byte[16], right = new byte[16], out = new byte[16];
            int lb = parseHextets(s, 0, dc >= 0 ? dc : s.length(), left, dc < 0);
            int rb = dc >= 0 ? parseHextets(s, dc + 2, s.length(), right, true) : 0;
            if (lb < 0 || rb < 0 || (dc >= 0 ? lb + rb > 14 : lb != 16)) return null;
            System.arraycopy(left, 0, out, 0, lb); System.arraycopy(right, 0, out, 16 - rb, rb);
            InetAddress parsed=InetAddress.getByAddress(out);
            return parsed instanceof Inet6Address?parsed:null;
        } catch (UnknownHostException e) { return null; }
    }
    private static int parseHextets(String s, int start, int end, byte[] dst, boolean allowV4) {
        int bytes = 0, i = start;
        while (i < end) {
            int c = s.indexOf(':', i); if (c < 0 || c >= end) c = end;
            if (c == i) return -1;
            int dot = s.indexOf('.', i);
            if (dot >= 0 && dot < c) {
                if (!allowV4 || c != end || bytes + 4 > 16) return -1;
                byte[] v4 = parseIpv4(s, i, c); if (v4 == null) return -1;
                System.arraycopy(v4, 0, dst, bytes, 4); return bytes + 4;
            }
            if (c - i > 4 || bytes + 2 > 16) return -1;
            int val = 0;
            for (int k = i; k < c; k++) {
                char ch = s.charAt(k);
                int d = (ch >= '0' && ch <= '9') ? ch - '0' : (ch >= 'a' && ch <= 'f') ? ch - 'a' + 10 : (ch >= 'A' && ch <= 'F') ? ch - 'A' + 10 : -1;
                if (d < 0) return -1;
                val = (val << 4) | d;
            }
            dst[bytes++] = (byte) (val >>> 8); dst[bytes++] = (byte) val;
            if (c == end) break; if ((i = c + 1) == end) return -1;
        }
        return bytes;
    }
    private static byte[] parseIpv4(String s, int start, int end) {
        byte[] out = new byte[4]; int octets = 0, i = start;
        while (i < end) {
            if (octets == 4) return null;
            int d = s.indexOf('.', i); if (d < 0 || d >= end) d = end;
            int len = d - i;
            if (len < 1 || len > 3 || (len > 1 && s.charAt(i) == '0')) return null;
            int val = 0;
            for (int k = i; k < d; k++) {
                char ch = s.charAt(k); if (ch < '0' || ch > '9') return null;
                val = val * 10 + (ch - '0');
            }
            if (val > 255) return null;
            out[octets++] = (byte) val;
            if (d == end) break; if ((i = d + 1) == end) return null;
        }
        return octets == 4 ? out : null;
    }
}
