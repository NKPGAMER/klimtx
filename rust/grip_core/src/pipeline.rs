//! Layered Grip-Aware DSP & decision pipeline:
//! Layer 1: Device settings gate (one-handed mode, landscape, car mode, dock, peripherals, etc.)
//! Layer 2: Signal processing (gravity/linear_acc separation, vibration & speaker noise rejection,
//!          relative SAR baseline tracking, 2D circle-fit swipe arc estimation)
//! Layer 3: Hard states (pocket/proximity, desk flat, upright/stand) + pick-up settling window
//! Layer 4: Hybrid rule + TinyML MLP fusion + dual-threshold hysteresis + adaptive hold timer

use crate::model::{Condition, Dataset, Pose, Sample, SampleSource, NUM_FEATURES};
use std::collections::VecDeque;

// Device setting flags bitmask passed from Android Java layer
pub const FLAG_LANDSCAPE: u32 = 1 << 0;
pub const FLAG_CAR_MODE: u32 = 1 << 1;
pub const FLAG_DOCK: u32 = 1 << 2;
pub const FLAG_PERIPHERAL: u32 = 1 << 3;
pub const FLAG_EXT_DISPLAY: u32 = 1 << 4;
pub const FLAG_MULTI_WINDOW: u32 = 1 << 5;
pub const FLAG_A11Y_EXPLORE: u32 = 1 << 6;
pub const FLAG_ONE_HAND_LEFT: u32 = 1 << 7;
pub const FLAG_ONE_HAND_RIGHT: u32 = 1 << 8;
pub const FLAG_SPEAKER_ACTIVE: u32 = 1 << 9;
pub const FLAG_MEDIA_ACTIVE: u32 = 1 << 10;
pub const FLAG_CALL_AUDIO_MODE: u32 = 1 << 11;
pub const FLAG_SELF_VIBRATING: u32 = 1 << 12;

// Side codes (match GripEngine.Side ordinals)
pub const SIDE_UNKNOWN: u8 = 0;
pub const SIDE_LEFT: u8 = 1;
pub const SIDE_RIGHT: u8 = 2;

// Bypass / Hard-state codes
pub const GATE_NONE: u8 = 0;
pub const GATE_LANDSCAPE: u8 = 1;
pub const GATE_CAR_MODE: u8 = 2;
pub const GATE_DOCK: u8 = 3;
pub const GATE_PERIPHERAL: u8 = 4;
pub const GATE_EXT_DISPLAY: u8 = 5;
pub const GATE_MULTI_WINDOW: u8 = 6;
pub const GATE_A11Y_EXPLORE: u8 = 7;
pub const GATE_ONE_HAND_L: u8 = 8;
pub const GATE_ONE_HAND_R: u8 = 9;
pub const GATE_POCKET: u8 = 10;
pub const GATE_DESK_FLAT: u8 = 11;
pub const GATE_STAND: u8 = 12;

// Noise flags bitmask
pub const NOISE_NONE: u32 = 0;
pub const NOISE_VIB: u32 = 1 << 0;
pub const NOISE_SPK: u32 = 1 << 1;
pub const NOISE_SHAKE: u32 = 1 << 2;

// Tuning constants
const ENTER_THRESHOLD: f32 = 0.24;
const EXIT_THRESHOLD: f32 = 0.12;
const DEADZONE_DEG: f32 = 2.6;
const SATURATE_DEG: f32 = 16.0;
const SHAKE_GYRO_RAD: f32 = 2.4;
const PICKUP_SETTLE_MS: i64 = 350;
const ONE_HAND_COLLECT_MS: i64 = 1500;
const ARC_DECAY_MS: i64 = 4000;
const DSP_WINDOW: usize = 24;

#[derive(Clone, Debug, Default)]
pub struct SensorInput {
    pub ts_ms: i64,
    pub flags: u32,
    pub gx: f32,
    pub gy: f32,
    pub gz: f32,
    pub lax: f32,
    pub lay: f32,
    pub laz: f32,
    pub has_lin_acc: bool,
    pub gyx: f32,
    pub gyy: f32,
    pub gyz: f32,
    pub prox_valid: bool,
    pub prox_near: bool,
    pub imu_valid: bool,
    pub imu_state: f32,
    pub imu_conf: f32,
    pub imu_moment: f32,
    pub sar_valid: bool,
    pub sar0: f32,
    pub sar1: f32,
}

