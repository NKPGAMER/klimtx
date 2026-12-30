//! JNI bridge for dev.apps.klimtx.grip.GripNativeEngine + host unit tests.

pub mod model;
pub mod pipeline;

// --- Minimal JNI bindings (zero jni crate needed!) ---
#[cfg(target_os = "android")]
mod jni_bridge {
    use super::model::{Condition, Pose, Sample, SampleSource, NUM_CLASSES, NUM_FEATURES};
    use super::pipeline::{GripPipeline, SensorInput};
    use std::ffi::{CStr, CString};
    use std::os::raw::{c_char, c_float, c_int, c_long, c_void};
    use std::sync::{Mutex, OnceLock};

    static ENGINE: OnceLock<Mutex<GripPipeline>> = OnceLock::new();

    fn engine() -> &'static Mutex<GripPipeline> {
        ENGINE.get_or_init(|| Mutex::new(GripPipeline::new()))
    }

    type JNIEnv = *mut *const *const c_void;
    type JClass = *mut c_void;
    type JString = *mut c_void;
    type JFloatArray = *mut c_void;
    type JIntArray = *mut c_void;

    // Exact slot indices verified from Android NDK r26d jni.h:
    //   167: NewStringUTF
    //   169: GetStringUTFChars
    //   170: ReleaseStringUTFChars
    //   171: GetArrayLength
    //   189: GetFloatArrayElements
    //   197: ReleaseFloatArrayElements
    //   211: SetIntArrayRegion
    //   213: SetFloatArrayRegion
    unsafe fn fn_ptr(env: JNIEnv, idx: usize) -> *const c_void {
        let table = *env;
        *table.add(idx)
    }

    unsafe fn jstr_to_rust(env: JNIEnv, js: JString) -> String {
        if js.is_null() {
            return String::new();
        }
        let get_fn: unsafe extern "C" fn(JNIEnv, JString, *mut u8) -> *const c_char =
            std::mem::transmute(fn_ptr(env, 169));
        let rel_fn: unsafe extern "C" fn(JNIEnv, JString, *const c_char) =
            std::mem::transmute(fn_ptr(env, 170));
        let p = get_fn(env, js, std::ptr::null_mut());
        if p.is_null() {
            return String::new();
        }
        let s = CStr::from_ptr(p).to_string_lossy().into_owned();
        rel_fn(env, js, p);
        s
    }

    unsafe fn rust_to_jstr(env: JNIEnv, s: &str) -> JString {
        let new_fn: unsafe extern "C" fn(JNIEnv, *const c_char) -> JString =
            std::mem::transmute(fn_ptr(env, 167));
        let c = CString::new(s).unwrap_or_else(|_| CString::new("").unwrap());
        new_fn(env, c.as_ptr())
    }

    unsafe fn read_float_array(env: JNIEnv, arr: JFloatArray) -> Vec<f32> {
        if arr.is_null() {
            return Vec::new();
        }
        let len_fn: unsafe extern "C" fn(JNIEnv, *mut c_void) -> c_int =
            std::mem::transmute(fn_ptr(env, 171));
        let get_fn: unsafe extern "C" fn(JNIEnv, JFloatArray, *mut u8) -> *mut c_float =
            std::mem::transmute(fn_ptr(env, 189));
        let rel_fn: unsafe extern "C" fn(JNIEnv, JFloatArray, *mut c_float, c_int) =
            std::mem::transmute(fn_ptr(env, 197));
        let len = len_fn(env, arr) as usize;
        if len == 0 {
            return Vec::new();
        }
        let ptr = get_fn(env, arr, std::ptr::null_mut());
        if ptr.is_null() {
            return Vec::new();
        }
        let out = std::slice::from_raw_parts(ptr, len).to_vec();
        rel_fn(env, arr, ptr, 2); // JNI_ABORT (read-only)
        out
    }

    unsafe fn write_float_array(env: JNIEnv, arr: JFloatArray, data: &[f32]) {
        if arr.is_null() {
            return;
        }
        let len_fn: unsafe extern "C" fn(JNIEnv, *mut c_void) -> c_int =
            std::mem::transmute(fn_ptr(env, 171));
        let set_fn: unsafe extern "C" fn(JNIEnv, JFloatArray, c_int, c_int, *const c_float) =
            std::mem::transmute(fn_ptr(env, 213));
        let cap = len_fn(env, arr).max(0) as usize;
        let n = data.len().min(cap);
        if n > 0 {
            set_fn(env, arr, 0, n as c_int, data.as_ptr());
        }
    }

    unsafe fn write_int_array(env: JNIEnv, arr: JIntArray, data: &[c_int]) {
        if arr.is_null() {
            return;
        }
        let len_fn: unsafe extern "C" fn(JNIEnv, *mut c_void) -> c_int =
            std::mem::transmute(fn_ptr(env, 171));
        let set_fn: unsafe extern "C" fn(JNIEnv, JIntArray, c_int, c_int, *const c_int) =
            std::mem::transmute(fn_ptr(env, 211));
        let cap = len_fn(env, arr).max(0) as usize;
        let n = data.len().min(cap);
        if n > 0 {
            set_fn(env, arr, 0, n as c_int, data.as_ptr());
        }
    }

    #[no_mangle]
    pub unsafe extern "C" fn Java_dev_apps_klimtx_grip_GripNativeEngine_nativeReset(
        _env: JNIEnv,
        _cls: JClass,
    ) {
        if let Ok(mut e) = engine().lock() {
            *e = GripPipeline::new();
        }
    }

    #[no_mangle]
    pub unsafe extern "C" fn Java_dev_apps_klimtx_grip_GripNativeEngine_nativeSetConfig(
        _env: JNIEnv,
        _cls: JClass,
        debounce_ms: c_int,
        invert_tilt: u8,
        override_mode: c_int,
    ) {
        if let Ok(mut e) = engine().lock() {
            e.debounce_ms = debounce_ms.clamp(0, 2000);
            e.invert_tilt = invert_tilt != 0;
            e.set_override(override_mode.clamp(0, 2) as u8);
        }
    }

    /// Input array layout (19 floats):
    ///  0..3: gx, gy, gz
    ///  3..6: lax, lay, laz
    ///  6: has_lin_acc (0/1)
    ///  7..10: gyx, gyy, gyz
    /// 10: prox_valid (0/1)  11: prox_near (0/1)
    /// 12: imu_valid (0/1)   13: imu_state  14: imu_conf  15: imu_moment
    /// 16: sar_valid (0/1)   17: sar0       18: sar1
    /// Output outF layout (24 floats):
    ///  0: score  1: conf  2: hold_progress  3: roll_deg  4: pitch_deg
    ///  5: lin_rms  6: lin_hp_rms  7: gyro_rms  8: arc_score  9: arc_conf
    /// 10..22: features[12]
    /// 22: last_loss  23: last_acc
    /// Output outI layout (8 ints):
    ///  0: raw_side  1: stable_side  2: side_changed (0/1)  3: pose (0..4, 255)
    ///  4: gate      5: noise_flags  6: pickup_active (0/1) 7: one_hand_collected (0/1)
    #[no_mangle]
    pub unsafe extern "C" fn Java_dev_apps_klimtx_grip_GripNativeEngine_nativeStep(
        env: JNIEnv,
        _cls: JClass,
        ts_ms: c_long,
        flags: c_int,
        inp_arr: JFloatArray,
        out_f: JFloatArray,
        out_i: JIntArray,
    ) {
        let v = read_float_array(env, inp_arr);
        if v.len() < 19 {
            return;
        }
        let inp = SensorInput {
            ts_ms: ts_ms as i64,
            flags: flags as u32,
            gx: v[0],
            gy: v[1],
            gz: v[2],
            lax: v[3],
            lay: v[4],
            laz: v[5],
            has_lin_acc: v[6] > 0.5,
            gyx: v[7],
            gyy: v[8],
            gyz: v[9],
            prox_valid: v[10] > 0.5,
            prox_near: v[11] > 0.5,
            imu_valid: v[12] > 0.5,
            imu_state: v[13],
            imu_conf: v[14],
            imu_moment: v[15],
            sar_valid: v[16] > 0.5,
            sar0: v[17],
            sar1: v[18],
        };
        if let Ok(mut e) = engine().lock() {
            let o = e.step(&inp);
            let mut rf = [0.0f32; 24];
            rf[0] = o.score;
            rf[1] = o.confidence;
            rf[2] = o.hold_progress;
            rf[3] = o.roll_deg;
            rf[4] = o.pitch_deg;
            rf[5] = o.lin_rms;
            rf[6] = o.lin_hp_rms;
            rf[7] = o.gyro_rms;
            rf[8] = o.arc_score;
            rf[9] = o.arc_conf;
            rf[10..22].copy_from_slice(&o.features);
            rf[22] = e.dataset.model.last_loss;
            rf[23] = e.dataset.model.last_acc;
            write_float_array(env, out_f, &rf);
            let ri: [c_int; 8] = [
                o.raw_side as c_int,
                o.stable_side as c_int,
                if o.side_changed { 1 } else { 0 },
                o.pose as c_int,
                o.gate as c_int,
                o.noise_flags as c_int,
                if o.pickup_active { 1 } else { 0 },
                if o.one_hand_collected { 1 } else { 0 },
            ];
            write_int_array(env, out_i, &ri);
        }
    }

    #[no_mangle]
    pub unsafe extern "C" fn Java_dev_apps_klimtx_grip_GripNativeEngine_nativeFeedSwipeArc(
        env: JNIEnv,
        _cls: JClass,
        xy_arr: JFloatArray,
        ts_ms: c_long,
        out_score_conf: JFloatArray,
    ) {
        let flat = read_float_array(env, xy_arr);
        let mut pts = Vec::with_capacity(flat.len() / 2);
        let mut i = 0;
        while i + 1 < flat.len() {
            pts.push((flat[i], flat[i + 1]));
            i += 2;
        }
        if let Ok(mut e) = engine().lock() {
            let r = e.feed_swipe_arc(&pts, ts_ms as i64);
            write_float_array(env, out_score_conf, &[r.score, r.conf]);
        }
    }

    #[no_mangle]
    pub unsafe extern "C" fn Java_dev_apps_klimtx_grip_GripNativeEngine_nativeAddSample(
        env: JNIEnv,
        _cls: JClass,
        pose_id: c_int,
        src_id: c_int,
        cond_id: c_int,
        ts_ms: c_long,
        feat_arr: JFloatArray,
    ) -> c_int {
        let Some(pose) = Pose::from_u8(pose_id as u8) else { return 0 };
        let f = read_float_array(env, feat_arr);
        if f.len() < NUM_FEATURES {
            return 0;
        }
        let mut feat = [0.0f32; NUM_FEATURES];
        feat.copy_from_slice(&f[..NUM_FEATURES]);
        if let Ok(mut e) = engine().lock() {
            e.dataset.add_sample(Sample {
                pose,
                source: SampleSource::from_u8(src_id as u8),
                cond: Condition::from_u8(cond_id as u8),
                ts_ms: ts_ms as i64,
                feat,
            });
            return e.dataset.samples.len() as c_int;
        }
        0
    }

    #[no_mangle]
    pub unsafe extern "C" fn Java_dev_apps_klimtx_grip_GripNativeEngine_nativeRetrain(
        _env: JNIEnv,
        _cls: JClass,
    ) -> u8 {
        if let Ok(mut e) = engine().lock() {
            return if e.dataset.retrain() { 1 } else { 0 };
        }
        0
    }

    #[no_mangle]
    pub unsafe extern "C" fn Java_dev_apps_klimtx_grip_GripNativeEngine_nativeClearModel(
        _env: JNIEnv,
        _cls: JClass,
    ) {
        if let Ok(mut e) = engine().lock() {
            e.dataset.clear_all();
        }
    }

    #[no_mangle]
    pub unsafe extern "C" fn Java_dev_apps_klimtx_grip_GripNativeEngine_nativeClearSource(
        _env: JNIEnv,
        _cls: JClass,
        src_id: c_int,
    ) -> c_int {
        if let Ok(mut e) = engine().lock() {
            let n = e.dataset.clear_source(SampleSource::from_u8(src_id as u8));
            e.dataset.retrain();
            return n as c_int;
        }
        0
    }

    /// Writes [L, R, FLAT, UP, LAND, TRAIN_SRC, CONFIRM_SRC, ONE_HAND_SRC, TRAINED_POSES, MLP_TRAINED]
    #[no_mangle]
    pub unsafe extern "C" fn Java_dev_apps_klimtx_grip_GripNativeEngine_nativeGetStats(
        env: JNIEnv,
        _cls: JClass,
        out_stats: JIntArray,
        out_metrics: JFloatArray,
    ) {
        if let Ok(e) = engine().lock() {
            let c = e.dataset.counts();
            let (st, sc, soh) = e.dataset.source_counts();
            let s: [c_int; 10] = [
                c[0] as c_int,
                c[1] as c_int,
                c[2] as c_int,
                c[3] as c_int,
                c[4] as c_int,
                st as c_int,
                sc as c_int,
                soh as c_int,
                e.dataset.trained_pose_count() as c_int,
                if e.dataset.model.trained { 1 } else { 0 },
            ];
            write_int_array(env, out_stats, &s);
            write_float_array(env, out_metrics, &[e.dataset.model.last_loss, e.dataset.model.last_acc]);
        }
    }

    #[no_mangle]
    pub unsafe extern "C" fn Java_dev_apps_klimtx_grip_GripNativeEngine_nativeExportJson(
        env: JNIEnv,
        _cls: JClass,
    ) -> JString {
        let json = engine()
            .lock()
            .map(|e| e.dataset.to_json())
            .unwrap_or_else(|_| "{}".to_string());
        rust_to_jstr(env, &json)
    }

    #[no_mangle]
    pub unsafe extern "C" fn Java_dev_apps_klimtx_grip_GripNativeEngine_nativeImportJson(
        env: JNIEnv,
        _cls: JClass,
        jjson: JString,
        merge: u8,
    ) -> c_int {
        let json = jstr_to_rust(env, jjson);
        if let Ok(mut e) = engine().lock() {
            return match e.dataset.import_json(&json, merge != 0) {
                Ok(n) => n as c_int,
                Err(_) => -1,
            };
        }
        -1
    }

    #[no_mangle]
    pub unsafe extern "C" fn Java_dev_apps_klimtx_grip_GripNativeEngine_nativePredictPose(
        env: JNIEnv,
        _cls: JClass,
        feat_arr: JFloatArray,
        out_probs: JFloatArray,
    ) -> c_int {
        let f = read_float_array(env, feat_arr);
        if f.len() < NUM_FEATURES {
            return 255;
        }
        let mut feat = [0.0f32; NUM_FEATURES];
        feat.copy_from_slice(&f[..NUM_FEATURES]);
        if let Ok(e) = engine().lock() {
            let p = e.dataset.predict(&feat);
            let mut buf = [0.0f32; NUM_CLASSES + 2];
            buf[..NUM_CLASSES].copy_from_slice(&p.probs);
            buf[NUM_CLASSES] = p.confidence;
            buf[NUM_CLASSES + 1] = p.lr_margin;
            write_float_array(env, out_probs, &buf);
            return if p.valid { p.pose as c_int } else { 255 };
        }
        255
    }

}

