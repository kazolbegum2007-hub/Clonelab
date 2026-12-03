package top.niunaijun.blackbox.core.system.pm;

import android.os.Parcel;
import android.os.Parcelable;

/**
 * Created by Milk on 4/27/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class BPackageUserState implements Parcelable {
    public boolean installed;
    public boolean stopped;
    public boolean hidden;

    // Patch 28 (Group 9-3): per-(pkg,userId) install times, ms since
    // epoch. Set once at install time (BPackageManagerService);
    // 0 = unset (legacy state from before Patch 28 — migrated at query
    // time, see PackageManagerCompat).
    public long firstInstallTime;
    public long lastUpdateTime;

    public BPackageUserState() {
        this.installed = false;
        this.stopped = true;
        this.hidden = false;
    }

    public static BPackageUserState create() {
        BPackageUserState state = new BPackageUserState();
        state.installed = true;
        return state;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeByte(this.installed ? (byte) 1 : (byte) 0);
        dest.writeByte(this.stopped ? (byte) 1 : (byte) 0);
        dest.writeByte(this.hidden ? (byte) 1 : (byte) 0);
        // Patch 28: appended at the end — an old persisted parcel simply
        // ends after the three bytes above.
        dest.writeLong(this.firstInstallTime);
        dest.writeLong(this.lastUpdateTime);
    }

    protected BPackageUserState(Parcel in) {
        this.installed = in.readByte() != 0;
        this.stopped = in.readByte() != 0;
        this.hidden = in.readByte() != 0;
        // Patch 28: the two longs were appended after the three bytes, so
        // an old persisted parcel ends here. dataAvail() alone cannot
        // tell an old parcel from a new one when this object sits
        // mid-stream (a following map entry also leaves bytes
        // available), so the longs are read tentatively and only kept
        // when they are plausible install times — (0,0) from a new
        // writer that has not set them yet, or a plausible pair;
        // otherwise the read position is rewound to just after the three
        // bytes and the times stay 0. A following entry's bytes can never
        // pass: they start with the VAL_INTEGER tag + userId key + the
        // class-name string, which as two longs is (1 + key * 2^32,
        // 0x006F007400000037) — the second is always far beyond now.
        this.firstInstallTime = 0;
        this.lastUpdateTime = 0;
        if (in.dataAvail() >= 16) {
            int pos = in.dataPosition();
            long first = in.readLong();
            long last = in.readLong();
            if (isPlausibleInstallTimes(first, last)) {
                this.firstInstallTime = first;
                this.lastUpdateTime = last;
            } else {
                in.setDataPosition(pos);
            }
        }
    }

    // Patch 28: (0,0) is a new writer that has not set the times yet;
    // any real pair is an install on the user's phone (CloneLab did not
    // exist before 2020). The upper bound allows a year of clock skew;
    // the garbage bytes of a following map entry are ~1e17, far above
    // any such bound, so they can never be mistaken for real times.
    private static boolean isPlausibleInstallTimes(long first, long last) {
        if (first == 0 && last == 0) {
            return true;
        }
        long now = System.currentTimeMillis();
        return first >= 1577836800000L && first <= last
                && last <= now + 366L * 24L * 60L * 60L * 1000L;
    }

    public BPackageUserState(BPackageUserState state) {
        this.installed = state.installed;
        this.stopped = state.stopped;
        this.hidden = state.hidden;
        this.firstInstallTime = state.firstInstallTime;
        this.lastUpdateTime = state.lastUpdateTime;
    }

    public static final Parcelable.Creator<BPackageUserState> CREATOR = new Parcelable.Creator<BPackageUserState>() {
        @Override
        public BPackageUserState createFromParcel(Parcel source) {
            return new BPackageUserState(source);
        }

        @Override
        public BPackageUserState[] newArray(int size) {
            return new BPackageUserState[size];
        }
    };
}