#[derive(Clone, Debug, Default)]
pub struct StepOutput {
    pub raw_side: u8,
    pub stable_side: u8,
    pub side_changed: bool,
    pub pose: u8,          // Pose 0..4, 255=unknown
    pub gate: u8,          // GATE_*
    pub noise_flags: u32,  // NOISE_*
    pub pickup_active: bool,
    pub score: f32,
    pub confidence: f32,
    pub hold_progress: f32,
    pub roll_deg: f32,
    pub pitch_deg: f32,
    pub lin_rms: f32,
    pub lin_hp_rms: f32,
    pub gyro_rms: f32,
    pub arc_score: f32,
    pub arc_conf: f32,
    pub one_hand_collected: bool,
    pub features: [f32; NUM_FEATURES],
}

#[derive(Clone, Copy, Debug)]
pub struct ArcResult {
    pub score: f32, // -1 (LEFT thumb pivot) .. +1 (RIGHT thumb pivot)
    pub conf: f32,  // 0..1
}

/// Fits a 2D circle via Kasa algebraic least squares to normalized swipe points (x,y in 0..1).
/// Works for BOTH vertical (up/down) AND horizontal (left/right) curved thumb swipes:
/// a right-thumb pivot sits to the RIGHT of the swipe chord; a left-thumb pivot sits to the LEFT.
pub fn estimate_swipe_arc(points: &[(f32, f32)]) -> ArcResult {
    if points.len() < 4 {
        return ArcResult { score: 0.0, conf: 0.0 };
    }
    let first = points[0];
    let last = points[points.len() - 1];
    let chord_dx = last.0 - first.0;
    let chord_dy = last.1 - first.1;
    let chord_len = (chord_dx * chord_dx + chord_dy * chord_dy).sqrt();
    if chord_len < 0.10 {
        return ArcResult { score: 0.0, conf: 0.0 };
    }

    // Center coordinates around mean for numerical conditioning
    let n = points.len() as f64;
    let (mut mx, mut my) = (0.0f64, 0.0f64);
    for &(x, y) in points {
        mx += x as f64;
        my += y as f64;
    }
    mx /= n;
    my /= n;

    // Signed sagitta check to filter out straight swipes
    let inv_c = 1.0 / chord_len as f64;
    let nx = -(chord_dy as f64) * inv_c;
    let ny = (chord_dx as f64) * inv_c;
    let mut sum_signed = 0.0f64;
    let mut max_abs = 0.0f64;
    for &(x, y) in &points[1..points.len() - 1] {
        let d = (x as f64 - first.0 as f64) * nx + (y as f64 - first.1 as f64) * ny;
        sum_signed += d;
        if d.abs() > max_abs {
            max_abs = d.abs();
        }
    }
    let sag_ratio = (max_abs / chord_len as f64) as f32;
    if sag_ratio < 0.025 {
        return ArcResult { score: 0.0, conf: 0.0 };
    }

    // Solve 3x3 normal equations for Kasa circle fit: 2*u*a + 2*v*b + c = u^2 + v^2
    let mut suu = 0.0f64;
    let mut suv = 0.0f64;
    let mut svv = 0.0f64;
    let mut su = 0.0f64;
    let mut sv = 0.0f64;
    let mut sur = 0.0f64;
    let mut svr = 0.0f64;
    let mut sr = 0.0f64;
    for &(x, y) in points {
        let u = x as f64 - mx;
        let v = y as f64 - my;
        let r2 = u * u + v * v;
        suu += u * u;
        suv += u * v;
        svv += v * v;
        su += u;
        sv += v;
        sur += u * r2;
        svr += v * r2;
        sr += r2;
    }
    let m = [
        [2.0 * suu, 2.0 * suv, su],
        [2.0 * suv, 2.0 * svv, sv],
        [2.0 * su, 2.0 * sv, n],
    ];
    let b = [sur, svr, sr];

    let pivot_x = if let Some([a, _b, _c]) = solve_3x3(m, b) {
        let cx = mx + a;
        // Sanity check: reject degenerate huge radii/wild fits
        if cx.is_finite() && (cx - mx).abs() < 4.0 {
            cx
        } else {
            // Fallback from signed normal direction
            let sign = if sum_signed >= 0.0 { -1.0 } else { 1.0 };
            mx + sign * nx * 0.5
        }
    } else {
        let sign = if sum_signed >= 0.0 { -1.0 } else { 1.0 };
        mx + sign * nx * 0.5
    };

    // Positive score = pivot on right side of chord center, negative = left side
    let delta_x = (pivot_x - mx) as f32;
    let side_raw = (delta_x / 0.45).clamp(-1.0, 1.0);
    let conf = ((sag_ratio - 0.025) / 0.14).clamp(0.15, 1.0) * (chord_len / 0.25).clamp(0.5, 1.0);
    ArcResult {
        score: side_raw,
        conf: conf.clamp(0.0, 1.0),
    }
}