#[cfg(test)]
mod tests {
    use super::model::*;
    use super::pipeline::*;

    fn mk_sample(pose: Pose, src: SampleSource, roll: f32, pitch: f32, gz: f32, gy: f32, imu_st: f32, imu_m: f32) -> Sample {
        Sample {
            pose,
            source: src,
            cond: Condition::Still,
            ts_ms: 100,
            feat: [roll, pitch, gz, gy, 0.05, 0.02, 0.1, imu_st, imu_m, 0.0, 0.0, 0.0],
        }
    }

    #[test]
    fn mlp_trains_classifies_and_roundtrips_json() {
        let mut ds = Dataset::default();
        for i in 0..20 {
            let jitter = (i % 5) as f32 * 0.4 - 0.8;
            ds.add_sample(mk_sample(Pose::Left, SampleSource::Train, 14.0 + jitter, 58.0, 4.8, 8.2, 1.0, 3.2));
            ds.add_sample(mk_sample(Pose::Right, SampleSource::Train, -14.0 + jitter, 58.0, 4.8, 8.2, 2.0, -3.2));
            ds.add_sample(mk_sample(Pose::DeskFlat, SampleSource::Train, jitter * 0.3, 0.5, 9.8, 0.1, -1.0, 0.0));
            ds.add_sample(mk_sample(Pose::Upright, SampleSource::Train, jitter * 0.2, 86.0, 0.7, 9.7, 0.0, 0.0));
            ds.add_sample(mk_sample(Pose::Landscape, SampleSource::Train, 85.0 + jitter, 5.0, 1.0, 0.5, 0.0, 0.0));
        }
        assert!(ds.retrain());
        assert!(ds.model.last_acc > 0.95, "acc={}", ds.model.last_acc);

        let p_l = ds.predict(&[14.5, 57.5, 4.9, 8.1, 0.04, 0.01, 0.1, 1.0, 3.0, 0.0, 0.0, 0.0]);
        assert_eq!(p_l.pose, Pose::Left as u8);
        assert!(p_l.lr_margin < -0.5);

        let p_r = ds.predict(&[-15.0, 58.5, 4.7, 8.2, 0.04, 0.01, 0.1, 2.0, -3.1, 0.0, 0.0, 0.0]);
        assert_eq!(p_r.pose, Pose::Right as u8);
        assert!(p_r.lr_margin > 0.5);

        // JSON export/import round-trip (replace & merge)
        let json = ds.to_json();
        let mut ds2 = Dataset::default();
        let imported = ds2.import_json(&json, false).expect("import ok");
        assert_eq!(imported, 100);
        assert!(ds2.model.trained);
        assert_eq!(ds2.predict(&[14.5, 57.5, 4.9, 8.1, 0.04, 0.01, 0.1, 1.0, 3.0, 0.0, 0.0, 0.0]).pose, Pose::Left as u8);

        // Clear only ONE_HAND samples
        ds2.add_sample(mk_sample(Pose::Left, SampleSource::OneHand, 12.0, 55.0, 4.8, 8.2, 1.0, 2.5));
        assert_eq!(ds2.clear_source(SampleSource::OneHand), 1);
        assert_eq!(ds2.samples.len(), 100);
    }

