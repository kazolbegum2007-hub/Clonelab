package top.niunaijun.blackbox.fake.hook;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import top.niunaijun.blackbox.app.HookAudit;

/**
 * Patch 129 diagnostics marker, same count gating as Patch 126:
 * first occurrence per event and reason is recorded, then only
 * at counts 10, 50, 100, 500 and every 1000 after that. Source
 * is honest by construction at each call site: PROFILE only
 * when a profile value was actually served, BY_DESIGN for the
 * late install skipping an early-installed file, REAL for a
 * pass through of the real file. Never throws.
 *
 * nativeRead is the native up-call entry (NativeIOHook read
 * capture): the native side already rate-limits per file kind
 * and source (first read, then counts 10, 50, 100, 500 and
 * every 1000) and embeds that count in the event name, so this
 * entry records directly instead of count-gating a second
 * time, which would swallow the native counts. The embedded
 * count also keeps HookAudit dedup from folding distinct
 * native counts into one line.
 */
public final class Patch129Marker {
    private static final ConcurrentHashMap<String, AtomicInteger> sCounts =
            new ConcurrentHashMap<String, AtomicInteger>();

    private Patch129Marker() {
    }

    public static void mark(String event, String source, String detail) {
        try {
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
                HookAudit.recordPine("Patch129." + event + ".c" + count,
                        source == null ? "FAKE" : source,
                        "count=" + count + " " + safeDetail);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Native read capture line. Event already carries the
     * native count (for example NativeRead.cpuinfo.c10);
     * detail carries api, bytes read and the capped first
     * line. Recorded as-is, never throws.
     */
    public static void nativeRead(String event, String source,
                                  String detail) {
        try {
            String safeDetail = detail == null ? "" : detail;
            if (safeDetail.length() > 192) {
                safeDetail = safeDetail.substring(0, 192);
            }
            HookAudit.recordPine("Patch129." + event,
                    source == null ? "REAL" : source, safeDetail);
        } catch (Throwable ignored) {
        }
    }
}