fn solve_3x3(a: [[f64; 3]; 3], b: [f64; 3]) -> Option<[f64; 3]> {
    let det = a[0][0] * (a[1][1] * a[2][2] - a[1][2] * a[2][1])
        - a[0][1] * (a[1][0] * a[2][2] - a[1][2] * a[2][0])
        + a[0][2] * (a[1][0] * a[2][1] - a[1][1] * a[2][0]);
    if det.abs() < 1e-10 {
        return None;
    }
    let inv = 1.0 / det;
    let det0 = b[0] * (a[1][1] * a[2][2] - a[1][2] * a[2][1])
        - a[0][1] * (b[1] * a[2][2] - a[1][2] * b[2])
        + a[0][2] * (b[1] * a[2][1] - a[1][1] * b[2]);
    let det1 = a[0][0] * (b[1] * a[2][2] - a[1][2] * b[2])
        - b[0] * (a[1][0] * a[2][2] - a[1][2] * a[2][0])
        + a[0][2] * (a[1][0] * b[2] - b[1] * a[2][0]);
    let det2 = a[0][0] * (a[1][1] * b[2] - b[1] * a[2][1])
        - a[0][1] * (a[1][0] * b[2] - b[1] * a[2][0])
        + b[0] * (a[1][0] * a[2][1] - a[1][1] * a[2][0]);
    Some([det0 * inv, det1 * inv, det2 * inv])
}

#[inline]
pub fn signed_log(v: f32) -> f32 {
    if !v.is_finite() || v.abs() < 1.0 {
        0.0
    } else {
        v.signum() * (1.0 + v.abs()).log10()
    }
}

#[inline]
pub fn compute_roll_deg(gx: f32, gy: f32, gz: f32) -> f32 {
    let denom = (gy * gy + gz * gz).sqrt().max(0.001);
    gx.atan2(denom).to_degrees()
}

#[inline]
pub fn compute_pitch_deg(gy: f32, gz: f32) -> f32 {
    gy.atan2(gz).to_degrees()
}

pub fn compute_tilt_score(gx: f32, gy: f32, gz: f32, invert: bool) -> f32 {
    if gy.abs() < 2.0 && gz.abs() > 8.6 {
        return 0.0;
    }
    let roll = compute_roll_deg(gx, gy, gz);
    let abs_r = roll.abs();
    if abs_r <= DEADZONE_DEG {
        return 0.0;
    }
    let mag = ((abs_r - DEADZONE_DEG) / (SATURATE_DEG - DEADZONE_DEG)).min(1.0);
    let signed = if roll < 0.0 { mag } else { -mag };
    if invert { -signed } else { signed }
}

pub fn compute_adaptive_hold_ms(base_debounce_ms: i32, conf: f32, gyro_rms: f32, noisy: bool) -> i32 {
    if base_debounce_ms <= 0 {
        return 0;
    }
    if gyro_rms > SHAKE_GYRO_RAD {
        return base_debounce_ms * 2;
    }
    if noisy {
        // Real calls vibrate + ring continuously: hold longer (~1.6x) instead of freezing forever
        return ((base_debounce_ms as f32 * 1.60).round() as i32).max(280);
    }
    if conf >= 0.78 && gyro_rms < 0.75 {
        return ((base_debounce_ms as f32 * 0.55).round() as i32).max(120);
    }
    if conf >= 0.52 {
        return ((base_debounce_ms as f32 * 0.80).round() as i32).max(160);
    }
    base_debounce_ms
}

