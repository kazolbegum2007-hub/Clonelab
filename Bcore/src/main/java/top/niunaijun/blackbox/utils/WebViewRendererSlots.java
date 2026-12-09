package top.niunaijun.blackbox.utils;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Process;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;

/**
 * WebView 渲染进程槽位分配。
 *
 * <p>Android 的 WebView provider 在 manifest 里声明了一池渲染服务
 * {@code org.chromium.content.app.SandboxedProcessService0 .. N}（本机实测 40 个），
 * Chromium 的 {@code ConnectionAllocator} 会在<b>自己的进程内</b>挑一个空闲索引去 bind。
 * 问题在于它每个进程都从 0 号开始挑：容器里多个 guest 进程（各自是独立的 host 子进程）
 * 于是全都 bind 到同一个 {@code SandboxedProcessService0}，而渲染进程里的
 * {@code ChildProcessService} 一次只服务一个客户端，第二个直接被打回：</p>
 *
 * <pre>
 * E/cr_ChildProcessService: Service is already bound by pid 1480, cannot bind for pid 2289
 * E/cr_ChildProcLauncher  : ChildProcessConnection.start failed, trying again   (无限重试)
 * </pre>
 *
 * <p>结果是第二个 guest 进程拿不到渲染进程，界面画不出来（WebView 类登录页会直接白屏 /
 * 立刻 finish）。这里在容器侧按 guest 进程给索引加一段独立偏移，让各 guest 各占一段槽位。</p>
 */
public final class WebViewRendererSlots {
    private static final String TAG = "WebViewRendererSlots";

    private static final String SERVICE_PREFIX = "org.chromium.content.app.SandboxedProcessService";

    /** provider 声明的服务总数（保守取 40，本机 WebView 恰好是这个数量）。 */
    private static final int POOL_SIZE = 40;
    /** 每个 guest 进程预留的槽位数。40 / 4 = 最多 10 个 guest 进程各自独占一段。 */
    private static final int SLOTS_PER_PROCESS = 4;

    private static final Object sLock = new Object();

    /**
     * Patch 104 (P104-3): test-only renderer-slot override, OFF by default.
     *
     * <p>Diagnostics #27: Service8/9 were never attempted because Mako ran in :p0
     * (slot = bpid % 10 = 0), so only Service0..3 were ever bound. Steering the
     * bpid itself was rejected: bpid is the guest process's identity — it picks
     * the :pN stub process name (ProxyManifest.getProcessName), the proc dir,
     * and the AppConfig the :black process map and the restart path key on —
     * forcing it would shift ALL of Mako's processes, not just the renderer
     * bind, and could break process lookup/restart. The override lives here
     * instead, at the remap call site, so it affects ONLY WebView renderer
     * binds and nothing else.</p>
     *
     * <p>Opt-in: create the file {@code filesDir/diagnostics/webview-renderer-test-slot}
     * (same directory as the live-trace flag file) BEFORE launching the clone.
     * An empty file forces slot 1 (Service4..7); a file containing a single
     * number 1..9 forces that slot (2 -&gt; Service8..11, the untested range).
     * The file is read once per process (first renderer bind) and cached; an
     * unreadable, non-numeric, or out-of-range file is ignored with a
     * warning and normal bpid slotting applies. Delete the file to go back to
     * normal. No UI writes this file — it is a manual test hook.</p>
     */
    private static final String TEST_SLOT_FILE_NAME = "webview-renderer-test-slot";
    /** testSlotOverride() has not read the file yet in this process. */
    private static final int TEST_SLOT_UNREAD = -2;
    /** No override: use the normal bpid slot. */
    private static final int TEST_SLOT_NONE = -1;
    private static volatile int sTestSlot = TEST_SLOT_UNREAD;

    private WebViewRendererSlots() {
    }

    /**
     * 若 Intent 指向 WebView 渲染服务，则把服务索引按当前 guest 进程重新分配；
     * 否则原样返回。返回 null 表示无需改动。
     */
    public static ComponentName remapComponent(ComponentName componentName) {
        if (componentName == null) {
            return null;
        }
        String className = componentName.getClassName();
        if (className == null || !className.startsWith(SERVICE_PREFIX)) {
            return null;
        }
        int index;
        try {
            index = Integer.parseInt(className.substring(SERVICE_PREFIX.length()));
        } catch (Throwable t) {
            return null;
        }
        if (index < 0 || index >= POOL_SIZE) {
            return null;
        }
        int slot = slotForCurrentProcess();
        int mapped = slot * SLOTS_PER_PROCESS + index;
        if (mapped == index) {
            return null;
        }
        if (mapped < 0 || mapped >= POOL_SIZE) {
            // Patch 95: the 5th+ renderer of the last slot (slot 9,
            // index >= 4 -> mapped >= 40) has no free range left —
            // the pool is exactly full (10 slots x 4). Fall back to
            // the un-remapped index, which lands in slot 1's range
            // (4-7) and may collide there. Log it instead of failing
            // silently; there is no unique slot to remap to.
            Slog.w(TAG, "no free renderer slot: index " + index + " in slot " + slot
                    + " maps to " + mapped + " >= pool " + POOL_SIZE
                    + ", using un-remapped index (may collide with slot 1)");
            return null;
        }
        Slog.d(TAG, "remap webview renderer service " + index + " -> " + mapped
                + " (pid " + Process.myPid() + ")");
        return new ComponentName(componentName.getPackageName(), SERVICE_PREFIX + mapped);
    }

