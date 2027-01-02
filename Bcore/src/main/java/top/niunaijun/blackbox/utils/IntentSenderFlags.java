package top.niunaijun.blackbox.utils;

/** Patch263: flag handling for launching an IntentSender target. */
public final class IntentSenderFlags {
    // Intent.FLAG_ACTIVITY_NEW_TASK; a new task loses the result.
    private static final int NEW_TASK = 0x10000000;

    private IntentSenderFlags() {
    }

    public static int merge(int flags, int mask, int values, boolean forResult) {
        int merged = (flags & ~mask) | (values & mask);
        return forResult ? merged & ~NEW_TASK : merged;
    }
}