pub fn next_raw_side(score: f32, current_stable: u8) -> u8 {
    match current_stable {
        SIDE_LEFT => {
            if score >= ENTER_THRESHOLD {
                SIDE_RIGHT
            } else if score.abs() < EXIT_THRESHOLD {
                SIDE_UNKNOWN
            } else {
                SIDE_LEFT
            }
        }
        SIDE_RIGHT => {
            if score <= -ENTER_THRESHOLD {
                SIDE_LEFT
            } else if score.abs() < EXIT_THRESHOLD {
                SIDE_UNKNOWN
            } else {
                SIDE_RIGHT
            }
        }
        _ => {
            if score >= ENTER_THRESHOLD {
                SIDE_RIGHT
            } else if score <= -ENTER_THRESHOLD {
                SIDE_LEFT
            } else {
                SIDE_UNKNOWN
            }
        }
    }
}

pub struct GripPipeline {
    pub dataset: Dataset,
    pub debounce_ms: i32,
    pub invert_tilt: bool,
    pub override_mode: u8, // 0=AUTO, 1=FORCE_LEFT, 2=FORCE_RIGHT

    stable_side: u8,
    candidate_side: u8,
    candidate_since_ms: i64,
    smooth_score: f32,

    // Rolling DSP buffers (3-axis vector high-pass catches alternating-sign vibration!)
    lin_hist: VecDeque<f32>,
    lin_hp_hist: VecDeque<f32>,
    lin_hp_x_hist: VecDeque<f32>,
    gyro_hist: VecDeque<f32>,
    lin_ema_v: [f32; 3],
    last_lin_hp: f32,

    // Relative SAR baseline (fixes drift bug from v2)
    sar_base_init: bool,
    sar_base0: f32,
    sar_base1: f32,

    // Pick-up state tracking
    last_hard_gate: u8,
    pickup_until_ms: i64,

    // One-handed data collection rate limiter
    last_oh_collect_ms: i64,

    // Swipe arc memory
    last_arc_score: f32,
    last_arc_conf: f32,
    last_arc_ts_ms: i64,
}

impl Default for GripPipeline {
    fn default() -> Self {
        Self::new()
    }
}

impl GripPipeline {
    pub fn new() -> Self {
        Self {
            dataset: Dataset::default(),
            debounce_ms: 350,
            invert_tilt: false,
            override_mode: 0,
            stable_side: SIDE_UNKNOWN,
            candidate_side: SIDE_UNKNOWN,
            candidate_since_ms: 0,
            smooth_score: 0.0,
            lin_hist: VecDeque::with_capacity(DSP_WINDOW + 1),
            lin_hp_hist: VecDeque::with_capacity(DSP_WINDOW + 1),
            lin_hp_x_hist: VecDeque::with_capacity(DSP_WINDOW + 1),
            gyro_hist: VecDeque::with_capacity(DSP_WINDOW + 1),
            lin_ema_v: [0.0; 3],
            last_lin_hp: 0.0,
            sar_base_init: false,
            sar_base0: 0.0,
            sar_base1: 0.0,
            last_hard_gate: GATE_NONE,
            pickup_until_ms: 0,
            last_oh_collect_ms: 0,
            last_arc_score: 0.0,
            last_arc_conf: 0.0,
            last_arc_ts_ms: 0,
        }
    }

    pub fn feed_swipe_arc(&mut self, points: &[(f32, f32)], ts_ms: i64) -> ArcResult {
        let res = estimate_swipe_arc(points);
        if res.conf > 0.0 {
            self.last_arc_score = res.score;
            self.last_arc_conf = res.conf;
            self.last_arc_ts_ms = ts_ms;
        }
        res
    }

    pub fn active_arc(&self, now_ms: i64) -> (f32, f32) {
        if self.last_arc_conf <= 0.0 || now_ms < self.last_arc_ts_ms {
            return (0.0, 0.0);
        }
        let age = now_ms - self.last_arc_ts_ms;
        if age >= ARC_DECAY_MS {
            return (0.0, 0.0);
        }
        let decay = 1.0 - (age as f32 / ARC_DECAY_MS as f32);
        (self.last_arc_score, self.last_arc_conf * decay)
    }

