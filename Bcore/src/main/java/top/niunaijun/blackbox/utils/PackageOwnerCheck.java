package top.niunaijun.blackbox.utils;

/** Patch261: does uid own packageName inside the container? No Android deps. */
public final class PackageOwnerCheck {
    private static final int PER_USER_RANGE = 100000;

    private PackageOwnerCheck() {
    }

    /**
     * @param ownedByUid virtual packages registered for uid's app id.
     * The host uid is accepted because every clone process really runs
     * as it, and it is what is seen when the pid lookup fails.
     */
    public static boolean owns(int uid, int hostUid, String packageName,
            String[] ownedByUid) {
        if (uid == hostUid) {
            return true;
        }
        if (ownedByUid != null) {
            for (String owned : ownedByUid) {
                if (packageName.equals(owned)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static int appId(int uid) {
        return uid % PER_USER_RANGE;
    }
}
