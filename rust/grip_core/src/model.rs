//! Pure-Rust TinyML dataset, z-score scaler, 1-hidden-layer MLP, and strict JSON persistence.
//! Zero external crates so Android arm64 cross-builds stay fast and tiny.

pub const SCHEMA_VERSION: u32 = 3;
pub const NUM_FEATURES: usize = 12;
pub const NUM_CLASSES: usize = 5;
pub const HIDDEN_SIZE: usize = 16;
pub const MAX_SAMPLES_PER_CLASS: usize = 5000;
pub const MIN_HAND_SAMPLES: usize = 8;

/// Feature indices:
/// 0: roll_deg      1: pitch_deg     2: |grav_z|     3: grav_y
/// 4: lin_rms       5: lin_hp_rms    6: gyro_rms     7: imu_state (-1..2)
/// 8: imu_moment    9: sar_diff     10: sar_delta   11: arc_score (-1..1)
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Pose {
    Left = 0,
    Right = 1,
    DeskFlat = 2,
    Upright = 3,
    Landscape = 4,
}

impl Pose {
    pub const ALL: [Pose; NUM_CLASSES] = [
        Pose::Left,
        Pose::Right,
        Pose::DeskFlat,
        Pose::Upright,
        Pose::Landscape,
    ];

    pub fn from_u8(v: u8) -> Option<Pose> {
        match v {
            0 => Some(Pose::Left),
            1 => Some(Pose::Right),
            2 => Some(Pose::DeskFlat),
            3 => Some(Pose::Upright),
            4 => Some(Pose::Landscape),
            _ => None,
        }
    }

