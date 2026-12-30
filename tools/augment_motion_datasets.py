#!/usr/bin/env python3
"""
Augments an exported KlimtX Grip-Aware JSON (schemaVersion=3) with real-world
WALKING and DRIVING IMU motion-noise envelopes fetched from public GitHub datasets:
  - Walking (hand-held): AZI350/Smartphone-IMU-Three-Positions-Dataset
  - Driving (vehicle):   umi001/driverBehaviorDataset

Why augment instead of importing raw angles?
External datasets do not label Left vs Right grip orientation. Merging their
measured (lin_rms, lin_hp_rms, gyro_rms) motion noise onto *your own* L/R samples
teaches the TinyML MLP to keep classifying your real grip accurately while walking
or riding in a vehicle, without poisoning Left/Right angles.

Usage:
  python3 augment_motion_datasets.py <exported_grip_model.json> -o grip_model_aug.json
"""
import argparse
import csv
import io
import json
import math
import urllib.request

WALK_URLS = [
    "https://raw.githubusercontent.com/AZI350/Smartphone-IMU-Three-Positions-Dataset/main/participant_001/hand/walking/trial_01.csv",
    "https://raw.githubusercontent.com/AZI350/Smartphone-IMU-Three-Positions-Dataset/main/participant_002/hand/walking/trial_01.csv",
]
DRIVE_LIN_URL = "https://raw.githubusercontent.com/umi001/driverBehaviorDataset/master/data/16/aceleracaoLinear_terra.csv"
DRIVE_GYRO_URL = "https://raw.githubusercontent.com/umi001/driverBehaviorDataset/master/data/16/giroscopio_terra.csv"


def fetch_text(url):
    req = urllib.request.Request(url, headers={"User-Agent": "KlimtX-GripAug/1.0"})
    with urllib.request.urlopen(req, timeout=15) as resp:
        return resp.read().decode("utf-8", errors="ignore")


def compute_window_envelopes(lin_vecs, gyro_vecs, window=24, step=16, max_envs=60):
    """Computes (lin_rms, lin_hp_rms, gyro_rms) using the same 3-axis HP formula as Rust pipeline."""
    envs = []
    n = min(len(lin_vecs), len(gyro_vecs))
    if n < window:
        return envs
    ema = [0.0, 0.0, 0.0]
    hp_mags = []
    lin_mags = []
    gy_mags = []
    for i in range(n):
        lx, ly, lz = lin_vecs[i]
        gx, gy, gz = gyro_vecs[i]
        ema[0] += 0.22 * (lx - ema[0])
        ema[1] += 0.22 * (ly - ema[1])
        ema[2] += 0.22 * (lz - ema[2])
        hp = math.sqrt((lx - ema[0]) ** 2 + (ly - ema[1]) ** 2 + (lz - ema[2]) ** 2)
        lin_mags.append(math.sqrt(lx * lx + ly * ly + lz * lz))
        hp_mags.append(hp)
        gy_mags.append(math.sqrt(gx * gx + gy * gy + gz * gz))
    for start in range(window, n, step):
        sl_l = lin_mags[start - window:start]
        sl_h = hp_mags[start - window:start]
        sl_g = gy_mags[start - window:start]
        lrms = math.sqrt(sum(v * v for v in sl_l) / window)
        hrms = math.sqrt(sum(v * v for v in sl_h) / window)
        grms = math.sqrt(sum(v * v for v in sl_g) / window)
        envs.append((round(lrms, 4), round(hrms, 4), round(grms, 4)))
        if len(envs) >= max_envs:
            break
    return envs


