package dev.apps.klimtx.xposed.camera;

import android.app.Activity;
import android.app.AndroidAppHelper;
import android.content.Context;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.media.MediaRecorder;
import android.os.Handler;
import android.util.AttributeSet;
import android.view.Surface;
import android.widget.RelativeLayout;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class CameraHorizonHook {
    private static final String CAMERA_ACTIVITY = "com.android.camera.Camera";
    private static final String VIDEO_CAMERA_ACTIVITY = "com.android.camera.VideoCamera";
    private static final String ACTIVITY_BASE = "com.android.camera.a";
    private static final String MAIN_TOP_BAR = "com.android.camera2.compat.theme.custom.mm.top.MainTopBarLayout";
    private static final String VIDEO_BASE = "com.android.camera.module.VideoBase";
    private static final String VIDEO_MODULE = "com.android.camera.module.VideoModule";
    private static final String MI_CAMERA2 = "n9.z0";
    private static final String MI_CAMERA2_CB = "n9.z0$k";
    private static final String TAG_SUPER_EIS = "com.xiaomi.sessionParams.enableVideoSuperEis";

    private static final int MODE_VIDEO = 162;
    private static final int MODE_PRO_VIDEO = 180;
    private static final int MODE_SUPER_NIGHT_VIDEO = 214;

    private static final long EXP_120_NS = 8_333_333L;   // 1/120s
    private static final long EXP_320_NS = 3_125_000L;   // 1/320s
    private static final long EXP_500_NS = 2_000_000L;   // 1/500s for extreme whips (>200°/s)
    // Engage fast shutter promptly on spins/throws so mid-spin frames stay sharp!
    private static final float AUTO_SHUTTER_ON_RAD = 1.00f;  // ~57 deg/s
    private static final float AUTO_SHUTTER_OFF_RAD = 0.55f; // ~32 deg/s
    private static final long FAST_SHUTTER_HOLD_MS = 1800L;  // avoid AE ON/OFF flicker mid-oscillation
    private static final long SHUTTER_UPDATE_MIN_MS = 80L;
    private static final long LENS_ZOOM_COOLDOWN_MS = 1000L;

    private static volatile boolean sInitialized = false;
    private static HorizonConfig sConfig;
    private static HorizonSensorEngine sSensor;
    private static HorizonUiController sUi;
    private static volatile HorizonGlProxy sProxy;

    private static volatile int sVideoW = 1920;
    private static volatile int sVideoH = 1080;
    private static volatile int sOrientationHint = 0;

    // Live Camera2 repeating-request control for OIS & Dynamic Fast Shutter
    private static volatile Object sActiveCam2 = null;
    private static volatile java.lang.reflect.Field sFieldSession = null;
    private static volatile java.lang.reflect.Field sFieldBuilder = null;
    private static volatile java.lang.reflect.Field sFieldCallback = null;
    private static volatile java.lang.reflect.Field sFieldHandler = null;
    private static volatile boolean sFieldsResolved = false;
    private static volatile double sAmbientEvNsIso = 0.0;
    private static volatile boolean sFastShutterEngaged = false;
    private static volatile long sTargetExpNs = EXP_120_NS;
    private static volatile int sTargetIso = 400;
    private static volatile long sLastMotionAboveMs = 0L;
    private static volatile long sLastShutterPushMs = 0L;
    private static volatile long sLastLensOrZoomChangeMs = 0L;
    private static volatile float sPrevZoomRatio = 1.0f;
    private static volatile float sPrevFocalMm = 0f;
    private static volatile boolean sAfTriggered = false;
    private static volatile long sAfCooldownUntilMs = 0L;
    private static volatile boolean sRestoreAePending = false;
    private static volatile boolean sDisableEisViaUpdate = true; // safe test: only affects 1x via updateVideoStabilization(false)
    private static final long AF_COOLDOWN_MS = 3500L;
    private static final ThreadLocal<Boolean> sInSelfBuild = new ThreadLocal<Boolean>();

    private CameraHorizonHook() {}

    public static void init(XC_LoadPackage.LoadPackageParam lpparam) {
        if (sInitialized) return;
        sInitialized = true;
        final ClassLoader cl = lpparam.classLoader;
        sConfig = new HorizonConfig();
        HorizonState.setMasterEnabled(sConfig.masterEnabled);
        HorizonState.setDisableStockEis(sConfig.disableStockEis);

        XposedBridge.log("[KlimtX-HL] CameraHorizonHook v2 init (master=" + sConfig.masterEnabled
            + " mode=" + sConfig.modeLabel() + " eisOff=" + sConfig.disableStockEis
            + " fastShut=" + sConfig.fastShutterMode + " rs=" + sConfig.rollingShutter + ")");

        hookActivityLifecycle(cl);
        hookMainTopBar(cl);
        hookMediaRecorder();
        hookVideoModule(cl);
        hookCaptureMetadata(cl);
        hookStockEisAndShutter();
    }

    public static void onUserToggled(boolean enabled) {
        if (!enabled) {
            releaseFastShutter(true);
        }
        pushRepeatingRequestAsync();
    }

    private static void ensureEngines(Context ctx) {
        if (ctx == null) {
            ctx = AndroidAppHelper.currentApplication();
        }
        if (ctx == null) return;
        if (sSensor == null) {
            sSensor = new HorizonSensorEngine(ctx);
        }
        if (sUi == null) {
            sUi = new HorizonUiController(sConfig, sSensor);
        }
    }

    private static void hookMainTopBar(ClassLoader cl) {
        try {
            Class<?> topBarCls = XposedHelpers.findClass(MAIN_TOP_BAR, cl);
            XposedHelpers.findAndHookConstructor(topBarCls, Context.class, AttributeSet.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!(param.thisObject instanceof RelativeLayout)) return;
                        Context ctx = (Context) param.args[0];
                        ensureEngines(ctx);
                        if (sUi != null) {
                            sUi.attachTopBar((RelativeLayout) param.thisObject);
                        }
                    }
                });
        } catch (Throwable t) {
            XposedBridge.log("[KlimtX-HL] MainTopBarLayout hook failed: " + t);
        }
    }

    private static void releaseProxy() {
        HorizonGlProxy p = sProxy;
        sProxy = null;
        if (p != null) {
            p.release();
        }
    }

    private static void releaseFastShutter(boolean push) {
        boolean was = sFastShutterEngaged;
        sFastShutterEngaged = false;
        if (was) {
            sRestoreAePending = true;
            if (push) {
                pushRepeatingRequestAsync();
            }
        }
    }

    private static void resolveCam2Fields(Class<?> cam2Cls) {
        if (sFieldsResolved || cam2Cls == null) return;
        sFieldsResolved = true;
        try {
            for (java.lang.reflect.Field f : cam2Cls.getDeclaredFields()) {
                Class<?> t = f.getType();
                if (t == CameraCaptureSession.class && sFieldSession == null) {
                    f.setAccessible(true);
                    sFieldSession = f;
                } else if (t == CaptureRequest.Builder.class && sFieldBuilder == null) {
                    f.setAccessible(true);
                    sFieldBuilder = f;
                } else if (CameraCaptureSession.CaptureCallback.class.isAssignableFrom(t) && sFieldCallback == null) {
                    f.setAccessible(true);
                    sFieldCallback = f;
                } else if (t == Handler.class && sFieldHandler == null) {
                    // Prefer "t" (camera handler) when multiple Handler fields exist
                    f.setAccessible(true);
                    sFieldHandler = f;
                }
            }
            try {
                java.lang.reflect.Field ht = cam2Cls.getDeclaredField("t");
                if (ht.getType() == Handler.class) {
                    ht.setAccessible(true);
                    sFieldHandler = ht;
                }
            } catch (Throwable ignored) {}
            XposedBridge.log("[KlimtX-HL] n9.z0 fields: sess="
                + (sFieldSession != null ? sFieldSession.getName() : "null")
                + " bld=" + (sFieldBuilder != null ? sFieldBuilder.getName() : "null")
                + " cb=" + (sFieldCallback != null ? sFieldCallback.getName() : "null")
                + " h=" + (sFieldHandler != null ? sFieldHandler.getName() : "null"));
        } catch (Throwable t) {
            XposedBridge.log("[KlimtX-HL] resolveCam2Fields failed: " + t);
        }
    }

    private static void pushRepeatingRequestAsync() {
        final Object cam2 = sActiveCam2;
        if (cam2 == null || !HorizonState.isInBackVideoMode()) return;
        if (!sFieldsResolved) resolveCam2Fields(cam2.getClass());
        if (sFieldSession == null || sFieldBuilder == null) return;
        try {
            final Handler h = sFieldHandler != null ? (Handler) sFieldHandler.get(cam2) : null;
            final CameraCaptureSession sess = (CameraCaptureSession) sFieldSession.get(cam2);
            final CaptureRequest.Builder bld = (CaptureRequest.Builder) sFieldBuilder.get(cam2);
            final CameraCaptureSession.CaptureCallback cb =
                sFieldCallback != null ? (CameraCaptureSession.CaptureCallback) sFieldCallback.get(cam2) : null;
            if (sess == null || bld == null) return;
            Runnable r = new Runnable() {
                @Override
                public void run() {
                    try {
                        applyOverridesToBuilder(bld);
                        sInSelfBuild.set(Boolean.TRUE);
                        CaptureRequest req = bld.build();
                        sInSelfBuild.set(Boolean.FALSE);
                        sess.setRepeatingRequest(req, cb, h);
                    } catch (Throwable t) {
                        sInSelfBuild.set(Boolean.FALSE);
                        XposedBridge.log("[KlimtX-HL] pushRepeatingRequest failed: " + t);
                    }
                }
            };
            if (h != null) h.post(r);
            else r.run();
        } catch (Throwable t) {
            XposedBridge.log("[KlimtX-HL] pushRepeatingRequest error: " + t);
        }
    }

    private static void applyOverridesToBuilder(CaptureRequest.Builder bld) {
        if (bld == null) return;
        // Never touch AF or zoom! Restore AE_MODE_ON explicitly when releasing fast shutter so
        // Xiaomi's shared CaptureRequest.Builder is never left stuck in CONTROL_AE_MODE_OFF.
        boolean inAfCooldown = sAfTriggered || System.currentTimeMillis() < sAfCooldownUntilMs;
        if (sRestoreAePending || (!sFastShutterEngaged && inAfCooldown)) {
            bld.set(CaptureRequest.CONTROL_AE_MODE, Integer.valueOf(CaptureRequest.CONTROL_AE_MODE_ON));
            bld.set(CaptureRequest.SENSOR_EXPOSURE_TIME, Long.valueOf(0L));
            sRestoreAePending = false;
            return;
        }
        if (HorizonState.isActive() && sFastShutterEngaged && sConfig.fastShutterMode > 0 && !inAfCooldown) {
            bld.set(CaptureRequest.CONTROL_AE_MODE, Integer.valueOf(CaptureRequest.CONTROL_AE_MODE_OFF));
            bld.set(CaptureRequest.SENSOR_EXPOSURE_TIME, Long.valueOf(sTargetExpNs));
            bld.set(CaptureRequest.SENSOR_SENSITIVITY, Integer.valueOf(sTargetIso));
        }
    }

    private static boolean isSupportedVideoModule(Object module) {
        if (module == null) return false;
        try {
            int idx = ((Integer) XposedHelpers.callMethod(module, "getModuleIndex")).intValue();
            if (idx != MODE_VIDEO && idx != MODE_PRO_VIDEO && idx != MODE_SUPER_NIGHT_VIDEO) {
                return false;
            }
            Object camMgr = XposedHelpers.getObjectField(module, "mCameraManager");
            if (camMgr != null) {
                boolean isFront = ((Boolean) XposedHelpers.callMethod(camMgr, "b0")).booleanValue();
                if (isFront) return false;
            }
            return true;
        } catch (Throwable t) {
            XposedBridge.log("[KlimtX-HL] isSupportedVideoModule check failed: " + t);
            return false;
        }
    }

    private static void syncConfig() {
        sConfig.reload();
        HorizonState.setMasterEnabled(sConfig.masterEnabled);
        HorizonState.setDisableStockEis(sConfig.disableStockEis);
    }

    private static boolean isCameraActivity(Object obj) {
        if (!(obj instanceof Activity)) return false;
        Class<?> cls = obj.getClass();
        while (cls != null) {
            String name = cls.getName();
            if (CAMERA_ACTIVITY.equals(name) || VIDEO_CAMERA_ACTIVITY.equals(name)) {
                return true;
            }
            cls = cls.getSuperclass();
        }
        return false;
    }

    private static void hookActivityLifecycle(ClassLoader cl) {
        // ActivityBase.onResume/onPause are final methods on com.android.camera.a
        try {
            Class<?> baseAct = XposedHelpers.findClass(ACTIVITY_BASE, cl);
            XposedHelpers.findAndHookMethod(baseAct, "onResume", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!isCameraActivity(param.thisObject)) return;
                    Activity act = (Activity) param.thisObject;
                    syncConfig();
                    ensureEngines(act);
                    XposedBridge.log("[KlimtX-HL] onResume " + act.getClass().getName()
                        + " master=" + HorizonState.isMasterEnabled());
                    if (sSensor != null && HorizonState.isMasterEnabled() && HorizonState.isInBackVideoMode()) {
                        sSensor.start();
                    }
                    if (sUi != null) sUi.attach(act);
                }
            });

            XposedHelpers.findAndHookMethod(baseAct, "onPause", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!isCameraActivity(param.thisObject)) return;
                    HorizonState.setRecording(false);
                    releaseFastShutter(false);
                    sActiveCam2 = null;
                    if (sSensor != null) sSensor.stop();
                    releaseProxy();
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("[KlimtX-HL] Activity lifecycle hook failed: " + t);
        }
    }

    private static void hookMediaRecorder() {
        try {
            XposedHelpers.findAndHookMethod(MediaRecorder.class, "setVideoSize",
                int.class, int.class, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        int w = (Integer) param.args[0];
                        int h = (Integer) param.args[1];
                        if (w > 0 && h > 0) {
                            sVideoW = w;
                            sVideoH = h;
                        }
                    }
                });
            XposedHelpers.findAndHookMethod(MediaRecorder.class, "setOrientationHint",
                int.class, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        sOrientationHint = (Integer) param.args[0];
                    }
                });
        } catch (Throwable t) {
            XposedBridge.log("[KlimtX-HL] MediaRecorder hook failed: " + t);
        }
    }

    private static void hookVideoModule(ClassLoader cl) {
        try {
            Class<?> videoMod = XposedHelpers.findClass(VIDEO_MODULE, cl);
            Class<?> videoBase = XposedHelpers.findClass(VIDEO_BASE, cl);

            XposedBridge.hookAllMethods(videoMod, "onActive", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    syncConfig();
                    boolean ok = isSupportedVideoModule(param.thisObject);
                    int idx = -1;
                    boolean isFront = false;
                    try {
                        idx = ((Integer) XposedHelpers.callMethod(param.thisObject, "getModuleIndex")).intValue();
                        Object camMgr = XposedHelpers.getObjectField(param.thisObject, "mCameraManager");
                        if (camMgr != null) isFront = ((Boolean) XposedHelpers.callMethod(camMgr, "b0")).booleanValue();
                    } catch (Throwable ignored) {}
                    XposedBridge.log("[KlimtX-HL] onActive ok=" + ok + " idx=" + idx + " front=" + isFront
                        + " master=" + HorizonState.isMasterEnabled());
                    HorizonState.setInBackVideoMode(ok);
                    if (ok && HorizonState.isMasterEnabled()) {
                        if (sSensor != null) sSensor.start();
                    } else {
                        releaseFastShutter(false);
                        if (sSensor != null) sSensor.stop();
                        releaseProxy();
                    }
                    if (sUi != null) sUi.refresh();
                }
            });

            XC_MethodHook deactivateHook = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    HorizonState.setInBackVideoMode(false);
                    HorizonState.setRecording(false);
                    releaseFastShutter(false);
                    sActiveCam2 = null;
                    if (sSensor != null) sSensor.stop();
                    releaseProxy();
                    if (sUi != null) sUi.refresh();
                }
            };
            XposedBridge.hookAllMethods(videoMod, "onInactive", deactivateHook);
            XposedBridge.hookAllMethods(videoMod, "onActionStop", deactivateHook);

            XposedBridge.hookAllMethods(videoBase, "startVideoRecording", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    HorizonState.setRecording(true);
                    if (sSensor != null && HorizonState.isActive()) {
                        sSensor.lockBaseOrientation();
                    }
                    if (sUi != null) sUi.refresh();
                }
            });

            XposedBridge.hookAllMethods(videoBase, "stopVideoRecording", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    HorizonState.setRecording(false);
                    if (sProxy != null) sProxy.onRecordingStopped();
                    if (sSensor != null && !HorizonState.isUserEnabled()) {
                        sSensor.unlockBaseOrientation();
                    }
                    if (sUi != null) sUi.refresh();
                }
            });

            XposedBridge.hookAllMethods(videoMod, "updateVideoStabilization", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!sDisableEisViaUpdate || param.args == null || param.args.length < 1) return;
                    if (!(param.args[0] instanceof Boolean)) return;
                    if (!HorizonState.isMasterEnabled() || !isSupportedVideoModule(param.thisObject)) return;
                    boolean orig = ((Boolean) param.args[0]).booleanValue();
                    if (!orig) return;
                    // Leave isEisOn() untouched so MTK fwkOpMode:0xf010 roleId:60 (0.6x) never SIGABRTs.
                    // Only disable stock EIS via CaptureRequest on non-UW (1x/tele) to eliminate 1.2x crop & ~35ms lag!
                    int actualId = -1;
                    try {
                        Object camMgr = XposedHelpers.getObjectField(param.thisObject, "mCameraManager");
                        if (camMgr != null) {
                            actualId = ((Integer) XposedHelpers.callMethod(camMgr, "getActualCameraId")).intValue();
                        }
                    } catch (Throwable ignored) {}
                    if (actualId == 3) {
                        XposedBridge.log("[KlimtX-HL] updateVideoStabilization: keep stock EIS on UW(id=3)");
                        return;
                    }
                    param.args[0] = Boolean.FALSE;
                    XposedBridge.log("[KlimtX-HL] updateVideoStabilization: EIS=OFF (OIS=ON) on id=" + actualId);
                }
            });

            XposedBridge.hookAllMethods(videoMod, "startRecordSession", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args == null || param.args.length < 2) return;
                    if (!(param.args[0] instanceof Surface) || !(param.args[1] instanceof Surface)) return;

                    syncConfig();
                    boolean ok = isSupportedVideoModule(param.thisObject);
                    HorizonState.setInBackVideoMode(ok);
                    XposedBridge.log("[KlimtX-HL] startRecordSession ok=" + ok
                        + " master=" + HorizonState.isMasterEnabled()
                        + " preview=" + param.args[0] + " record=" + param.args[1]);
                    if (!ok || !HorizonState.isMasterEnabled()) {
                        releaseProxy();
                        if (sUi != null) sUi.refresh();
                        return;
                    }

                    ensureEngines(AndroidAppHelper.currentApplication());
                    if (sSensor == null) return;
                    sSensor.start();

                    Surface realPreview = (Surface) param.args[0];
                    Surface realRecord = (Surface) param.args[1];

                    int vw = sVideoW > 0 ? sVideoW : 1920;
                    int vh = sVideoH > 0 ? sVideoH : 1080;

                    try {
                        releaseProxy();
                        HorizonGlProxy proxy = new HorizonGlProxy(
                            realPreview, realRecord,
                            vw, vh,
                            vw, vh,
                            sConfig, sSensor
                        );
                        sProxy = proxy;
                        param.args[0] = proxy.getPreviewInputSurface();
                        param.args[1] = proxy.getRecordInputSurface();
                        if (sUi != null) sUi.refresh();
                    } catch (Throwable t) {
                        XposedBridge.log("[KlimtX-HL] Proxy setup failed, falling back to stock: " + t);
                        releaseProxy();
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("[KlimtX-HL] VideoModule hook failed: " + t);
        }
    }

    private static void hookCaptureMetadata(ClassLoader cl) {
        try {
            Class<?> cam2Cls = XposedHelpers.findClass(MI_CAMERA2, cl);
            XposedBridge.hookAllMethods(cam2Cls, "p0", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (HorizonState.isInBackVideoMode()) {
                        sActiveCam2 = param.thisObject;
                        resolveCam2Fields(param.thisObject.getClass());
                    }
                }
            });

            Class<?> cbCls = XposedHelpers.findClass(MI_CAMERA2_CB, cl);
            XposedHelpers.findAndHookMethod(cbCls, "onCaptureCompleted",
                CameraCaptureSession.class, CaptureRequest.class, TotalCaptureResult.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!HorizonState.isInBackVideoMode() || sSensor == null) return;
                        TotalCaptureResult res = (TotalCaptureResult) param.args[2];
                        if (res == null) return;
                        Long exp = res.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                        Integer iso = res.get(CaptureResult.SENSOR_SENSITIVITY);
                        Long rs = res.get(CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW);
                        Float focal = res.get(CaptureResult.LENS_FOCAL_LENGTH);
                        Float zoom = res.get(CaptureResult.CONTROL_ZOOM_RATIO);
                        Integer aeMode = res.get(CaptureResult.CONTROL_AE_MODE);
                        Integer afState = res.get(CaptureResult.CONTROL_AF_STATE);

                        long expNs = exp != null ? exp.longValue() : 0L;
                        int isoVal = iso != null ? iso.intValue() : 0;
                        long rsNs = rs != null ? rs.longValue() : -1L;
                        float focalMm = focal != null ? focal.floatValue() : 0f;
                        float zoomVal = zoom != null ? zoom.floatValue() : 1f;

                        // Detect active AF scan / tap-to-focus so we IMMEDIATELY restore stock AE & pause fast shutter!
                        boolean afScanning = (afState != null && (afState.intValue() == CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN
                            || afState.intValue() == CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN));
                        long nowMs = System.currentTimeMillis();
                        if (afScanning && !sAfTriggered) {
                            sAfCooldownUntilMs = nowMs + AF_COOLDOWN_MS;
                            if (sFastShutterEngaged) {
                                XposedBridge.log("[KlimtX-HL] AF scan detected -> release fastShutter & restore AE");
                                releaseFastShutter(true);
                            }
                        }
                        sAfTriggered = afScanning;

                        // Detect zoom/lens transitions and back off repeating requests cleanly (prevents 2s freeze!)
                        if ((sPrevFocalMm > 0f && focalMm > 0f && Math.abs(focalMm - sPrevFocalMm) > 0.3f)
                            || Math.abs(zoomVal - sPrevZoomRatio) > 0.025f) {
                            sLastLensOrZoomChangeMs = nowMs;
                            if (sFastShutterEngaged) {
                                releaseFastShutter(true);
                            }
                        }
                        if (focalMm > 0f) sPrevFocalMm = focalMm;
                        sPrevZoomRatio = zoomVal;

                        sSensor.updateCaptureMetadata(expNs, isoVal, rsNs, focalMm, zoomVal, 0f);
                        Long cam2Ts = res.get(CaptureResult.SENSOR_TIMESTAMP);
                        if (cam2Ts != null) sSensor.updateCam2Timestamp(cam2Ts.longValue());

                        // Update ambient EV baseline only while stock AE is driving exposure
                        if ((aeMode == null || aeMode.intValue() != CaptureRequest.CONTROL_AE_MODE_OFF)
                            && expNs > 0L && isoVal > 0) {
                            double ev = (double) expNs * (double) isoVal;
                            if (sAmbientEvNsIso <= 0.0) sAmbientEvNsIso = ev;
                            else sAmbientEvNsIso += 0.25 * (ev - sAmbientEvNsIso);
                        }

                        updateDynamicFastShutter(expNs, focalMm);
                    }
                });
        } catch (Throwable t) {
            XposedBridge.log("[KlimtX-HL] Capture metadata hook failed: " + t);
        }
    }

    private static void updateDynamicFastShutter(long lastExpNs, float focalMm) {
        if (!HorizonState.isActive() || sConfig == null || sConfig.fastShutterMode == HorizonConfig.SHUTTER_OFF) {
            if (sFastShutterEngaged) releaseFastShutter(true);
            return;
        }
        if (sAmbientEvNsIso <= 0.0 || sSensor == null) return;

        long nowMs = System.currentTimeMillis();
        // Never fight zoom/lens switch or active touch-to-focus!
        if ((nowMs - sLastLensOrZoomChangeMs) < LENS_ZOOM_COOLDOWN_MS || sAfTriggered || nowMs < sAfCooldownUntilMs) {
            return;
        }
        float w = sSensor.getAngularSpeedRadPerSec();
        int mode = sConfig.fastShutterMode;
        boolean wantFast = false;
        long targetExp = EXP_120_NS;

        if (mode == HorizonConfig.SHUTTER_AUTO) {
            if (w >= AUTO_SHUTTER_ON_RAD) {
                sLastMotionAboveMs = nowMs;
                wantFast = true;
            } else if (sFastShutterEngaged && (w > AUTO_SHUTTER_OFF_RAD || (nowMs - sLastMotionAboveMs) < FAST_SHUTTER_HOLD_MS)) {
                wantFast = true;
            }
            if (wantFast) {
                // Ramp shutter 1/120s -> 1/500s smoothly as spin speed climbs from 57°/s -> 200°/s
                float t = Math.max(0f, Math.min(1f, (w - AUTO_SHUTTER_ON_RAD) / 2.5f));
                long fastest = (w > 2.6f) ? EXP_500_NS : EXP_320_NS;
                targetExp = (long) (EXP_120_NS + t * (fastest - EXP_120_NS));
                // Don't force noisy max ISO on 0.6x indoors: clamp shutter so ISO stays reasonable when possible
                int maxIso = (focalMm > 0f && focalMm < 3.5f) ? 3200 : 6400;
                long minExpForIso = (long) Math.ceil(sAmbientEvNsIso / (double) maxIso);
                if (minExpForIso > targetExp && minExpForIso < EXP_120_NS) {
                    targetExp = minExpForIso;
                }
            }
        } else if (mode == HorizonConfig.SHUTTER_ACTION_120) {
            if (lastExpNs > EXP_120_NS + 500_000L || sFastShutterEngaged) {
                wantFast = true;
                float t = Math.max(0f, Math.min(1f, (w - AUTO_SHUTTER_ON_RAD) / 2.5f));
                targetExp = (long) (EXP_120_NS + t * (EXP_320_NS - EXP_120_NS));
            }
        }

        if (wantFast) {
            // In bright light where AE already chose faster than target, don't override
            if (!sFastShutterEngaged && lastExpNs > 0L && lastExpNs <= targetExp) {
                return;
            }
            int maxIso = (focalMm > 0f && focalMm < 3.5f) ? 3200 : 6400;
            int targetIso = (int) Math.round(sAmbientEvNsIso / (double) targetExp);
            targetIso = Math.max(50, Math.min(maxIso, targetIso));

            boolean entering = !sFastShutterEngaged;
            boolean changed = entering
                || Math.abs(targetExp - sTargetExpNs) > 1_000_000L
                || Math.abs(targetIso - sTargetIso) > (sTargetIso * 0.25);

            sTargetExpNs = targetExp;
            sTargetIso = targetIso;
            sFastShutterEngaged = true;

            if (changed && (nowMs - sLastShutterPushMs >= SHUTTER_UPDATE_MIN_MS)) {
                sLastShutterPushMs = nowMs;
                if (entering) {
                    XposedBridge.log("[KlimtX-HL] fastShutter ON exp="
                        + String.format("%.1f", targetExp / 1e6) + "ms iso=" + targetIso
                        + " w=" + String.format("%.0f", Math.toDegrees(w)) + "deg/s");
                }
                pushRepeatingRequestAsync();
            }
        } else if (sFastShutterEngaged) {
            sLastShutterPushMs = nowMs;
            XposedBridge.log("[KlimtX-HL] fastShutter OFF -> explicitly restoring AE_MODE_ON");
            releaseFastShutter(true);
        }
    }

    private static void hookStockEisAndShutter() {
        try {
            XposedHelpers.findAndHookMethod(CaptureRequest.Builder.class, "set",
                CaptureRequest.Key.class, Object.class, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(sInSelfBuild.get())) return;
                        Object keyObj = param.args[0];
                        if (!(keyObj instanceof CaptureRequest.Key)) return;
                        CaptureRequest.Key<?> key = (CaptureRequest.Key<?>) keyObj;

                        if (CaptureRequest.CONTROL_AF_TRIGGER.equals(key)
                            && Integer.valueOf(CaptureRequest.CONTROL_AF_TRIGGER_START).equals(param.args[1])) {
                            sAfCooldownUntilMs = System.currentTimeMillis() + AF_COOLDOWN_MS;
                            if (sFastShutterEngaged) {
                                XposedBridge.log("[KlimtX-HL] AF_TRIGGER_START -> pause fastShutter & restore AE");
                                sFastShutterEngaged = false;
                                sRestoreAePending = true;
                            }
                        }
                        if (HorizonState.isMasterEnabled() && HorizonState.isInBackVideoMode() && sConfig.disableStockEis) {
                            if (TAG_SUPER_EIS.equals(key.getName())) {
                                param.args[1] = Boolean.FALSE;
                            } else if (CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE.equals(key)
                                && (sPrevFocalMm <= 0f || sPrevFocalMm >= 3.5f)) {
                                param.args[1] = Integer.valueOf(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON);
                            }
                        }
                        boolean inAfCooldown = sAfTriggered || System.currentTimeMillis() < sAfCooldownUntilMs;
                        if (HorizonState.isActive() && sFastShutterEngaged && sConfig.fastShutterMode > 0 && !inAfCooldown) {
                            if (CaptureRequest.CONTROL_AE_MODE.equals(key)) {
                                param.args[1] = Integer.valueOf(CaptureRequest.CONTROL_AE_MODE_OFF);
                            } else if (CaptureRequest.SENSOR_EXPOSURE_TIME.equals(key)) {
                                param.args[1] = Long.valueOf(sTargetExpNs);
                            } else if (CaptureRequest.SENSOR_SENSITIVITY.equals(key)) {
                                param.args[1] = Integer.valueOf(sTargetIso);
                            }
                        }
                    }
                });

            XposedHelpers.findAndHookMethod(CaptureRequest.Builder.class, "build",
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(sInSelfBuild.get())) return;
                        if (!HorizonState.isActive()) return;
                        if ((System.currentTimeMillis() - sLastLensOrZoomChangeMs) < LENS_ZOOM_COOLDOWN_MS) return;
                        if (!(param.thisObject instanceof CaptureRequest.Builder)) return;
                        CaptureRequest.Builder bld = (CaptureRequest.Builder) param.thisObject;
                        sInSelfBuild.set(Boolean.TRUE);
                        try {
                            applyOverridesToBuilder(bld);
                        } catch (Throwable ignored) {
                        } finally {
                            sInSelfBuild.set(Boolean.FALSE);
                        }
                    }
                });
        } catch (Throwable t) {
            XposedBridge.log("[KlimtX-HL] Stock EIS/Shutter hook failed: " + t);
        }
    }
}