    pub fn code(self) -> &'static str {
        match self {
            Pose::Left => "L",
            Pose::Right => "R",
            Pose::DeskFlat => "FLAT",
            Pose::Upright => "UP",
            Pose::Landscape => "LAND",
        }
    }

    pub fn from_code(s: &str) -> Option<Pose> {
        match s {
            "L" => Some(Pose::Left),
            "R" => Some(Pose::Right),
            "FLAT" => Some(Pose::DeskFlat),
            "UP" => Some(Pose::Upright),
            "LAND" => Some(Pose::Landscape),
            _ => None,
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum SampleSource {
    Train = 0,
    Confirm = 1,
    OneHand = 2,
}

impl SampleSource {
    pub fn from_u8(v: u8) -> SampleSource {
        match v {
            1 => SampleSource::Confirm,
            2 => SampleSource::OneHand,
            _ => SampleSource::Train,
        }
    }

    pub fn code(self) -> &'static str {
        match self {
            SampleSource::Train => "TRAIN",
            SampleSource::Confirm => "CONFIRM",
            SampleSource::OneHand => "ONE_HAND",
        }
    }

    pub fn from_code(s: &str) -> SampleSource {
        match s {
            "CONFIRM" => SampleSource::Confirm,
            "ONE_HAND" => SampleSource::OneHand,
            _ => SampleSource::Train,
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Condition {
    Still = 0,
    Vib = 1,
    Spk = 2,
    Pickup = 3,
    Swipe = 4,
    Tap = 5,
    Walk = 6,
    Drive = 7,
    RingVib = 8,
}

impl Condition {
    pub fn from_u8(v: u8) -> Condition {
        match v {
            1 => Condition::Vib,
            2 => Condition::Spk,
            3 => Condition::Pickup,
            4 => Condition::Swipe,
            5 => Condition::Tap,
            6 => Condition::Walk,
            7 => Condition::Drive,
            8 => Condition::RingVib,
            _ => Condition::Still,
        }
    }

    pub fn code(self) -> &'static str {
        match self {
            Condition::Still => "STILL",
            Condition::Vib => "VIB",
            Condition::Spk => "SPK",
            Condition::Pickup => "PICKUP",
            Condition::Swipe => "SWIPE",
            Condition::Tap => "TAP",
            Condition::Walk => "WALK",
            Condition::Drive => "DRIVE",
            Condition::RingVib => "RING_VIB",
        }
    }

    pub fn from_code(s: &str) -> Condition {
        match s {
            "VIB" => Condition::Vib,
            "SPK" => Condition::Spk,
            "PICKUP" => Condition::Pickup,
            "SWIPE" => Condition::Swipe,
            "TAP" => Condition::Tap,
            "WALK" => Condition::Walk,
            "DRIVE" => Condition::Drive,
            "RING_VIB" => Condition::RingVib,
            _ => Condition::Still,
        }
    }
}

#[derive(Clone, Debug)]
pub struct Sample {
    pub pose: Pose,
    pub source: SampleSource,
    pub cond: Condition,
    pub ts_ms: i64,
    pub feat: [f32; NUM_FEATURES],
}

#[derive(Clone, Debug)]
pub struct MlpPrediction {
    pub valid: bool,
    pub pose: u8,       // 0..4, 255 = unknown
    pub confidence: f32,
    pub lr_margin: f32, // -1 (LEFT) .. +1 (RIGHT)
    pub probs: [f32; NUM_CLASSES],
}

impl Default for MlpPrediction {
    fn default() -> Self {
        Self {
            valid: false,
            pose: 255,
            confidence: 0.0,
            lr_margin: 0.0,
            probs: [0.0; NUM_CLASSES],
        }
    }
}

#[derive(Clone, Debug)]
pub struct MlpModel {
    pub trained: bool,
    pub mean: [f32; NUM_FEATURES],
    pub std: [f32; NUM_FEATURES],
    pub w1: [[f32; NUM_FEATURES]; HIDDEN_SIZE],
    pub b1: [f32; HIDDEN_SIZE],
    pub w2: [[f32; HIDDEN_SIZE]; NUM_CLASSES],
    pub b2: [f32; NUM_CLASSES],
    pub last_loss: f32,
    pub last_acc: f32,
}

impl Default for MlpModel {
    fn default() -> Self {
        Self {
            trained: false,
            mean: [0.0; NUM_FEATURES],
            std: [1.0; NUM_FEATURES],
            w1: [[0.0; NUM_FEATURES]; HIDDEN_SIZE],
            b1: [0.0; HIDDEN_SIZE],
            w2: [[0.0; HIDDEN_SIZE]; NUM_CLASSES],
            b2: [0.0; NUM_CLASSES],
            last_loss: 0.0,
            last_acc: 0.0,
        }
    }
}

impl MlpModel {
    fn init_weights(&mut self) {
        // Deterministic LCG Xavier-like initialization
        let mut seed: u64 = 0x5A17_C3E9_1F2B_4D01;
        let mut next = || -> f32 {
            seed = seed.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
            let u = ((seed >> 33) as f32) / ((1u32 << 31) as f32);
            u * 2.0 - 1.0
        };
        let s1 = (1.0 / NUM_FEATURES as f32).sqrt();
        for h in 0..HIDDEN_SIZE {
            for i in 0..NUM_FEATURES {
                self.w1[h][i] = next() * s1;
            }
            self.b1[h] = 0.0;
        }
        let s2 = (1.0 / HIDDEN_SIZE as f32).sqrt();
        for c in 0..NUM_CLASSES {
            for h in 0..HIDDEN_SIZE {
                self.w2[c][h] = next() * s2;
            }
            self.b2[c] = 0.0;
        }
    }

    fn forward_raw(&self, x_norm: &[f32; NUM_FEATURES]) -> ([f32; HIDDEN_SIZE], [f32; NUM_CLASSES]) {
        let mut h_act = [0.0f32; HIDDEN_SIZE];
        for h in 0..HIDDEN_SIZE {
            let mut z = self.b1[h];
            for i in 0..NUM_FEATURES {
                z += self.w1[h][i] * x_norm[i];
            }
            h_act[h] = z.tanh();
        }
        let mut logits = [0.0f32; NUM_CLASSES];
        let mut max_l = f32::NEG_INFINITY;
        for c in 0..NUM_CLASSES {
            let mut z = self.b2[c];
            for h in 0..HIDDEN_SIZE {
                z += self.w2[c][h] * h_act[h];
            }
            logits[c] = z;
            if z > max_l {
                max_l = z;
            }
        }
        let mut sum = 0.0f32;
        let mut probs = [0.0f32; NUM_CLASSES];
        for c in 0..NUM_CLASSES {
            let e = (logits[c] - max_l).exp();
            probs[c] = e;
            sum += e;
        }
        let inv = if sum > 1e-12 { 1.0 / sum } else { 0.0 };
        for p in &mut probs {
            *p *= inv;
        }
        (h_act, probs)
    }

    pub fn normalize(&self, feat: &[f32; NUM_FEATURES]) -> [f32; NUM_FEATURES] {
        let mut out = [0.0f32; NUM_FEATURES];
        for i in 0..NUM_FEATURES {
            let v = if feat[i].is_finite() { feat[i] } else { self.mean[i] };
            let s = if self.std[i] > 1e-4 { self.std[i] } else { 1.0 };
            out[i] = ((v - self.mean[i]) / s).clamp(-6.0, 6.0);
        }
        out
    }

    pub fn predict(&self, feat: &[f32; NUM_FEATURES], present_classes: &[usize; NUM_CLASSES]) -> MlpPrediction {
        if !self.trained {
            return MlpPrediction::default();
        }
        let x = self.normalize(feat);
        let (_, mut probs) = self.forward_raw(&x);
        // Zero out untrained classes and renormalize
        let mut sum = 0.0f32;
        let mut active = 0usize;
        for c in 0..NUM_CLASSES {
            if present_classes[c] == 0 {
                probs[c] = 0.0;
            } else {
                active += 1;
                sum += probs[c];
            }
        }
        if active < 2 || sum <= 1e-9 {
            return MlpPrediction::default();
        }
        for p in &mut probs {
            *p /= sum;
        }
        let mut best_c = 0usize;
        let mut best_p = probs[0];
        for c in 1..NUM_CLASSES {
            if probs[c] > best_p {
                best_p = probs[c];
                best_c = c;
            }
        }
        let lr_sum = probs[0] + probs[1];
        let lr_margin = if present_classes[0] >= MIN_HAND_SAMPLES && present_classes[1] >= MIN_HAND_SAMPLES && lr_sum > 1e-6 {
            ((probs[1] - probs[0]) / lr_sum).clamp(-1.0, 1.0)
        } else {
            0.0
        };
        MlpPrediction {
            valid: true,
            pose: best_c as u8,
            confidence: best_p.clamp(0.0, 1.0),
            lr_margin,
            probs,
        }
    }

    pub fn train(&mut self, samples: &[Sample]) -> bool {
        let mut counts = [0usize; NUM_CLASSES];
        for s in samples {
            counts[s.pose as usize] += 1;
        }
        let active_classes = counts.iter().filter(|&&c| c >= 3).count();
        if active_classes < 2 || samples.len() < 12 {
            self.trained = false;
            self.last_loss = 0.0;
            self.last_acc = 0.0;
            return false;
        }

        // Compute feature mean & std (z-score)
        let n = samples.len() as f32;
        let mut mean = [0.0f32; NUM_FEATURES];
        for s in samples {
            for i in 0..NUM_FEATURES {
                if s.feat[i].is_finite() {
                    mean[i] += s.feat[i];
                }
            }
        }
        for m in &mut mean {
            *m /= n;
        }
        let mut var = [0.0f32; NUM_FEATURES];
        for s in samples {
            for i in 0..NUM_FEATURES {
                let v = if s.feat[i].is_finite() { s.feat[i] } else { mean[i] };
                let d = v - mean[i];
                var[i] += d * d;
            }
        }
        let mut std = [1.0f32; NUM_FEATURES];
        // Sensible floor so flat/unused channels don't explode gradients
        let min_std: [f32; NUM_FEATURES] = [
            3.0, 3.0, 0.5, 0.5, 0.15, 0.1, 0.15, 0.5, 0.5, 0.5, 0.5, 0.25,
        ];
        for i in 0..NUM_FEATURES {
            std[i] = (var[i] / (n - 1.0).max(1.0)).sqrt().max(min_std[i]);
        }
        self.mean = mean;
        self.std = std;
        self.init_weights();

        // Pre-normalize samples & compute mild inverse-frequency class weights
        let norm_x: Vec<[f32; NUM_FEATURES]> = samples.iter().map(|s| self.normalize(&s.feat)).collect();
        let avg_c = n / active_classes as f32;
        let mut class_w = [1.0f32; NUM_CLASSES];
        for c in 0..NUM_CLASSES {
            if counts[c] > 0 {
                class_w[c] = (avg_c / counts[c] as f32).sqrt().clamp(0.5, 2.5);
            } else {
                class_w[c] = 0.0;
            }
        }

        // Deterministic shuffle index
        let mut order: Vec<usize> = (0..samples.len()).collect();
        let mut seed: u64 = 0x9E37_79B9_7F4A_7C15;
        let epochs = if samples.len() > 2500 {
            32
        } else if samples.len() > 800 {
            48
        } else {
            80
        };
        let l2 = 1.5e-3f32;
        let inv_n = 1.0 / n;

        for ep in 0..epochs {
            let lr = 0.06 * (1.0 / (1.0 + 0.03 * ep as f32));
            for i in (1..order.len()).rev() {
                seed = seed.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
                let j = ((seed >> 33) as usize) % (i + 1);
                order.swap(i, j);
            }

            let batch = if samples.len() > 2500 { 64usize } else { 32usize };
            for chunk in order.chunks(batch) {
                let mut dw1 = [[0.0f32; NUM_FEATURES]; HIDDEN_SIZE];
                let mut db1 = [0.0f32; HIDDEN_SIZE];
                let mut dw2 = [[0.0f32; HIDDEN_SIZE]; NUM_CLASSES];
                let mut db2 = [0.0f32; NUM_CLASSES];
                let inv_b = 1.0 / chunk.len() as f32;

                for &idx in chunk {
                    let s = &samples[idx];
                    let x = &norm_x[idx];
                    let target = s.pose as usize;
                    let sw = class_w[target] * match s.source {
                        SampleSource::Confirm => 1.35,
                        SampleSource::OneHand => 0.75,
                        SampleSource::Train => 1.0,
                    };

                    let (h_act, probs) = self.forward_raw(x);
                    let mut dlogits = probs;
                    dlogits[target] -= 1.0;
                    for d in &mut dlogits {
                        *d *= sw;
                    }

                    let mut dh = [0.0f32; HIDDEN_SIZE];
                    for c in 0..NUM_CLASSES {
                        let dl = dlogits[c];
                        db2[c] += dl;
                        for h in 0..HIDDEN_SIZE {
                            dw2[c][h] += dl * h_act[h];
                            dh[h] += dl * self.w2[c][h];
                        }
                    }
                    for h in 0..HIDDEN_SIZE {
                        let dz = dh[h] * (1.0 - h_act[h] * h_act[h]);
                        db1[h] += dz;
                        for i in 0..NUM_FEATURES {
                            dw1[h][i] += dz * x[i];
                        }
                    }
                }

                for c in 0..NUM_CLASSES {
                    self.b2[c] -= lr * db2[c] * inv_b;
                    for h in 0..HIDDEN_SIZE {
                        let g = dw2[c][h] * inv_b + l2 * self.w2[c][h];
                        self.w2[c][h] -= lr * g;
                    }
                }
                for h in 0..HIDDEN_SIZE {
                    self.b1[h] -= lr * db1[h] * inv_b;
                    for i in 0..NUM_FEATURES {
                        let g = dw1[h][i] * inv_b + l2 * self.w1[h][i];
                        self.w1[h][i] -= lr * g;
                    }
                }
            }
        }

        // Compute training loss & accuracy
        let mut loss = 0.0f32;
        let mut correct = 0usize;
        for (idx, s) in samples.iter().enumerate() {
            let (_, probs) = self.forward_raw(&norm_x[idx]);
            let t = s.pose as usize;
            loss -= probs[t].max(1e-7).ln();
            let mut best_c = 0usize;
            for c in 1..NUM_CLASSES {
                if probs[c] > probs[best_c] {
                    best_c = c;
                }
            }
            if best_c == t {
                correct += 1;
            }
        }
        self.last_loss = loss * inv_n;
        self.last_acc = correct as f32 * inv_n;
        self.trained = true;
        true
    }
}

#[derive(Clone, Debug, Default)]
pub struct Dataset {
    pub samples: Vec<Sample>,
    pub model: MlpModel,
    pub dirty: bool,
}

impl Dataset {
    pub fn counts(&self) -> [usize; NUM_CLASSES] {
        let mut c = [0usize; NUM_CLASSES];
        for s in &self.samples {
            c[s.pose as usize] += 1;
        }
        c
    }

    pub fn source_counts(&self) -> (usize, usize, usize) {
        let (mut t, mut cf, mut oh) = (0, 0, 0);
        for s in &self.samples {
            match s.source {
                SampleSource::Train => t += 1,
                SampleSource::Confirm => cf += 1,
                SampleSource::OneHand => oh += 1,
            }
        }
        (t, cf, oh)
    }

    pub fn trained_pose_count(&self) -> usize {
        self.counts().iter().filter(|&&c| c >= 3).count()
    }

    pub fn has_hand_model(&self) -> bool {
        let c = self.counts();
        self.model.trained && c[0] >= MIN_HAND_SAMPLES && c[1] >= MIN_HAND_SAMPLES
    }

    pub fn add_sample(&mut self, mut sample: Sample) {
        for v in &mut sample.feat {
            if !v.is_finite() {
                return;
            }
        }
        let target = sample.pose;
        let cls_count = self.samples.iter().filter(|s| s.pose == target).count();
        if cls_count >= MAX_SAMPLES_PER_CLASS {
            // Prefer evicting oldest ONE_HAND sample of the same class, else oldest sample of same class
            let evict = self
                .samples
                .iter()
                .position(|s| s.pose == target && s.source == SampleSource::OneHand)
                .or_else(|| self.samples.iter().position(|s| s.pose == target));
            if let Some(idx) = evict {
                self.samples.remove(idx);
            }
        }
        self.samples.push(sample);
        self.dirty = true;
    }

    pub fn clear_all(&mut self) {
        self.samples.clear();
        self.model = MlpModel::default();
        self.dirty = false;
    }

    pub fn clear_source(&mut self, src: SampleSource) -> usize {
        let before = self.samples.len();
        self.samples.retain(|s| s.source != src);
        let removed = before - self.samples.len();
        if removed > 0 {
            self.dirty = true;
        }
        removed
    }

    pub fn retrain(&mut self) -> bool {
        let ok = self.model.train(&self.samples);
        self.dirty = false;
        ok
    }

    pub fn predict(&self, feat: &[f32; NUM_FEATURES]) -> MlpPrediction {
        let counts = self.counts();
        self.model.predict(feat, &counts)
    }

    /// Exports full dataset + trained MLP weights/scaler to strict JSON.
    pub fn to_json(&self) -> String {
        let mut out = String::with_capacity(self.samples.len() * 96 + 4096);
        out.push_str("{\"schemaVersion\":");
        out.push_str(&SCHEMA_VERSION.to_string());
        out.push_str(",\"numFeatures\":");
        out.push_str(&NUM_FEATURES.to_string());
        out.push_str(",\"hiddenSize\":");
        out.push_str(&HIDDEN_SIZE.to_string());
        out.push_str(",\"samples\":[");
        for (i, s) in self.samples.iter().enumerate() {
            if i > 0 {
                out.push(',');
            }
            out.push_str("{\"p\":\"");
            out.push_str(s.pose.code());
            out.push_str("\",\"src\":\"");
            out.push_str(s.source.code());
            out.push_str("\",\"c\":\"");
            out.push_str(s.cond.code());
            out.push_str("\",\"t\":");
            out.push_str(&s.ts_ms.to_string());
            out.push_str(",\"f\":[");
            for (k, v) in s.feat.iter().enumerate() {
                if k > 0 {
                    out.push(',');
                }
                push_f32(&mut out, *v);
            }
            out.push_str("]}");
        }
        out.push_str("],\"mlp\":{\"trained\":");
        out.push_str(if self.model.trained { "true" } else { "false" });
        out.push_str(",\"loss\":");
        push_f32(&mut out, self.model.last_loss);
        out.push_str(",\"acc\":");
        push_f32(&mut out, self.model.last_acc);
        out.push_str(",\"mean\":[");
        push_f32_slice(&mut out, &self.model.mean);
        out.push_str("],\"std\":[");
        push_f32_slice(&mut out, &self.model.std);
        out.push_str("],\"w1\":[");
        for (h, row) in self.model.w1.iter().enumerate() {
            if h > 0 {
                out.push(',');
            }
            out.push('[');
            push_f32_slice(&mut out, row);
            out.push(']');
        }
        out.push_str("],\"b1\":[");
        push_f32_slice(&mut out, &self.model.b1);
        out.push_str("],\"w2\":[");
        for (c, row) in self.model.w2.iter().enumerate() {
            if c > 0 {
                out.push(',');
            }
            out.push('[');
            push_f32_slice(&mut out, row);
            out.push(']');
        }
        out.push_str("],\"b2\":[");
        push_f32_slice(&mut out, &self.model.b2);
        out.push_str("]}}");
        out
    }

    /// Imports JSON (either replace or merge into existing samples).
    /// Returns number of samples imported, or Err on invalid schema.
    pub fn import_json(&mut self, json: &str, merge: bool) -> Result<usize, &'static str> {
        let parsed = parse_dataset_json(json)?;
        if !merge {
            self.samples.clear();
            self.model = parsed.model;
            self.dirty = false;
        }
        let added = parsed.samples.len();
        for s in parsed.samples {
            self.add_sample(s);
        }
        if merge || !self.model.trained {
            if self.samples.len() >= 12 {
                self.retrain();
            }
        } else {
            self.dirty = false;
        }
        Ok(added)
    }
}

fn push_f32(out: &mut String, v: f32) {
    let safe = if v.is_finite() { v } else { 0.0 };
    // Compact 4-decimal formatting keeps JSON small and deterministic
    let s = format!("{:.4}", safe);
    let trimmed = s.trim_end_matches('0').trim_end_matches('.');
    if trimmed.is_empty() || trimmed == "-0" {
        out.push('0');
    } else {
        out.push_str(trimmed);
    }
}

fn push_f32_slice(out: &mut String, arr: &[f32]) {
    for (i, v) in arr.iter().enumerate() {
        if i > 0 {
            out.push(',');
        }
        push_f32(out, *v);
    }
}

// --- Minimal strict recursive-descent JSON parser (only what our schema needs) ---

enum JVal {
    Null,
    Bool(bool),
    Num(f64),
    Str(String),
    Arr(Vec<JVal>),
    Obj(Vec<(String, JVal)>),
}

impl JVal {
    fn get(&self, key: &str) -> Option<&JVal> {
        if let JVal::Obj(entries) = self {
            entries.iter().find(|(k, _)| k == key).map(|(_, v)| v)
        } else {
            None
        }
    }
    fn as_f32(&self) -> Option<f32> {
        if let JVal::Num(n) = self {
            let f = *n as f32;
            if f.is_finite() { Some(f) } else { None }
        } else {
            None
        }
    }
    fn as_i64(&self) -> Option<i64> {
        if let JVal::Num(n) = self { Some(*n as i64) } else { None }
    }
    fn as_str(&self) -> Option<&str> {
        if let JVal::Str(s) = self { Some(s.as_str()) } else { None }
    }
    fn as_bool(&self) -> Option<bool> {
        if let JVal::Bool(b) = self { Some(*b) } else { None }
    }
    fn as_arr(&self) -> Option<&[JVal]> {
        if let JVal::Arr(a) = self { Some(a.as_slice()) } else { None }
    }
}

struct Parser<'a> {
    bytes: &'a [u8],
    pos: usize,
}

impl<'a> Parser<'a> {
    fn skip_ws(&mut self) {
        while self.pos < self.bytes.len() && matches!(self.bytes[self.pos], b' ' | b'\n' | b'\r' | b'\t') {
            self.pos += 1;
        }
    }
    fn peek(&self) -> Option<u8> {
        self.bytes.get(self.pos).copied()
    }
    fn eat(&mut self, ch: u8) -> Result<(), &'static str> {
        self.skip_ws();
        if self.peek() == Some(ch) {
            self.pos += 1;
            Ok(())
        } else {
            Err("unexpected_char")
        }
    }
    fn parse_val(&mut self) -> Result<JVal, &'static str> {
        self.skip_ws();
        match self.peek().ok_or("eof")? {
            b'{' => self.parse_obj(),
            b'[' => self.parse_arr(),
            b'"' => self.parse_str().map(JVal::Str),
            b't' => self.expect_kw(b"true", JVal::Bool(true)),
            b'f' => self.expect_kw(b"false", JVal::Bool(false)),
            b'n' => self.expect_kw(b"null", JVal::Null),
            b'-' | b'0'..=b'9' => self.parse_num().map(JVal::Num),
            _ => Err("bad_token"),
        }
    }
    fn expect_kw(&mut self, kw: &[u8], val: JVal) -> Result<JVal, &'static str> {
        if self.bytes[self.pos..].starts_with(kw) {
            self.pos += kw.len();
            Ok(val)
        } else {
            Err("bad_keyword")
        }
    }
    fn parse_str(&mut self) -> Result<String, &'static str> {
        self.eat(b'"')?;
        let mut s = String::new();
        while self.pos < self.bytes.len() {
            let b = self.bytes[self.pos];
            self.pos += 1;
            if b == b'"' {
                return Ok(s);
            }
            if b == b'\\' {
                let esc = *self.bytes.get(self.pos).ok_or("eof_escape")?;
                self.pos += 1;
                match esc {
                    b'"' => s.push('"'),
                    b'\\' => s.push('\\'),
                    b'/' => s.push('/'),
                    b'n' => s.push('\n'),
                    b'r' => s.push('\r'),
                    b't' => s.push('\t'),
                    _ => return Err("bad_escape"),
                }
            } else {
                s.push(b as char);
            }
        }
        Err("unterminated_str")
    }
    fn parse_num(&mut self) -> Result<f64, &'static str> {
        let start = self.pos;
        if self.peek() == Some(b'-') {
            self.pos += 1;
        }
        while let Some(b) = self.peek() {
            if matches!(b, b'0'..=b'9' | b'.' | b'e' | b'E' | b'+' | b'-') {
                self.pos += 1;
            } else {
                break;
            }
        }
        let slice = std::str::from_utf8(&self.bytes[start..self.pos]).map_err(|_| "bad_num")?;
        slice.parse::<f64>().map_err(|_| "bad_num")
    }
    fn parse_arr(&mut self) -> Result<JVal, &'static str> {
        self.eat(b'[')?;
        let mut items = Vec::new();
        self.skip_ws();
        if self.peek() == Some(b']') {
            self.pos += 1;
            return Ok(JVal::Arr(items));
        }
        loop {
            items.push(self.parse_val()?);
            self.skip_ws();
            match self.peek() {
                Some(b',') => self.pos += 1,
                Some(b']') => {
                    self.pos += 1;
                    return Ok(JVal::Arr(items));
                }
                _ => return Err("bad_arr"),
            }
        }
    }
    fn parse_obj(&mut self) -> Result<JVal, &'static str> {
        self.eat(b'{')?;
        let mut entries = Vec::new();
        self.skip_ws();
        if self.peek() == Some(b'}') {
            self.pos += 1;
            return Ok(JVal::Obj(entries));
        }
        loop {
            let k = self.parse_str()?;
            self.eat(b':')?;
            let v = self.parse_val()?;
            entries.push((k, v));
            self.skip_ws();
            match self.peek() {
                Some(b',') => self.pos += 1,
                Some(b'}') => {
                    self.pos += 1;
                    return Ok(JVal::Obj(entries));
                }
                _ => return Err("bad_obj"),
            }
        }
    }
}

