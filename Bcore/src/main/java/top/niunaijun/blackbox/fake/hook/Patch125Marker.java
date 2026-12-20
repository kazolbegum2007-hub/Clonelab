package top.niunaijun.blackbox.fake.hook;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import top.niunaijun.blackbox.app.HookAudit;

/**
 * Patch 125 diagnostics marker, count gated in the Patch 124
 * style: first occurrence per event and reason is recorded,
 * then only at counts 10, 50, 100, 500 and every 1000 after
 * that. The count in the line is the running total for this
 * process. Never throws and never spams the audit file.
 */
public final class Patch125Marker {
    private static final ConcurrentHashMap<String, AtomicInteger> sCounts =
            new ConcurrentHashMap<String, AtomicInteger>();

    private Patch125Marker() {
    }

    public static void mark(String event, String source, String detail) {
        try {
            // Bound the count key: detail can carry caller
            // controlled text (package names and the like), so
            // cap its length in the key and fold new keys into
            // one overflow counter once the map is full. The
            // recorded line keeps the detail, capped as well.
            String safeDetail = detail == null ? "" : detail;
            if (safeDetail.length() > 128) {
                safeDetail = safeDetail.substring(0, 128);
            }
            String keyDetail = safeDetail.length() > 64
                    ? safeDetail.substring(0, 64) : safeDetail;
            String key = event + "|" + source + "|" + keyDetail;
            if (!sCounts.containsKey(key) && sCounts.size() >= 512) {
                key = event + "|" + source + "|#overflow";
            }
            AtomicInteger counter = sCounts.get(key);
            if (counter == null) {
                counter = new AtomicInteger();
                AtomicInteger prev = sCounts.putIfAbsent(key, counter);
                if (prev != null) {
                    counter = prev;
                }
            }
            int count = counter.incrementAndGet();
            if (count == 1 || count == 10 || count == 50 || count == 100
                    || count == 500 || count % 1000 == 0) {
                HookAudit.recordPine("Patch125." + event + ".c" + count,
                        source == null ? "PROFILE" : source,
                        "count=" + count + " " + safeDetail);
            }
        } catch (Throwable ignored) {
        }
    }
}
