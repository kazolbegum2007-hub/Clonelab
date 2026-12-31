package top.niunaijun.blackbox.fake.hook;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import top.niunaijun.blackbox.app.HookAudit;

/**
 * Patch 126 diagnostics marker, same count gating as Patch 125:
 * first occurrence per event and reason is recorded, then only
 * at counts 10, 50, 100, 500 and every 1000 after that. Source
 * is honest by construction at each call site: PROFILE only
 * when a profile value was actually served, FAKE for a derived
 * shape, EMPTY for an empty answer, REAL for a pass through,
 * BY_DESIGN for a deliberate real handler. Never throws.
 */
public final class Patch126Marker {
    private static final ConcurrentHashMap<String, AtomicInteger> sCounts =
            new ConcurrentHashMap<String, AtomicInteger>();

    private Patch126Marker() {
    }

    public static void mark(String event, String source, String detail) {
        try {
            String safeDetail = detail == null ? "" : detail;
            // Patch 170: label file/path blocks separately from
            // API-method blocks so a diagnostics reader can tell
            // "path answered ENOENT" apart from "method answered
            // empty" at a glance.
            if (event != null && (event.contains("blocked")
                    || event.contains("symlink"))) {
                safeDetail = "file/path " + safeDetail;
            }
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
                HookAudit.recordPine("Patch126." + event + ".c" + count,
                        source == null ? "FAKE" : source,
                        "count=" + count + " " + safeDetail);
            }
        } catch (Throwable ignored) {
        }
    }
}