    #[test]
    fn swipe_arc_detects_left_and_right_thumb_pivots() {
        // Right thumb pivot at (1.0, 0.9), radius 0.65, swiping up
        let mut right_pts = Vec::new();
        for i in 0..10 {
            let deg = 165.0 - i as f32 * 6.5;
            let rad = deg.to_radians();
            right_pts.push((1.0 + 0.65 * rad.cos(), 0.9 - 0.65 * rad.sin()));
        }
        let r = estimate_swipe_arc(&right_pts);
        assert!(r.conf > 0.2 && r.score > 0.3, "right arc: {:?}", r);

        // Left thumb pivot at (0.0, 0.9), radius 0.65, swiping up
        let mut left_pts = Vec::new();
        for i in 0..10 {
            let deg = 15.0 + i as f32 * 6.5;
            let rad = deg.to_radians();
            left_pts.push((0.0 + 0.65 * rad.cos(), 0.9 - 0.65 * rad.sin()));
        }
        let l = estimate_swipe_arc(&left_pts);
        assert!(l.conf > 0.2 && l.score < -0.3, "left arc: {:?}", l);

        // Straight swipe -> low confidence 0
        let straight: Vec<(f32, f32)> = (0..10).map(|i| (0.5, 0.8 - i as f32 * 0.05)).collect();
        assert_eq!(estimate_swipe_arc(&straight).conf, 0.0);
    }

