package top.niunaijun.blackbox.fake.hook;

import android.graphics.Rect;
import android.hardware.Camera;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.util.Range;
import android.util.Size;
import android.util.SizeF;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Fake camera CHARACTERISTICS per virtual user (Patch 32, research
 * Group 10) — what the camera IS, not what it shows. The content
 * (frames) was C Lab's job (Patch 30, removed in Patch 44); this
 * hook is the identity: a camera-info app in a clone must see the
 * profile model's camera, not the real phone's.
 *
 * Why this shape — hook get(), never construct a fake object:
 * <ul>
 * <li>{@code CameraCharacteristics} is immutable and has NO public
 * constructor (the constructor is hidden API). There is no way to
 * build a fake characteristics object in this module, which
 * compiles against the SDK 28 stubs and may not use hidden
 * framework APIs directly. What CAN be hooked, all public and
 * non-abstract: {@code CameraManager.getCameraCharacteristics()}
 * and {@code CameraCharacteristics.get(Key)} (developer
 * reference: {@code public T get(Key<T> key)}). So the hook
 * returns the REAL characteristics object, but answers the
 * identity keys from the profile's camera table.</li>
 * <li>{@code get()} alone cannot tell rear from front — the key
 * has no camera id. So {@code getCameraCharacteristics()} is
 * hooked too (afterCall): it reads the REAL lens facing off the
 * returned object (through the same get() hook, under a
 * re-entrancy guard) and records object -&gt; facing in an
 * identity map. The get() hook then looks the object up there.
 * Facing comes from the REAL device, never from the camera id —
 * an id "0" that is physically front on some odd device still
 * maps to the front row. An object that never passed through
 * getCameraCharacteristics (unknown id, logical-camera physical
 * id) is NOT faked: pass-through, never a wrong row.</li>
 * <li>Values come from ONE persona row — {@code
 * VirtualUserSettings.cameraSpec(rear)} for the model the clone
 * reports (effectiveModel). A hand-typed model override that
 * matches no camera-table row fakes NOTHING (pass-through real,
 * recorded REAL once) — presenting another model's camera
 * against that Build.MODEL would be a third-model mismatch,
 * worse than the honest pass-through.</li>
 * <li>Only 12 keys are faked (the identity keys). Everything else
 * — SCALER_STREAM_CONFIGURATION_MAP (no public constructor, its
 * data comes from the native camera service), SENSOR_ORIENTATION
 * (mount geometry, no published per-model value), CONTROL_* mode
 * lists, REQUEST_AVAILABLE_CAPABILITIES — stays real; see
 * NOT_DONE.md. The faked keys are the ones a fingerprint check
 * reads first: facing, sensor size, pixel array, sensitivity
 * and exposure ranges, focal lengths, apertures, minimum focus
 * distance, optical stabilisation, flash.</li>
 * </ul>
 *
 * Camera1 (legacy {@code android.hardware.Camera}) is hooked the
 * same way, because old apps still use it: {@code Camera.open(int)}
 * records camera -&gt; facing, reading the facing from the REAL
 * {@code Camera.getCameraInfo(id)} (Patch 39 — the old 0=back /
 * 1=front id assumption survives only as the fail-open fallback
 * when that read fails), {@code Camera.getParameters()}
 * records Parameters -&gt; facing, and the Parameters getters
 * answer from the same camera table (focal length, view angles
 * computed from sensor size + focal so Camera1 and Camera2 can
 * never disagree, picture/preview/video sizes, flash modes,
 * {@code get("focal-length")} and the view-angle string keys).
 * {@code Camera.Size} has a public constructor
 * ({@code public Size(int w, int h)}), but it is a NON-static
 * inner class of {@code Camera}: direct construction from a
 * static method does NOT compile — it needs an enclosing
 * {@code Camera} instance. So fake size lists are built through
 * {@link #newCameraSize(int, int)}, which invokes that same
 * public constructor by reflection with a null outer instance
 * (safe: the constructor body only assigns width/height and
 * never touches the outer reference). A Parameters object whose
 * camera was never opened through the hooked open() passes
 * through real.
 *
 * Install point: {@code BActivityThread.handleBindApplication()},
 * right after {@code WebViewUserAgentHook.install()} — hooks are
 * installed, NO value is read at install time (the profile is
 * not loaded yet; Patch 25 lesson). Every value is resolved at
 * CALL time from VirtualUserSettings, and every audit line is
 * recorded at call time. Never throws into the caller; any
 * failure leaves the real value in place (fail-open — a broken
 * camera hook must never break opening the camera).
 */
public final class CameraCharacteristicsHook {
    private static final String TAG = "CameraCharacteristicsHook";

    private static volatile boolean sInstalled;

    /** CameraCharacteristics object -> LENS_FACING_BACK / FRONT. */
    private static final WeakHashMap<CameraCharacteristics, Integer> sFacingByCharacteristics =
            new WeakHashMap<CameraCharacteristics, Integer>();

    /** Camera1 Camera object -> LENS_FACING_BACK / FRONT. */
    private static final WeakHashMap<Camera, Integer> sFacingByCamera =
            new WeakHashMap<Camera, Integer>();

    /** Camera1 Parameters object -> LENS_FACING_BACK / FRONT. */
    private static final WeakHashMap<Camera.Parameters, Integer> sFacingByParameters =
            new WeakHashMap<Camera.Parameters, Integer>();

    /**
     * Re-entrancy guard: while getCameraCharacteristics' afterCall
     * reads the REAL facing through characteristics.get(), the
     * get() hook must pass through instead of faking (the facing
     * row is not recorded yet at that moment).
     */
    private static final ThreadLocal<Boolean> sReadingRealFacing =
            new ThreadLocal<Boolean>();

    private CameraCharacteristicsHook() {
    }

    /**
     * Install all camera hooks. Idempotent. Never throws.
     */
    public static synchronized void install() {
        if (sInstalled) {
            return;
        }
        sInstalled = true;
        hookGetCameraIdList();
        hookCamera1NumberOfCameras();
        hookGetCameraCharacteristics();
        hookCharacteristicsGet();
        hookCamera1Open();
        hookCamera1GetParameters();
        hookCamera1ParametersGetters();
        hookOpenCameraMarker194();
        hookCharacteristicsGetKeys207();
        // Patch207Fix16: per-unit calibration keys answer
        // null (absent shape) and leave getKeys(); active
        // array answers the profile pixel array. Other
        // identity keys already profile (see fakeValueForKey).
        Patch126Marker.mark("Patch207Fix16.CameraCalibration",
                "EMPTY", "calibration keys absent");
    }

    // Patch194: marker only, no behavior change. Log __25
    // showed characteristics served but no open attempt;
    // prove whether openCamera is called and whether it
    // throws, before any camera fix.
    private static void hookOpenCameraMarker194() {
        try {
            Method method194 = CameraManager.class.getMethod(
                    "openCamera", String.class,
                    android.hardware.camera2.CameraDevice
                            .StateCallback.class,
                    android.os.Handler.class);
            Pine.hook(method194, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame frame) {
                    try {
                        Object id194 = frame.args != null
                                && frame.args.length > 0
                                ? frame.args[0] : null;
                        Patch126Marker.mark(
                                "Camera.openCamera", "BY_DESIGN",
                                "id=" + id194);
                    } catch (Throwable ignored) {
                    }
                }

                @Override
                public void afterCall(Pine.CallFrame frame) {
                    try {
                        if (frame.getThrowable() != null) {
                            Patch126Marker.mark(
                                    "Camera.openCameraFailed",
                                    "BY_DESIGN",
                                    String.valueOf(
                                            frame.getThrowable()));
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook openCamera marker failed", e);
        }
    }


    // ------------------------------------------------------------------
    // Patch 110 item 4: camera ID list per profile.
    //
    // Safety rule (vcam hooks Camera2 in the same process; breaking
    // camera open would break video injection): the returned list
    // is ALWAYS a subset of the REAL ids, so every returned id
    // opens and reports characteristics exactly as before. Only
    // the COUNT is profile-shaped: a Pixel 7a profile on a
    // 3-camera phone reports 2 ids (main rear + main front); a
    // profile wanting MORE cameras than the phone has is capped
    // at the real count — inventing an id would make openCamera
    // fail, so that direction is NOT faked (delivery-note
    // NOT_DONE). Selection: first rear, first front, then the
    // remaining real ids in real order. Facing is read from the
    // real characteristics (guarded, cached per id), never assumed
    // from the id string.
    // ------------------------------------------------------------------

    private static final java.util.HashMap<String, Integer> sFacingByCameraId =
            new java.util.HashMap<String, Integer>();
    private static volatile boolean sCameraIdListAudited;

    private static void hookGetCameraIdList() {
        try {
            Method method = CameraManager.class.getMethod("getCameraIdList");
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        if (!(result instanceof String[])) {
                            return;
                        }
                        String[] real = (String[]) result;
                        int desired = VirtualUserSettings.effectiveCameraCount();
                        if (desired <= 0 || desired >= real.length) {
                            return; // unknown model, or cap: real stands
                        }
                        Object target = callFrame.thisObject;
                        if (!(target instanceof CameraManager)) {
                            return;
                        }
                        String[] selected = selectCameraIds(
                                (CameraManager) target, real, desired);
                        if (selected != null && selected.length == desired) {
                            callFrame.setResult(selected);
                            if (!sCameraIdListAudited) {
                                sCameraIdListAudited = true;
                                HookAudit.recordPine(
                                        "Pine.CameraManager.getCameraIdList",
                                        "PROFILE",
                                        desired + " of " + real.length
                                                + " real ids (subset, all openable)");
                            }
                        }
                    } catch (Throwable ignored) {
                        // Fail-open: real list stands, camera untouched.
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook CameraManager.getCameraIdList failed", e);
            HookAudit.recordPine("Pine.CameraManager.getCameraIdList",
                    "ERROR", "install failed: " + e);
        }
    }

    private static String[] selectCameraIds(CameraManager manager,
            String[] real, int desired) {
        List<String> rear = new ArrayList<String>();
        List<String> front = new ArrayList<String>();
        List<String> other = new ArrayList<String>();
        for (int i = 0; i < real.length; i++) {
            int facing = facingForCameraId(manager, real[i]);
            if (facing == CameraMetadata.LENS_FACING_BACK) {
                rear.add(real[i]);
            } else if (facing == CameraMetadata.LENS_FACING_FRONT) {
                front.add(real[i]);
            } else {
                other.add(real[i]);
            }
        }
        List<String> selected = new ArrayList<String>();
        if (!rear.isEmpty()) {
            selected.add(rear.remove(0));
        }
        if (!front.isEmpty() && selected.size() < desired) {
            selected.add(front.remove(0));
        }
        // Remaining slots: extra rear, then extra front, then other,
        // each in real order.
        List<List<String>> pools = new ArrayList<List<String>>();
        pools.add(rear);
        pools.add(front);
        pools.add(other);
        for (int p = 0; p < pools.size() && selected.size() < desired; p++) {
            List<String> pool = pools.get(p);
            while (!pool.isEmpty() && selected.size() < desired) {
                selected.add(pool.remove(0));
            }
        }
        if (selected.size() != desired) {
            return null;
        }
        return selected.toArray(new String[selected.size()]);
    }

    /** Real facing for one camera id, cached; -1 when unreadable. */
    private static int facingForCameraId(CameraManager manager, String id) {
        synchronized (sFacingByCameraId) {
            Integer cached = sFacingByCameraId.get(id);
            if (cached != null) {
                return cached.intValue();
            }
        }
        int facing = -1;
        try {
            CameraCharacteristics characteristics =
                    manager.getCameraCharacteristics(id);
            sReadingRealFacing.set(Boolean.TRUE);
            try {
                Object real = characteristics.get(
                        CameraCharacteristics.LENS_FACING);
                if (real instanceof Integer) {
                    facing = ((Integer) real).intValue();
                }
            } finally {
                sReadingRealFacing.remove();
            }
        } catch (Throwable ignored) {
        }
        synchronized (sFacingByCameraId) {
            sFacingByCameraId.put(id, Integer.valueOf(facing));
        }
        return facing;
    }

    /** Camera1 count, capped the same way as the Camera2 list. */
    private static void hookCamera1NumberOfCameras() {
        try {
            Method method = Camera.class.getMethod("getNumberOfCameras");
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        int desired = VirtualUserSettings.effectiveCameraCount();
                        if (desired > 0 && result instanceof Integer
                                && desired < ((Integer) result).intValue()) {
                            callFrame.setResult(Integer.valueOf(desired));
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook Camera.getNumberOfCameras failed", e);
        }
    }

    // ------------------------------------------------------------------
    // Camera2 — CameraManager.getCameraCharacteristics()
    // ------------------------------------------------------------------

    private static void hookGetCameraCharacteristics() {
        try {
            Method method = CameraManager.class.getMethod(
                    "getCameraCharacteristics", String.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        if (!(result instanceof CameraCharacteristics)) {
                            return;
                        }
                        CameraCharacteristics characteristics =
                                (CameraCharacteristics) result;
                        // Read the REAL facing (guarded: the get()
                        // hook passes through while this flag is set).
                        sReadingRealFacing.set(Boolean.TRUE);
                        int facing = CameraMetadata.LENS_FACING_BACK;
                        try {
                            Object real = characteristics.get(
                                    CameraCharacteristics.LENS_FACING);
                            if (real instanceof Integer) {
                                facing = ((Integer) real).intValue();
                            }
                        } finally {
                            sReadingRealFacing.remove();
                        }
                        if (facing != CameraMetadata.LENS_FACING_BACK
                                && facing != CameraMetadata.LENS_FACING_FRONT) {
                            // External / automotive camera: no row.
                            return;
                        }
                        synchronized (sFacingByCharacteristics) {
                            sFacingByCharacteristics.put(characteristics,
                                    Integer.valueOf(facing));
                        }
                        String side = facing == CameraMetadata.LENS_FACING_BACK
                                ? "rear" : "front";
                        VirtualUserSettings.CameraSpec spec =
                                VirtualUserSettings.cameraSpec(
                                        facing == CameraMetadata.LENS_FACING_BACK);
                        if (spec == null) {
                            HookAudit.recordPine(
                                    "Pine.CameraManager.getCameraCharacteristics",
                                    "REAL",
                                    "no camera row for model "
                                            + VirtualUserSettings.effectiveModel());
                        } else {
                            HookAudit.recordPine(
                                    "Pine.CameraManager.getCameraCharacteristics",
                                    "PROFILE",
                                    side + " " + spec.mp + " MP f/"
                                            + spec.aperture);
                        }
                    } catch (Throwable ignored) {
                        // Never break opening a camera.
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook CameraManager.getCameraCharacteristics failed", e);
            HookAudit.recordPine(
                    "Pine.CameraManager.getCameraCharacteristics",
                    "ERROR", "install failed: " + e);
        }
    }

    // ------------------------------------------------------------------
    // Camera2 — CameraCharacteristics.get(Key)
    // ------------------------------------------------------------------

    private static void hookCharacteristicsGet() {
        try {
            Method method = CameraCharacteristics.class.getMethod(
                    "get", CameraCharacteristics.Key.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        if (Boolean.TRUE.equals(sReadingRealFacing.get())) {
                            return;
                        }
                        Object[] args = callFrame.args;
                        if (args == null || args.length == 0
                                || !(args[0] instanceof CameraCharacteristics.Key)) {
                            return;
                        }
                        Object target = callFrame.thisObject;
                        if (!(target instanceof CameraCharacteristics)) {
                            return;
                        }
                        // Patch207Fix16: calibration keys are
                        // per-unit factory values; null is the
                        // documented absent answer and applies
                        // even for an unknown-facing object or
                        // an unknown profile model.
                        String keyName207 =
                                ((CameraCharacteristics.Key<?>)
                                        args[0]).getName();
                        if (isCalibrationKey207(keyName207)) {
                            callFrame.setResult(null);
                            Patch126Marker.mark(
                                    "Patch207Fix16.CameraCalibration",
                                    "EMPTY", keyName207);
                            return;
                        }
                        Integer facing;
                        synchronized (sFacingByCharacteristics) {
                            facing = sFacingByCharacteristics.get(target);
                        }
                        if (facing == null) {
                            // Never seen via getCameraCharacteristics:
                            // pass through real, never a wrong row.
                            return;
                        }
                        boolean rear = facing.intValue()
                                == CameraMetadata.LENS_FACING_BACK;
                        VirtualUserSettings.CameraSpec spec =
                                VirtualUserSettings.cameraSpec(rear);
                        if (spec == null) {
                            return;
                        }
                        String name = ((CameraCharacteristics.Key<?>) args[0])
                                .getName();
                        Object fake = fakeValueForKey(name, spec, rear);
                        if (fake == null) {
                            return;
                        }
                        callFrame.setResult(fake);
                        HookAudit.recordPine(
                                "Pine.CameraCharacteristics.get",
                                "PROFILE", name + "=" + preview(fake));
                    } catch (Throwable ignored) {
                        // A failed fake must never break the read:
                        // the caller then gets the real value.
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook CameraCharacteristics.get failed", e);
            HookAudit.recordPine("Pine.CameraCharacteristics.get",
                    "ERROR", "install failed: " + e);
        }
    }

    // Patch207Fix16: per-unit calibration metadata tags.
    private static boolean isCalibrationKey207(String name) {
        return "android.lens.intrinsicCalibration".equals(name)
                || "android.lens.radialDistortion".equals(name)
                || "android.lens.distortion".equals(name)
                || "android.lens.poseTranslation".equals(name)
                || "android.lens.poseRotation".equals(name)
                || "android.lens.poseReference".equals(name);
    }

    // Patch207Fix16: getKeys() must not list calibration
    // keys that get() answers null for.
    private static void hookCharacteristicsGetKeys207() {
        try {
            Method method = CameraCharacteristics.class
                    .getMethod("getKeys");
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        if (!(result instanceof List)) {
                            return;
                        }
                        List<Object> filtered =
                                new ArrayList<Object>();
                        int removed = 0;
                        for (Object item : (List<?>) result) {
                            if (item instanceof
                                    CameraCharacteristics.Key
                                    && isCalibrationKey207(
                                            ((CameraCharacteristics
                                                    .Key<?>) item)
                                                    .getName())) {
                                removed++;
                                continue;
                            }
                            filtered.add(item);
                        }
                        if (removed > 0) {
                            callFrame.setResult(filtered);
                            Patch126Marker.mark(
                                    "Patch207Fix16.CameraCalibration",
                                    "EMPTY",
                                    "getKeys removed=" + removed);
                        }
                    } catch (Throwable ignored) {
                        // Fail-open: real key list stands; get()
                        // still answers calibration null.
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook CameraCharacteristics.getKeys failed", e);
        }
    }

    /**
     * The fake value for one characteristics key name, or null
     * when the key is not faked (pass-through real). Key names are
     * the AOSP metadata tags (e.g. "android.lens.facing").
     */
    private static Object fakeValueForKey(String name,
            VirtualUserSettings.CameraSpec spec, boolean rear) {
        if (name == null) {
            return null;
        }
        if ("android.lens.facing".equals(name)) {
            return Integer.valueOf(rear
                    ? CameraMetadata.LENS_FACING_BACK
                    : CameraMetadata.LENS_FACING_FRONT);
        }
        if ("android.sensor.info.physicalSize".equals(name)) {
            float[] size = spec.physicalSizeMm();
            return new SizeF(size[0], size[1]);
        }
        if ("android.sensor.info.pixelArraySize".equals(name)) {
            return new Size(spec.pixelW, spec.pixelH);
        }
        // Patch207Fix16: active array sizes named the real
        // sensor resolution while pixelArraySize served the
        // profile; both now agree with the profile array.
        if ("android.sensor.info.activeArraySize".equals(name)
                || "android.sensor.info.preCorrectionActiveArraySize"
                        .equals(name)) {
            return new Rect(0, 0, spec.pixelW, spec.pixelH);
        }
        if ("android.sensor.info.sensitivityRange".equals(name)) {
            // DERIVED generic range (no spec sheet publishes ISO
            // ranges): rear 50-3200, front 50-1600.
            return rear
                    ? new Range<Integer>(Integer.valueOf(50),
                            Integer.valueOf(3200))
                    : new Range<Integer>(Integer.valueOf(50),
                            Integer.valueOf(1600));
        }
        if ("android.sensor.info.exposureTimeRange".equals(name)) {
            // DERIVED generic range, nanoseconds: rear up to 30 s,
            // front up to 10 s.
            return rear
                    ? new Range<Long>(Long.valueOf(125000L),
                            Long.valueOf(30000000000L))
                    : new Range<Long>(Long.valueOf(125000L),
                            Long.valueOf(10000000000L));
        }
        if ("android.sensor.info.maxFrameDuration".equals(name)) {
            // DERIVED generic: 1 s.
            return Long.valueOf(1000000000L);
        }
        if ("android.sensor.info.colorFilterArrangement".equals(name)) {
            // RGGB (0) — the Bayer arrangement on all six models.
            return Integer.valueOf(0);
        }
        if ("android.lens.info.availableFocalLengths".equals(name)) {
            return new float[]{spec.focalMm};
        }
        if ("android.lens.info.availableApertures".equals(name)) {
            return new float[]{spec.aperture};
        }
        if ("android.lens.info.minimumFocusDistance".equals(name)) {
            return Float.valueOf(spec.minFocus);
        }
        if ("android.lens.info.availableOpticalStabilization".equals(name)) {
            // 0 = OFF, 1 = ON. Rear: {OFF, ON} when the model has
            // OIS, else {OFF}. Front: {OFF} on all six models.
            if (rear && spec.ois) {
                return new int[]{0, 1};
            }
            return new int[]{0};
        }
        if ("android.flash.info.available".equals(name)) {
            // Rear LED flash on all six models; no front LED flash
            // on any of them ("screen flash" is not a flash unit).
            return Boolean.valueOf(rear);
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Camera1 — Camera.open(int) / open()
    // ------------------------------------------------------------------

    private static void hookCamera1Open() {
        try {
            Method openWithId = Camera.class.getMethod("open", int.class);
            Pine.hook(openWithId, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        Object[] args = callFrame.args;
                        if (!(result instanceof Camera)
                                || args == null || args.length == 0
                                || !(args[0] instanceof Integer)) {
                            return;
                        }
                        int id = ((Integer) args[0]).intValue();
                        // Patch 39: the facing is read from the
                        // REAL camera info (facingFromCameraInfo),
                        // never assumed from the id. -1 means no
                        // facing could be determined: no row is
                        // recorded and the camera passes through.
                        int facing = facingFromCameraInfo(id);
                        if (facing < 0) {
                            return;
                        }
                        synchronized (sFacingByCamera) {
                            sFacingByCamera.put((Camera) result,
                                    Integer.valueOf(facing));
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook Camera.open(int) failed", e);
        }
        try {
            Method openNoArg = Camera.class.getMethod("open");
            Pine.hook(openNoArg, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        if (result instanceof Camera) {
                            synchronized (sFacingByCamera) {
                                sFacingByCamera.put((Camera) result,
                                        Integer.valueOf(
                                                CameraMetadata.LENS_FACING_BACK));
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook Camera.open() failed", e);
        }
    }

    /**
     * Patch 39 — re-entrancy guard for the
     * {@code Camera.getCameraInfo()} read in
     * {@link #facingFromCameraInfo(int)} (same defensive shape as
     * {@code sReadingRealFacing}: no hook exists on
     * getCameraInfo today, so nothing reads this flag yet — it
     * guards the read if one is ever hooked).
     */
    private static final ThreadLocal<Boolean> sReadingRealCameraInfo =
            new ThreadLocal<Boolean>();

    /**
     * Patch 39 — the facing of Camera1 id, read from the REAL
     * camera info ({@code Camera.getCameraInfo} is public API),
     * never assumed from the id: on a device whose id order is
     * not 0=back / 1=front the old assumption recorded the wrong
     * row. Returns {@code LENS_FACING_BACK} / {@code
     * LENS_FACING_FRONT}, or -1 when the id is not a back/front
     * camera (read succeeded, facing is external) or no facing
     * could be determined. Fail-open: when the read itself fails
     * (or is re-entered under the guard) the old 0=back /
     * 1=front assumption is used, and an unknown id still gives
     * -1. Camera2 facing logic is untouched.
     */
    private static int facingFromCameraInfo(int id) {
        if (!Boolean.TRUE.equals(sReadingRealCameraInfo.get())) {
            sReadingRealCameraInfo.set(Boolean.TRUE);
            try {
                Camera.CameraInfo info = new Camera.CameraInfo();
                Camera.getCameraInfo(id, info);
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) {
                    return CameraMetadata.LENS_FACING_BACK;
                }
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
                    return CameraMetadata.LENS_FACING_FRONT;
                }
                // Read OK, but not a back/front camera.
                return -1;
            } catch (Throwable ignored) {
                // Read failed: fall through to the id assumption.
            } finally {
                sReadingRealCameraInfo.remove();
            }
        }
        return id == 0
                ? CameraMetadata.LENS_FACING_BACK
                : id == 1
                        ? CameraMetadata.LENS_FACING_FRONT
                        : -1;
    }

    // ------------------------------------------------------------------
    // Camera1 — Camera.getParameters()
    // ------------------------------------------------------------------

    private static void hookCamera1GetParameters() {
        try {
            Method method = Camera.class.getMethod("getParameters");
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        Object target = callFrame.thisObject;
                        if (!(result instanceof Camera.Parameters)
                                || !(target instanceof Camera)) {
                            return;
                        }
                        Integer facing;
                        synchronized (sFacingByCamera) {
                            facing = sFacingByCamera.get(target);
                        }
                        if (facing == null) {
                            return;
                        }
                        synchronized (sFacingByParameters) {
                            sFacingByParameters.put(
                                    (Camera.Parameters) result, facing);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook Camera.getParameters failed", e);
        }
    }

    // ------------------------------------------------------------------
    // Camera1 — Parameters getters
    // ------------------------------------------------------------------

    private static void hookCamera1ParametersGetters() {
        hookParametersMethod("getFocalLength");
        hookParametersMethod("getHorizontalViewAngle");
        hookParametersMethod("getVerticalViewAngle");
        hookParametersMethod("getPictureSize");
        hookParametersMethod("getSupportedPictureSizes");
        hookParametersMethod("getSupportedPreviewSizes");
        hookParametersMethod("getSupportedVideoSizes");
        hookParametersMethod("getSupportedFlashModes");
        try {
            Method getString = Camera.Parameters.class.getMethod(
                    "get", String.class);
            Pine.hook(getString, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        Object[] args = callFrame.args;
                        if (args == null || args.length == 0
                                || !(args[0] instanceof String)) {
                            return;
                        }
                        VirtualUserSettings.CameraSpec spec =
                                specForParameters(callFrame.thisObject);
                        if (spec == null) {
                            return;
                        }
                        String key = (String) args[0];
                        String fake = null;
                        if ("focal-length".equals(key)) {
                            fake = String.valueOf(spec.focalMm);
                        } else if ("horizontal-view-angle".equals(key)) {
                            fake = String.valueOf(
                                    spec.horizontalViewAngle());
                        } else if ("vertical-view-angle".equals(key)) {
                            fake = String.valueOf(
                                    spec.verticalViewAngle());
                        }
                        if (fake == null) {
                            return;
                        }
                        callFrame.setResult(fake);
                        HookAudit.recordPine(
                                "Pine.Camera.Parameters.get",
                                "PROFILE", key + "=" + fake);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook Camera.Parameters.get(String) failed", e);
        }
    }

    private static void hookParametersMethod(final String methodName) {
        try {
            Method method = Camera.Parameters.class.getMethod(methodName);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        VirtualUserSettings.CameraSpec spec =
                                specForParameters(callFrame.thisObject);
                        if (spec == null) {
                            return;
                        }
                        Object fake = fakeParametersValue(
                                methodName, spec);
                        if (fake == null && !"getSupportedFlashModes"
                                .equals(methodName)) {
                            return;
                        }
                        // getSupportedFlashModes returns null for a
                        // front camera with no flash unit — null IS
                        // the fake there, so it must be set.
                        callFrame.setResult(fake);
                        HookAudit.recordPine(
                                "Pine.Camera.Parameters." + methodName,
                                "PROFILE", preview(fake));
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook Camera.Parameters." + methodName + " failed", e);
        }
    }

    /**
     * The camera spec for a Parameters object, via the
     * Parameters -&gt; facing map, or null when unknown (pass
     * through real).
     */
    private static VirtualUserSettings.CameraSpec specForParameters(
            Object parametersObject) {
        if (!(parametersObject instanceof Camera.Parameters)) {
            return null;
        }
        Integer facing;
        synchronized (sFacingByParameters) {
            facing = sFacingByParameters.get(parametersObject);
        }
        if (facing == null) {
            return null;
        }
        return VirtualUserSettings.cameraSpec(
                facing.intValue() == CameraMetadata.LENS_FACING_BACK);
    }

    private static Object fakeParametersValue(String methodName,
            VirtualUserSettings.CameraSpec spec) {
        if ("getFocalLength".equals(methodName)) {
            return Float.valueOf(spec.focalMm);
        }
        if ("getHorizontalViewAngle".equals(methodName)) {
            return Float.valueOf(spec.horizontalViewAngle());
        }
        if ("getVerticalViewAngle".equals(methodName)) {
            return Float.valueOf(spec.verticalViewAngle());
        }
        if ("getPictureSize".equals(methodName)) {
            // Null when the reflective construction failed: the
            // caller then passes through the real value.
            return newCameraSize(spec.pixelW, spec.pixelH);
        }
        if ("getSupportedPictureSizes".equals(methodName)) {
            // Full resolution first, then the standard sizes that
            // fit inside it (a real list is descending).
            List<Camera.Size> sizes = new ArrayList<Camera.Size>();
            Camera.Size full = newCameraSize(spec.pixelW, spec.pixelH);
            if (full == null) {
                // Patch 39: null, NOT an empty list — the caller
                // (hookParametersMethod) then passes through the
                // real list. An empty list is not the real value
                // and can break camera apps.
                return null;
            }
            sizes.add(full);
            if (!addSizeIfFits(sizes, 4032, 3024, spec)
                    || !addSizeIfFits(sizes, 1920, 1080, spec)
                    || !addSizeIfFits(sizes, 1280, 720, spec)
                    || !addSizeIfFits(sizes, 640, 480, spec)) {
                return null;
            }
            return sizes;
        }
        if ("getSupportedPreviewSizes".equals(methodName)) {
            Camera.Size size1080p = newCameraSize(1920, 1080);
            Camera.Size size720p = newCameraSize(1280, 720);
            Camera.Size size480p = newCameraSize(640, 480);
            if (size1080p == null || size720p == null
                    || size480p == null) {
                // Patch 39: null so the caller passes through the
                // real list (see getSupportedPictureSizes).
                return null;
            }
            List<Camera.Size> sizes = new ArrayList<Camera.Size>();
            sizes.add(size1080p);
            sizes.add(size720p);
            sizes.add(size480p);
            return sizes;
        }
        if ("getSupportedVideoSizes".equals(methodName)) {
            List<Camera.Size> sizes = new ArrayList<Camera.Size>();
            if (spec.video4K) {
                Camera.Size size4k = newCameraSize(3840, 2160);
                if (size4k == null) {
                    // Patch 39: null so the caller passes through
                    // the real list (see getSupportedPictureSizes).
                    return null;
                }
                sizes.add(size4k);
            }
            Camera.Size size1080p = newCameraSize(1920, 1080);
            Camera.Size size720p = newCameraSize(1280, 720);
            if (size1080p == null || size720p == null) {
                return null;
            }
            sizes.add(size1080p);
            sizes.add(size720p);
            return sizes;
        }
        if ("getSupportedFlashModes".equals(methodName)) {
            if (!spec.rear) {
                // No front flash unit: the real API returns null.
                return null;
            }
            List<String> modes = new ArrayList<String>();
            modes.add("off");
            modes.add("auto");
            modes.add("on");
            modes.add("red-eye");
            modes.add("torch");
            return modes;
        }
        return null;
    }

    /**
     * Adds the size when it fits inside the profile resolution.
     * Returns false only when the reflective construction failed
     * (Patch 39: the caller then returns null, so
     * hookParametersMethod passes through the real list — never
     * an empty list); a size that does not fit is skipped and
     * returns true.
     */
    private static boolean addSizeIfFits(List<Camera.Size> sizes,
            int width, int height, VirtualUserSettings.CameraSpec spec) {
        if (width == spec.pixelW && height == spec.pixelH) {
            return true;
        }
        if (width <= spec.pixelW && height <= spec.pixelH) {
            Camera.Size size = newCameraSize(width, height);
            if (size == null) {
                return false;
            }
            sizes.add(size);
        }
        return true;
    }

    /**
     * Cached reflective constructor for {@link Camera.Size}, or
     * null until the first successful lookup.
     */
    private static Constructor<Camera.Size> sCameraSizeConstructor;

    /**
     * True once the {@link Camera.Size} constructor lookup (or a
     * construction) has failed, so the failure is audited only
     * once instead of on every size read.
     */
    private static boolean sCameraSizeFailed;

    /**
     * Creates a {@link Camera.Size} for the given dimensions.
     *
     * Why reflection: {@code Camera.Size} is a NON-static inner
     * class of {@code Camera}, so direct construction from a
     * static method does not compile — it needs an enclosing
     * {@code Camera} instance, which this hook does not
     * have. The compiled constructor is
     * {@code Size(Camera outer, int width, int height)}; it is
     * invoked here with a null outer instance, which is safe
     * because the constructor body only assigns width/height and
     * never touches the outer reference. This uses only
     * reflection on a public constructor (no hidden framework
     * API), so it compiles against the SDK 28 stubs.
     *
     * Fail-open: returns null when the lookup or the construction
     * fails. Callers turn that into a null picture size or a null
     * size list, and the hook then passes through the real value
     * (hookParametersMethod returns without setResult on null,
     * except getSupportedFlashModes where null IS the fake).
     * The failure is recorded once in HookAudit as ERROR.
     */
    private static synchronized Camera.Size newCameraSize(
            int width, int height) {
        try {
            if (sCameraSizeConstructor == null && !sCameraSizeFailed) {
                try {
                    Constructor<Camera.Size> ctor =
                            Camera.Size.class.getDeclaredConstructor(
                                    Camera.class, int.class, int.class);
                    ctor.setAccessible(true);
                    sCameraSizeConstructor = ctor;
                } catch (Throwable e) {
                    sCameraSizeFailed = true;
                    Slog.e(TAG, "Camera.Size constructor lookup failed", e);
                    HookAudit.recordPine(
                            "Pine.Camera.Parameters.newCameraSize",
                            "ERROR",
                            "Camera.Size reflection failed: " + e);
                    return null;
                }
            }
            if (sCameraSizeConstructor == null) {
                return null;
            }
            return (Camera.Size) sCameraSizeConstructor.newInstance(
                    null, Integer.valueOf(width),
                    Integer.valueOf(height));
        } catch (Throwable e) {
            if (!sCameraSizeFailed) {
                sCameraSizeFailed = true;
                Slog.e(TAG, "Camera.Size newInstance failed", e);
                HookAudit.recordPine(
                        "Pine.Camera.Parameters.newCameraSize",
                        "ERROR",
                        "Camera.Size newInstance failed: " + e);
            }
            return null;
        }
    }

    private static String preview(Object value) {
        if (value == null) {
            return "null";
        }
        String text = String.valueOf(value);
        return text.length() > 48 ? text.substring(0, 48) : text;
    }
}