fn fill_f32_arr<const N: usize>(val: Option<&JVal>, dst: &mut [f32; N]) -> bool {
    let Some(arr) = val.and_then(|v| v.as_arr()) else { return false };
    if arr.len() < N {
        return false;
    }
    for i in 0..N {
        let Some(f) = arr[i].as_f32() else { return false };
        dst[i] = f;
    }
    true
}

fn parse_dataset_json(json: &str) -> Result<Dataset, &'static str> {
    let mut parser = Parser { bytes: json.as_bytes(), pos: 0 };
    let root = parser.parse_val()?;
    let ver = root.get("schemaVersion").and_then(|v| v.as_i64()).unwrap_or(0) as u32;
    if ver != SCHEMA_VERSION {
        return Err("unsupported_schema_version");
    }
    let nf = root.get("numFeatures").and_then(|v| v.as_i64()).unwrap_or(0) as usize;
    if nf != NUM_FEATURES {
        return Err("feature_dim_mismatch");
    }
    let mut ds = Dataset::default();
    if let Some(arr) = root.get("samples").and_then(|v| v.as_arr()) {
        for item in arr {
            let Some(p_code) = item.get("p").and_then(|v| v.as_str()) else { continue };
            let Some(pose) = Pose::from_code(p_code) else { continue };
            let src = item.get("src").and_then(|v| v.as_str()).map(SampleSource::from_code).unwrap_or(SampleSource::Train);
            let cond = item.get("c").and_then(|v| v.as_str()).map(Condition::from_code).unwrap_or(Condition::Still);
            let ts_ms = item.get("t").and_then(|v| v.as_i64()).unwrap_or(0);
            let mut feat = [0.0f32; NUM_FEATURES];
            if fill_f32_arr(item.get("f"), &mut feat) {
                ds.samples.push(Sample { pose, source: src, cond, ts_ms, feat });
            }
        }
    }
    if let Some(mlp) = root.get("mlp") {
        let trained = mlp.get("trained").and_then(|v| v.as_bool()).unwrap_or(false);
        let hs = root.get("hiddenSize").and_then(|v| v.as_i64()).unwrap_or(0) as usize;
        if trained && hs == HIDDEN_SIZE {
            let mut m = MlpModel::default();
            let ok_m = fill_f32_arr(mlp.get("mean"), &mut m.mean);
            let ok_s = fill_f32_arr(mlp.get("std"), &mut m.std);
            let ok_b1 = fill_f32_arr(mlp.get("b1"), &mut m.b1);
            let ok_b2 = fill_f32_arr(mlp.get("b2"), &mut m.b2);
            let mut ok_w1 = false;
            if let Some(w1) = mlp.get("w1").and_then(|v| v.as_arr()) {
                if w1.len() == HIDDEN_SIZE {
                    ok_w1 = w1.iter().enumerate().all(|(h, row)| fill_f32_arr(Some(row), &mut m.w1[h]));
                }
            }
            let mut ok_w2 = false;
            if let Some(w2) = mlp.get("w2").and_then(|v| v.as_arr()) {
                if w2.len() == NUM_CLASSES {
                    ok_w2 = w2.iter().enumerate().all(|(c, row)| fill_f32_arr(Some(row), &mut m.w2[c]));
                }
            }
            if ok_m && ok_s && ok_b1 && ok_b2 && ok_w1 && ok_w2 {
                m.trained = true;
                m.last_loss = mlp.get("loss").and_then(|v| v.as_f32()).unwrap_or(0.0);
                m.last_acc = mlp.get("acc").and_then(|v| v.as_f32()).unwrap_or(0.0);
                ds.model = m;
            }
        }
    }
    Ok(ds)
}