    fn push_window(buf: &mut VecDeque<f32>, v: f32) {
        if buf.len() >= DSP_WINDOW {
            buf.pop_front();
        }
        buf.push_back(v);
    }

    fn rms(buf: &VecDeque<f32>) -> f32 {
        if buf.is_empty() {
            return 0.0;
        }
        let mut s = 0.0f32;
        for &v in buf {
            s += v * v;
        }
        (s / buf.len() as f32).sqrt()
    }

    fn zero_cross_rate(buf: &VecDeque<f32>) -> f32 {
        if buf.len() < 4 {
            return 0.0;
        }
        let mut flips = 0usize;
        let mut prev = buf[0] >= 0.0;
        for &v in buf.iter().skip(1) {
            let cur = v >= 0.0;
            if cur != prev {
                flips += 1;
                prev = cur;
            }
        }
        flips as f32 / (buf.len() - 1) as f32
    }

    pub fn build_features(&mut self, inp: &SensorInput, lin_rms: f32, lin_hp_rms: f32, gyro_rms: f32, is_calm: bool) -> [f32; NUM_FEATURES] {
        let roll = compute_roll_deg(inp.gx, inp.gy, inp.gz);
        let pitch = compute_pitch_deg(inp.gy, inp.gz);
        let (sar_diff, sar_delta) = if inp.sar_valid && inp.sar0.is_finite() && inp.sar1.is_finite() {
            if !self.sar_base_init {
                self.sar_base0 = inp.sar0;
                self.sar_base1 = inp.sar1;
                self.sar_base_init = true;
            } else if is_calm {
                // Slow drift-tracking baseline only when resting calmly
                self.sar_base0 += 0.002 * (inp.sar0 - self.sar_base0);
                self.sar_base1 += 0.002 * (inp.sar1 - self.sar_base1);
            }
            let diff = signed_log(inp.sar0 - inp.sar1).clamp(-6.0, 6.0);
            let delta = signed_log((inp.sar0 - self.sar_base0) - (inp.sar1 - self.sar_base1)).clamp(-6.0, 6.0);
            (diff, delta)
        } else {
            (0.0, 0.0)
        };
        let (arc_sc, arc_cf) = self.active_arc(inp.ts_ms);
        [
            roll,
            pitch,
            inp.gz.abs(),
            inp.gy,
            lin_rms,
            lin_hp_rms,
            gyro_rms,
            if inp.imu_valid { inp.imu_state.clamp(-1.0, 2.0) } else { 0.0 },
            if inp.imu_valid { inp.imu_moment.clamp(-6.0, 6.0) } else { 0.0 },
            sar_diff,
            sar_delta,
            arc_sc * arc_cf,
        ]
    }

    fn mirror_features_if_inverted(feat: &[f32; NUM_FEATURES], invert: bool) -> [f32; NUM_FEATURES] {
        if !invert {
            return *feat;
        }
        let mut f = *feat;
        f[0] = -f[0];  // roll_deg
        f[8] = -f[8];  // imu_moment
        f[9] = -f[9];  // sar_diff
        f[10] = -f[10]; // sar_delta
        f[11] = -f[11]; // arc_score
        f
    }