    /**
     * 在 bindService 钩子里按需改写目标组件。
     *
     * <p>返回一个<b>新的 Intent</b>（组件已改写），调用方应把它替换进参数里；无需改写时返回
     * null。必须是副本——Chromium 在渲染进程启动失败时会<b>重用同一个 Intent 对象</b>重试，
     * 若就地改写，重试会一路 0→4→8→12 漂移，永远绑不到正确槽位。</p>
     */
    public static Intent remapIntent(Intent intent) {
        if (intent == null) {
            return null;
        }
        try {
            ComponentName mapped = remapComponent(intent.getComponent());
            if (mapped == null) {
                return null;
            }
            Intent copy = new Intent(intent);
            copy.setComponent(mapped);
            return copy;
        } catch (Throwable t) {
            Slog.d(TAG, "remapIntent failed: " + t);
            return null;
        }
    }

    private static int slotForCurrentProcess() {
        // Patch 104 (P104-3): test override first — it affects only renderer
        // binds (see TEST_SLOT_FILE_NAME above). Fail-open: any failure
        // reading it falls through to the normal bpid slot below.
        int testSlot = testSlotOverride();
        if (testSlot >= 0) {
            return testSlot;
        }
        // 注意：容器框架类在每个 guest 进程里各有一份，statics 不共享，
        // 所以不能用自己的计数器分配槽位（每个进程都会从 0 开始）。
        // 必须用容器在 :black 里统一分配的 guest 进程编号 bpid，它跨进程唯一。
        try {
            int bpid = BActivityThread.getAppPid();
            if (bpid >= 0) {
                return bpid % (POOL_SIZE / SLOTS_PER_PROCESS);
            }
        } catch (Throwable ignored) {
            Slog.w(TAG, "bpid lookup failed, falling back to pid modulo", ignored);
        }
        // 兜底：bpid 尚未初始化时按 pid 取模，至少不会所有进程都撞在 0 号。
        return Process.myPid() % (POOL_SIZE / SLOTS_PER_PROCESS);
    }

    /**
     * Patch 104 (P104-3): read the test-slot flag file once per process and
     * cache the result. Returns the forced slot (1..9), or TEST_SLOT_NONE
     * when the file is absent, unreadable, or out of range. Never throws —
     * any failure means "no override", never a broken bind.
     */
    private static int testSlotOverride() {
        int cached = sTestSlot;
        if (cached != TEST_SLOT_UNREAD) {
            return cached;
        }
        synchronized (sLock) {
            if (sTestSlot != TEST_SLOT_UNREAD) {
                return sTestSlot;
            }
            int slot = TEST_SLOT_NONE;
            try {
                Context ctx = BlackBoxCore.getContext();
                if (ctx != null) {
                    File flag = new File(new File(ctx.getFilesDir(), "diagnostics"), TEST_SLOT_FILE_NAME);
                    if (flag.exists()) {
                        slot = readTestSlotFile(flag);
                    }
                }
            } catch (Throwable ignored) {
                slot = TEST_SLOT_NONE;
            }
            sTestSlot = slot;
            if (slot >= 0) {
                Slog.d(TAG, "Patch104 test slot override: forcing renderer slot " + slot
                        + " (file diagnostics/" + TEST_SLOT_FILE_NAME + ")");
            }
            return slot;
        }
    }

    /**
     * Parse the test-slot file: empty (or whitespace-only) means slot 1;
     * otherwise a single integer 1..9. Out-of-range or unparseable content
     * is ignored (TEST_SLOT_NONE) with a warning. Never throws.
     */
    private static int readTestSlotFile(File flag) {
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new FileReader(flag));
            String line = reader.readLine();
            if (line == null || line.trim().length() == 0) {
                return 1;
            }
            String trimmed = line.trim();
            int slot = Integer.parseInt(trimmed);
            if (slot >= 1 && slot <= (POOL_SIZE / SLOTS_PER_PROCESS) - 1) {
                return slot;
            }
            Slog.w(TAG, "Patch104 test slot file has out-of-range value '" + trimmed
                    + "' (want 1-9); ignoring");
            return TEST_SLOT_NONE;
        } catch (Throwable t) {
            Slog.w(TAG, "Patch104 test slot file unreadable; ignoring", t);
            return TEST_SLOT_NONE;
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
