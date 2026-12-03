package top.niunaijun.blackbox.entity.pm;

import android.os.Parcel;
import android.os.Parcelable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Created by Milk on 5/2/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class XposedConfig implements Parcelable {
    /**
     * Patch 30: the C Lab camera/mic module (xCam fork, package
     * unchanged). Only this module is default-deny: with no scope
     * entry it loads in NO clone until the user scopes it to at
     * least one clone in the profile screen. Every other module
     * keeps the old behaviour (no entry = loads in all clones).
     */
    public static final String CLAB_PACKAGE = "com.hazbu.xcam";

    public boolean enable;
    public Map<String, Boolean> moduleState = new HashMap<>();

    /**
     * Patch 30: per-clone Xposed scope — userId -&gt; module package
     * -&gt; the set of clone packages the module may load in.
     * A null set means ALL clones of that user; an empty set means
     * NO clone; a missing (userId, modulePkg) entry means "not
     * scoped yet" — the effective rule then depends on the module
     * (C Lab: deny, everything else: allow — see
     * BXposedManagerService.isModuleScoped). The map is empty on
     * old parcels (written before Patch 30): the constructor reads
     * it tolerantly, so an old config keeps its moduleState.
     */
    public Map<Integer, Map<String, Set<String>>> scopeState = new HashMap<>();

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeByte(this.enable ? (byte) 1 : (byte) 0);
        dest.writeInt(this.moduleState.size());
        for (Map.Entry<String, Boolean> entry : this.moduleState.entrySet()) {
            dest.writeString(entry.getKey());
            dest.writeValue(entry.getValue());
        }
        // Patch 30: scopeState. A null set (all clones) is written
        // as hasSet = 0; a real set as hasSet = 1 + size + items.
        dest.writeInt(this.scopeState.size());
        for (Map.Entry<Integer, Map<String, Set<String>>> userEntry : this.scopeState.entrySet()) {
            dest.writeInt(userEntry.getKey());
            Map<String, Set<String>> modules = userEntry.getValue();
            dest.writeInt(modules == null ? 0 : modules.size());
            if (modules == null) {
                continue;
            }
            for (Map.Entry<String, Set<String>> moduleEntry : modules.entrySet()) {
                dest.writeString(moduleEntry.getKey());
                Set<String> clones = moduleEntry.getValue();
                if (clones == null) {
                    dest.writeByte((byte) 0);
                } else {
                    dest.writeByte((byte) 1);
                    dest.writeInt(clones.size());
                    for (String clonePkg : clones) {
                        dest.writeString(clonePkg);
                    }
                }
            }
        }
    }

    public XposedConfig() {
    }

    public XposedConfig(Parcel in) {
        this.enable = in.readByte() != 0;
        int mModuleStateSize = in.readInt();
        this.moduleState = new HashMap<String, Boolean>(mModuleStateSize);
        for (int i = 0; i < mModuleStateSize; i++) {
            String key = in.readString();
            Boolean value = (Boolean) in.readValue(Boolean.class.getClassLoader());
            this.moduleState.put(key, value);
        }
        // Patch 30: scopeState is absent on parcels written before
        // this patch — reading past the end returns 0, so the loop
        // below simply does not run. Any other failure (a torn
        // write) must not take moduleState down with it.
        try {
            int scopeUserSize = in.readInt();
            this.scopeState = new HashMap<Integer, Map<String, Set<String>>>(scopeUserSize);
            for (int i = 0; i < scopeUserSize; i++) {
                int userId = in.readInt();
                int scopeModuleSize = in.readInt();
                Map<String, Set<String>> modules = new HashMap<String, Set<String>>(scopeModuleSize);
                for (int j = 0; j < scopeModuleSize; j++) {
                    String modulePkg = in.readString();
                    boolean hasSet = in.readByte() != 0;
                    if (!hasSet) {
                        modules.put(modulePkg, null);
                        continue;
                    }
                    int cloneSize = in.readInt();
                    Set<String> clones = new HashSet<String>(cloneSize);
                    for (int k = 0; k < cloneSize; k++) {
                        String clonePkg = in.readString();
                        if (clonePkg != null) {
                            clones.add(clonePkg);
                        }
                    }
                    modules.put(modulePkg, clones);
                }
                this.scopeState.put(userId, modules);
            }
        } catch (Throwable ignored) {
            // Keep whatever was read (possibly nothing): scope is
            // advisory — a missing scope must never lose the
            // global enable / moduleState above.
            if (this.scopeState == null) {
                this.scopeState = new HashMap<Integer, Map<String, Set<String>>>();
            }
        }
    }

    public static final Parcelable.Creator<XposedConfig> CREATOR = new Parcelable.Creator<XposedConfig>() {
        @Override
        public XposedConfig createFromParcel(Parcel source) {
            return new XposedConfig(source);
        }

        @Override
        public XposedConfig[] newArray(int size) {
            return new XposedConfig[size];
        }
    };
}