    #[test]
    fn layered_gates_one_hand_pocket_and_vibration_noise() {
        let mut pipe = GripPipeline::new();
        // 1. One-handed mode forces LEFT and collects ONE_HAND sample
        let mut inp = SensorInput {
            ts_ms: 2000,
            flags: FLAG_ONE_HAND_LEFT,
            gx: -2.0, gy: 8.0, gz: 5.0,
            has_lin_acc: true,
            ..SensorInput::default()
        };
        let o1 = pipe.step(&inp);
        assert_eq!(o1.gate, GATE_ONE_HAND_L);
        assert_eq!(o1.stable_side, SIDE_LEFT);
        assert!(o1.one_hand_collected);

        // 2. Landscape freezes side
        inp.ts_ms = 2020;
        inp.flags = FLAG_LANDSCAPE;
        let o2 = pipe.step(&inp);
        assert_eq!(o2.gate, GATE_LANDSCAPE);
        assert_eq!(o2.stable_side, SIDE_LEFT);

        // 3. Pocket proximity freezes side
        inp.ts_ms = 2040;
        inp.flags = 0;
        inp.prox_valid = true;
        inp.prox_near = true;
        let o3 = pipe.step(&inp);
        assert_eq!(o3.gate, GATE_POCKET);
        assert_eq!(o3.stable_side, SIDE_LEFT);

        // 4. High-frequency alternating linear_acc with low gyro -> NOISE_VIB (slower hold, still switches!)
        inp.prox_near = false;
        let mut saw_vib = false;
        for i in 0..24 {
            inp.ts_ms = 2100 + i * 20;
            inp.lax = if i % 2 == 0 { 1.4 } else { -1.4 };
            inp.lay = 0.0;
            inp.laz = 0.0;
            let o = pipe.step(&inp);
            if (o.noise_flags & NOISE_VIB) != 0 {
                saw_vib = true;
            }
        }
        assert!(saw_vib, "expected NOISE_VIB on high-frequency chatter");

        // Ensure real vibrating call can STILL switch sides after longer hold instead of freezing forever
        let mut switched_under_vib = false;
        for i in 0..100 {
            inp.ts_ms = 2600 + i * 25;
            inp.gx = -3.4;
            inp.gy = 7.6;
            inp.gz = 5.0;
            inp.lax = if i % 2 == 0 { 1.2 } else { -1.2 };
            let o = pipe.step(&inp);
            if o.stable_side == SIDE_RIGHT {
                switched_under_vib = true;
                break;
            }
        }
        assert!(switched_under_vib, "must still switch to RIGHT during sustained call vibration");
    }