def parse_azi350_csv(text):
    rows = list(csv.DictReader(io.StringIO(text)))
    if not rows:
        return [], []
    cols = {k.lower().strip(): k for k in rows[0].keys() if k}
    def pick(*names):
        for nm in names:
            if nm in cols:
                return cols[nm]
        return None
    ax = pick("motionuseraccelerationx", "useraccx", "linaccx", "ax")
    ay = pick("motionuseraccelerationy", "useraccy", "linaccy", "ay")
    az = pick("motionuseraccelerationz", "useraccz", "linaccz", "az")
    gx = pick("motionrotationratex", "gyrorotationx", "gyrox", "gx")
    gy = pick("motionrotationratey", "gyrorotationy", "gyroy", "gy")
    gz = pick("motionrotationratez", "gyrorotationz", "gyroz", "gz")
    if not all([ax, ay, az, gx, gy, gz]):
        return [], []
    # AZI350 motionUserAcceleration is already in m/s^2 (acc - gravity = userAcc)
    lin_v, gy_v = [], []
    for r in rows[:2000]:
        try:
            lin_v.append((float(r[ax]), float(r[ay]), float(r[az])))
            gy_v.append((float(r[gx]), float(r[gy]), float(r[gz])))
        except (ValueError, TypeError):
            continue
    return lin_v, gy_v


def parse_xyz_csv(text):
    reader = csv.reader(io.StringIO(text))
    vecs = []
    for row in reader:
        if len(row) < 5:
            continue
        try:
            # umi001 format: timestamp, uptimeNanos, x, y, z
            vecs.append((float(row[2]), float(row[3]), float(row[4])))
        except ValueError:
            continue
        if len(vecs) >= 2000:
            break
    return vecs


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("input_json", help="Exported grip_model_*.json (schemaVersion=3)")
    ap.add_argument("-o", "--output", default="grip_model_motion_aug.json")
    ap.add_argument("--per-cond", type=int, default=30, help="Augmented samples per hand per condition")
    args = ap.parse_args()

    with open(args.input_json, "r", encoding="utf-8") as f:
        data = json.load(f)
    if data.get("schemaVersion") != 3:
        raise SystemExit(f"Unsupported schemaVersion: {data.get('schemaVersion')}")

    samples = data.get("samples", [])
    hand_bases = {
        "L": [s for s in samples if s.get("p") == "L" and s.get("c") == "STILL"],
        "R": [s for s in samples if s.get("p") == "R" and s.get("c") == "STILL"],
    }
    if not hand_bases["L"] or not hand_bases["R"]:
        raise SystemExit("Input JSON must contain STILL samples for both L and R hands.")

    walk_envs = []
    for url in WALK_URLS:
        try:
            lv, gv = parse_azi350_csv(fetch_text(url))
            walk_envs.extend(compute_window_envelopes(lv, gv, max_envs=args.per_cond))
        except Exception as exc:
            print(f"WARN walk fetch failed ({url}): {exc}")

    drive_envs = []
    try:
        lv = parse_xyz_csv(fetch_text(DRIVE_LIN_URL))
        gv = parse_xyz_csv(fetch_text(DRIVE_GYRO_URL))
        drive_envs = compute_window_envelopes(lv, gv, max_envs=args.per_cond)
    except Exception as exc:
        print(f"WARN drive fetch failed: {exc}")

    added = 0
    for cond_name, envs in [("WALK", walk_envs[:args.per_cond]), ("DRIVE", drive_envs[:args.per_cond])]:
        for pose in ("L", "R"):
            bases = hand_bases[pose]
            for idx, (lrms, hrms, grms) in enumerate(envs):
                base = bases[idx % len(bases)]
                feat = list(base["f"])
                feat[4] = lrms
                feat[5] = hrms
                feat[6] = grms
                samples.append({
                    "p": pose,
                    "src": "TRAIN",
                    "c": cond_name,
                    "t": int(base.get("t", 0)) + idx + 1,
                    "f": feat,
                })
                added += 1

    data["samples"] = samples
    # Mark untrained so app retrains MLP cleanly upon Import JSON (Merge/Replace)
    if "mlp" in data:
        data["mlp"]["trained"] = False
    with open(args.output, "w", encoding="utf-8") as f:
        json.dump(data, f, separators=(",", ":"))
    print(f"Wrote {args.output}: added {added} WALK/DRIVE augmented samples (walk_envs={len(walk_envs)}, drive_envs={len(drive_envs)})")


if __name__ == "__main__":
    main()
