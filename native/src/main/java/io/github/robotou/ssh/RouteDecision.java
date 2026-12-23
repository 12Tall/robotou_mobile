package io.github.robotou.ssh;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** 上游自动选线决策：无 IO、无计时；每个实例只属于一个已验证的 SSH 会话。 */
final class RouteDecision {
    private static final int MAX_CANDIDATES = 4;
    private static final int ROUNDS_PER_BATCH = 3;
    private static final int WINS_REQUIRED = 3;
    private static final long MIN_SAVED_MS = 20L;
    private static final long MAX_LATENCY_MS = 60_000L;
    private static final long PREFERENCE_TTL_MS = 11L * 60_000L;
    private static final long NOTIFY_INTERVAL_MS = 24L * 3_600_000L;

    record Win(InetAddress address, long currentMs, long candidateMs) {}

    private final Map<InetAddress, Long> notifiedAt = new HashMap<>();
    private InetAddress streakAddress;
    private int streak;
    private Win preferred;
    private long preferredAt,lastSample;

    // Resolve locally. The remote inventory may only narrow the set of destinations.
    static List<InetAddress> candidates(
            InetAddress peer, List<InetAddress> dns, List<InetAddress> inventory, int round) {
        List<InetAddress> result = new ArrayList<>();
        if (dns == null || inventory == null || !usable(peer)) return result;
        Set<InetAddress> resolved = new HashSet<>(dns);
        if (!resolved.contains(peer)) return result;
        Set<InetAddress> local = new HashSet<>(inventory);
        TreeSet<InetAddress> sorted = new TreeSet<>(RouteDecision::compare);
        for (InetAddress address : resolved) {
            if (usable(address) && !address.equals(peer) && local.contains(address)) {
                sorted.add(address);
            }
        }
        if (sorted.isEmpty()) return result;
        List<InetAddress> all = new ArrayList<>(sorted);
        int from = (int)((long)(round / ROUNDS_PER_BATCH) * MAX_CANDIDATES % all.size());
        for (int i=0;i<Math.min(MAX_CANDIDATES,all.size());i++)
            result.add(all.get((from+i)%all.size()));
        return result;
    }

    /** 记录一轮测量的最佳候选；失败传 null。仅在应当通知用户时返回 true。 */
    synchronized boolean record(Win measurement, long nowMs) {
        if (nowMs-lastSample>=PREFERENCE_TTL_MS || nowMs<lastSample) {
            streak=0;
            preferred=null;
        }
        lastSample=nowMs;
        if (!qualifies(measurement)) {
            streakAddress = null;
            streak = 0;
            preferred = null;
            return false;
        }
        InetAddress address = measurement.address();
        if (!address.equals(streakAddress)) {
            streakAddress = address;
            streak = 0;
            preferred = null;
        }
        if (streak < WINS_REQUIRED) streak++;
        if (streak < WINS_REQUIRED) return false;
        preferred = measurement;
        preferredAt = nowMs;
        Long last = notifiedAt.get(address);
        if (last != null && nowMs - last < NOTIFY_INTERVAL_MS) return false;
        notifiedAt.values().removeIf(at -> nowMs - at >= NOTIFY_INTERVAL_MS);
        notifiedAt.put(address, nowMs);
        return true;
    }

    /** 返回仍在有效期内的连胜优胜项；过期、时钟回拨或无优胜项时返回 null。 */
    synchronized Win best(long nowMs) {
        long age = nowMs - preferredAt;
        return preferred != null && age >= 0 && age < PREFERENCE_TTL_MS ? preferred : null;
    }

    private static boolean qualifies(Win win) {
        if (win == null || !usable(win.address())) return false;
        long current = win.currentMs();
        long candidate = win.candidateMs();
        return candidate > 0 && current > 0 && current <= MAX_LATENCY_MS
                && current - candidate >= MIN_SAVED_MS
                && candidate * 10 <= current * 7;
    }

    private static boolean usable(InetAddress address) {
        if (address == null || address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isMulticastAddress()) return false;
        byte[] b = address.getAddress();
        int first = b[0] & 0xff;
        // IPv4 排除 0/8 及 224/4 以上（含广播）；保留私网地址以支持内网主机。
        if (address instanceof Inet4Address) return first != 0 && first < 224;
        if ((first & 0xfe) == 0xfc) return true; // IPv6 ULA
        if ((first & 0xe0) != 0x20) return false;
        int head = first << 8 | (b[1] & 0xff);
        int next = (b[2] & 0xff) << 8 | (b[3] & 0xff);
        return head != 0x2002 && !(head == 0x2001 && (next == 0 || next == 0x0db8));
    }

    private static int compare(InetAddress left, InetAddress right) {
        byte[] a = left.getAddress();
        byte[] b = right.getAddress();
        if (a.length != b.length) return Integer.compare(a.length, b.length);
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) return Integer.compare(a[i] & 0xff, b[i] & 0xff);
        }
        return 0;
    }
}