    #[test]
    fn sample_cap_allows_above_600_per_class() {
        let mut ds = Dataset::default();
        for i in 0..900 {
            ds.add_sample(mk_sample(Pose::Left, SampleSource::Train, 14.0, 58.0, 4.8, 8.2, 1.0, 3.2));
            let _ = i;
        }
        assert_eq!(ds.counts()[Pose::Left as usize], 900);
    }

    #[test]
    fn pickup_settles_before_switching() {
        let mut pipe = GripPipeline::new();
        // Start flat on desk
        let flat = SensorInput {
            ts_ms: 1000, gx: 0.0, gy: 0.0, gz: 9.8, has_lin_acc: true, ..SensorInput::default()
        };
        assert_eq!(pipe.step(&flat).gate, GATE_DESK_FLAT);

        // Lift into right hand tilt
        let lift = SensorInput {
            ts_ms: 1050, gx: -3.0, gy: 7.8, gz: 5.0, lax: 1.0, lay: 0.5, laz: 0.5,
            has_lin_acc: true, gyx: 0.9, gyy: 0.3, gyz: 0.2, ..SensorInput::default()
        };
        let o = pipe.step(&lift);
        assert!(o.pickup_active);
        assert_eq!(o.stable_side, SIDE_UNKNOWN);

        // After settling window + debounce, switches cleanly to RIGHT
        let mut switched = false;
        for i in 0..60 {
            let steady = SensorInput {
                ts_ms: 1450 + i * 20, gx: -3.0, gy: 7.8, gz: 5.0, has_lin_acc: true,
                ..SensorInput::default()
            };
            let st = pipe.step(&steady);
            if st.stable_side == SIDE_RIGHT {
                switched = true;
                break;
            }
        }
        assert!(switched, "expected switch to RIGHT after pick-up settled");
    }

    #[test]
    fn sar_relative_tracking_resists_dc_drift() {
        let mut pipe = GripPipeline::new();
        let mut inp = SensorInput {
            ts_ms: 100, gx: 0.0, gy: 0.0, gz: 9.8, has_lin_acc: true,
            sar_valid: true, sar0: -60000.0, sar1: -60000.0, ..SensorInput::default()
        };
        let o1 = pipe.step(&inp);
        assert_eq!(o1.features[9], 0.0); // sar_diff == 0 even at -60000 DC offset
        inp.ts_ms = 120;
        inp.sar0 = -64000.0;
        inp.sar1 = -64000.0;
        let o2 = pipe.step(&inp);
        assert_eq!(o2.features[9], 0.0); // equal DC drift cancels completely
    }
}