    pub fn step(&mut self, inp: &SensorInput) -> StepOutput {
        let mut out = StepOutput {
            stable_side: self.stable_side,
            raw_side: self.stable_side,
            pose: 255,
            gate: GATE_NONE,
            noise_flags: NOISE_NONE,
            ..StepOutput::default()
        };

        // Guard against NaN/Inf sensor glitches
        if !inp.gx.is_finite() || !inp.gy.is_finite() || !inp.gz.is_finite()
            || !inp.gyx.is_finite() || !inp.gyy.is_finite() || !inp.gyz.is_finite()
        {
            return out;
        }

        // Layer 2 DSP: update rolling windows
        let (lax, lay, laz) = if inp.has_lin_acc && inp.lax.is_finite() && inp.lay.is_finite() && inp.laz.is_finite() {
            (inp.lax, inp.lay, inp.laz)
        } else {
            (0.0, 0.0, 0.0)
        };
        let lin_mag = (lax * lax + lay * lay + laz * laz).sqrt();
        let gyro_mag = (inp.gyx * inp.gyx + inp.gyy * inp.gyy + inp.gyz * inp.gyz).sqrt();
        // 3-axis vector high-pass residual isolates alternating-sign vibration & speaker chatter
        self.lin_ema_v[0] += 0.22 * (lax - self.lin_ema_v[0]);
        self.lin_ema_v[1] += 0.22 * (lay - self.lin_ema_v[1]);
        self.lin_ema_v[2] += 0.22 * (laz - self.lin_ema_v[2]);
        let hpx = lax - self.lin_ema_v[0];
        let hpy = lay - self.lin_ema_v[1];
        let hpz = laz - self.lin_ema_v[2];
        let hp = (hpx * hpx + hpy * hpy + hpz * hpz).sqrt();
        self.last_lin_hp = hp;
        // Dominant signed HP axis for zero-crossing rate
        let dom_hp = if hpx.abs() >= hpy.abs() && hpx.abs() >= hpz.abs() {
            hpx
        } else if hpy.abs() >= hpz.abs() {
            hpy
        } else {
            hpz
        };
        Self::push_window(&mut self.lin_hist, lin_mag);
        Self::push_window(&mut self.lin_hp_hist, hp);
        Self::push_window(&mut self.lin_hp_x_hist, dom_hp);
        Self::push_window(&mut self.gyro_hist, gyro_mag);

        let lin_rms = Self::rms(&self.lin_hist);
        let lin_hp_rms = Self::rms(&self.lin_hp_hist);
        let gyro_rms = Self::rms(&self.gyro_hist);
        let lin_zcr = Self::zero_cross_rate(&self.lin_hp_x_hist);

        let roll = compute_roll_deg(inp.gx, inp.gy, inp.gz);
        let pitch = compute_pitch_deg(inp.gy, inp.gz);
        let (arc_sc, arc_cf) = self.active_arc(inp.ts_ms);

        out.roll_deg = roll;
        out.pitch_deg = pitch;
        out.lin_rms = lin_rms;
        out.lin_hp_rms = lin_hp_rms;
        out.gyro_rms = gyro_rms;
        out.arc_score = arc_sc;
        out.arc_conf = arc_cf;

        // Detect speaker/vibration/shake noise
        if (inp.flags & FLAG_SELF_VIBRATING) != 0
            || (lin_hp_rms > 0.35 && gyro_rms < 0.85 && lin_zcr >= 0.28)
            || (lin_hp_rms > 0.65 && gyro_rms < 1.2)
        {
            out.noise_flags |= NOISE_VIB;
        }
        let spk_audio = (inp.flags & FLAG_SPEAKER_ACTIVE) != 0
            && ((inp.flags & FLAG_MEDIA_ACTIVE) != 0 || (inp.flags & FLAG_CALL_AUDIO_MODE) != 0);
        if spk_audio && lin_hp_rms > 0.08 && gyro_rms < 0.65 {
            out.noise_flags |= NOISE_SPK;
        }
        if gyro_rms > SHAKE_GYRO_RAD {
            out.noise_flags |= NOISE_SHAKE;
        }

        let is_calm = gyro_rms < 0.25 && lin_rms < 0.35 && (out.noise_flags & NOISE_VIB) == 0;
        let feat = self.build_features(inp, lin_rms, lin_hp_rms, gyro_rms, is_calm);
        out.features = feat;

        // Manual override bypasses gates
        if self.override_mode == 1 {
            out.side_changed = self.stable_side != SIDE_LEFT;
            self.stable_side = SIDE_LEFT;
            out.stable_side = SIDE_LEFT;
            out.raw_side = SIDE_LEFT;
            out.score = -1.0;
            out.confidence = 1.0;
            out.hold_progress = 1.0;
            return out;
        } else if self.override_mode == 2 {
            out.side_changed = self.stable_side != SIDE_RIGHT;
            self.stable_side = SIDE_RIGHT;
            out.stable_side = SIDE_RIGHT;
            out.raw_side = SIDE_RIGHT;
            out.score = 1.0;
            out.confidence = 1.0;
            out.hold_progress = 1.0;
            return out;
        }

        // Layer 1: Device settings gate
        // One-handed mode has top priority: follow chosen side + collect gated samples
        if (inp.flags & FLAG_ONE_HAND_LEFT) != 0 || (inp.flags & FLAG_ONE_HAND_RIGHT) != 0 {
            let oh_side = if (inp.flags & FLAG_ONE_HAND_LEFT) != 0 { SIDE_LEFT } else { SIDE_RIGHT };
            out.gate = if oh_side == SIDE_LEFT { GATE_ONE_HAND_L } else { GATE_ONE_HAND_R };
            out.side_changed = self.stable_side != oh_side;
            self.stable_side = oh_side;
            out.stable_side = oh_side;
            out.raw_side = oh_side;
            out.score = if oh_side == SIDE_LEFT { -1.0 } else { 1.0 };
            out.confidence = 1.0;
            out.hold_progress = 1.0;
            // Safe gated background collection tagged ONE_HAND
            if out.noise_flags == NOISE_NONE
                && gyro_rms < 0.85
                && (inp.ts_ms - self.last_oh_collect_ms) >= ONE_HAND_COLLECT_MS
            {
                self.last_oh_collect_ms = inp.ts_ms;
                let pose = if oh_side == SIDE_LEFT { Pose::Left } else { Pose::Right };
                self.dataset.add_sample(Sample {
                    pose,
                    source: SampleSource::OneHand,
                    cond: Condition::Still,
                    ts_ms: inp.ts_ms,
                    feat,
                });
                out.one_hand_collected = true;
            }
            return out;
        }

        let settings_gate = if (inp.flags & FLAG_LANDSCAPE) != 0 {
            GATE_LANDSCAPE
        } else if (inp.flags & FLAG_CAR_MODE) != 0 {
            GATE_CAR_MODE
        } else if (inp.flags & FLAG_DOCK) != 0 {
            GATE_DOCK
        } else if (inp.flags & FLAG_PERIPHERAL) != 0 {
            GATE_PERIPHERAL
        } else if (inp.flags & FLAG_EXT_DISPLAY) != 0 {
            GATE_EXT_DISPLAY
        } else if (inp.flags & FLAG_MULTI_WINDOW) != 0 {
            GATE_MULTI_WINDOW
        } else if (inp.flags & FLAG_A11Y_EXPLORE) != 0 {
            GATE_A11Y_EXPLORE
        } else {
            GATE_NONE
        };
        if settings_gate != GATE_NONE {
            out.gate = settings_gate;
            self.smooth_score *= 0.7;
            self.candidate_side = self.stable_side;
            self.candidate_since_ms = inp.ts_ms;
            out.score = 0.0;
            out.hold_progress = 0.0;
            return out;
        }

        // Layer 3: Hard physical states diagnosed before TinyML
        let hard_gate = if inp.prox_valid && inp.prox_near {
            GATE_POCKET
        } else if inp.gy.abs() < 1.8 && inp.gz.abs() > 8.6 && inp.gx.abs() < 2.2 && gyro_rms < 0.25 && lin_rms < 0.35 {
            GATE_DESK_FLAT
        } else if inp.gy.abs() > 8.2 && inp.gx.abs() < 1.8 && inp.gz.abs() < 4.8 && gyro_rms < 0.20 && lin_rms < 0.30 {
            GATE_STAND
        } else {
            GATE_NONE
        };

        if hard_gate != GATE_NONE {
            self.last_hard_gate = hard_gate;
            out.gate = hard_gate;
            self.smooth_score *= 0.65;
            self.candidate_side = self.stable_side;
            self.candidate_since_ms = inp.ts_ms;
            out.score = 0.0;
            out.hold_progress = 0.0;
            return out;
        }

        // Detect pick-up transition leaving POCKET / DESK_FLAT / STAND
        if self.last_hard_gate != GATE_NONE {
            if lin_rms > 0.45 || gyro_rms > 0.55 || self.last_hard_gate == GATE_POCKET {
                self.pickup_until_ms = inp.ts_ms + PICKUP_SETTLE_MS;
            }
            self.last_hard_gate = GATE_NONE;
        }
        if inp.ts_ms < self.pickup_until_ms {
            out.pickup_active = true;
            // Extend settling window slightly while still swinging hard
            if gyro_rms > 1.2 || lin_rms > 1.4 {
                self.pickup_until_ms = inp.ts_ms + PICKUP_SETTLE_MS;
            }
            self.candidate_side = self.stable_side;
            self.candidate_since_ms = inp.ts_ms;
            out.score = self.smooth_score;
            out.hold_progress = 0.0;
            return out;
        }

        // Layer 4: Rule + TinyML MLP hybrid fusion
        let tilt_score = compute_tilt_score(inp.gx, inp.gy, inp.gz, self.invert_tilt);
        let imu_hint = if inp.imu_valid && inp.imu_conf >= 0.5 {
            let h = (-inp.imu_moment / 3.5).clamp(-1.0, 1.0);
            if self.invert_tilt { -h } else { h }
        } else {
            0.0
        };
        let mut fused = if inp.imu_valid {
            0.76 * tilt_score + 0.24 * imu_hint
        } else {
            tilt_score
        };

        let eval_feat = Self::mirror_features_if_inverted(&feat, self.invert_tilt);
        let pred = self.dataset.predict(&eval_feat);
        if pred.valid {
            out.pose = pred.pose;
            let neutral = pred.pose == Pose::DeskFlat as u8
                || pred.pose == Pose::Upright as u8
                || pred.pose == Pose::Landscape as u8;
            if neutral && pred.confidence >= 0.72 {
                // Smoothly decay score instead of leaking stale value
                self.smooth_score *= 0.65;
                self.candidate_side = self.stable_side;
                self.candidate_since_ms = inp.ts_ms;
                out.score = self.smooth_score;
                out.confidence = pred.confidence;
                out.hold_progress = 0.0;
                return out;
            }
            if self.dataset.has_hand_model() {
                fused = 0.58 * pred.lr_margin + 0.42 * fused;
            }
        }

        // Blend fresh swipe arc evidence (works for both vertical & horizontal arcs)
        if arc_cf > 0.0 {
            let arc_dir = if self.invert_tilt { -arc_sc } else { arc_sc };
            fused = (fused + 0.28 * arc_dir * arc_cf).clamp(-1.0, 1.0);
        }

        // Slower smoothing when speaker/vibration noise is present
        let noisy = (out.noise_flags & (NOISE_VIB | NOISE_SPK)) != 0;
        let alpha = if noisy { 0.18 } else { 0.42 };
        self.smooth_score += alpha * (fused - self.smooth_score);
        out.score = self.smooth_score;
        out.confidence = self.smooth_score.abs().clamp(0.0, 1.0);

        // Pause commits only during wild shake; vibration/speaker uses slower smoothing + longer hold
        if (out.noise_flags & NOISE_SHAKE) != 0 {
            self.candidate_since_ms = inp.ts_ms;
            out.hold_progress = 0.0;
            return out;
        }

        let raw = next_raw_side(self.smooth_score, self.stable_side);
        out.raw_side = raw;

        if raw == SIDE_UNKNOWN || raw == self.stable_side {
            self.candidate_side = self.stable_side;
            self.candidate_since_ms = inp.ts_ms;
            out.hold_progress = 0.0;
            return out;
        }

        if raw != self.candidate_side {
            self.candidate_side = raw;
            self.candidate_since_ms = inp.ts_ms;
            out.hold_progress = 0.0;
            if self.debounce_ms > 0 {
                return out;
            }
        }

        let needed_ms = compute_adaptive_hold_ms(self.debounce_ms, out.confidence, gyro_rms, noisy) as i64;
        let held_ms = (inp.ts_ms - self.candidate_since_ms).max(0);
        out.hold_progress = if needed_ms <= 0 {
            1.0
        } else {
            (held_ms as f32 / needed_ms as f32).clamp(0.0, 1.0)
        };

        if held_ms >= needed_ms {
            self.stable_side = raw;
            out.stable_side = raw;
            out.side_changed = true;
            out.hold_progress = 1.0;
        }
        out
    }

    pub fn set_override(&mut self, mode: u8) {
        self.override_mode = mode;
        match mode {
            1 => {
                self.stable_side = SIDE_LEFT;
                self.smooth_score = -1.0;
            }
            2 => {
                self.stable_side = SIDE_RIGHT;
                self.smooth_score = 1.0;
            }
            _ => {}
        }
    }

    pub fn stable_side(&self) -> u8 {
        self.stable_side
    }
}
