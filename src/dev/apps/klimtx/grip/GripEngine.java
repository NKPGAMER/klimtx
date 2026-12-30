package dev.apps.klimtx.grip;

import android.content.Context;

public interface GripEngine {
    enum Side {
        UNKNOWN("U"),
        LEFT("L"),
        RIGHT("R");

        public final String code;

        Side(String code) {
            this.code = code;
        }
    }

    enum OverrideMode {
        AUTO,
        FORCE_LEFT,
        FORCE_RIGHT
    }

    final class Snapshot {
        public long tsMs;
        public Side rawSide = Side.UNKNOWN;
        public Side stableSide = Side.UNKNOWN;
        public Side groundTruth = Side.UNKNOWN;
        public GripProfile.Pose pose = GripProfile.Pose.UNKNOWN;
        public int gate = GripNativeEngine.GATE_NONE;
        public int noiseFlags = 0;
        public boolean pickupActive;
        public boolean oneHandCollected;
        public float score;        // -1.0 (LEFT) .. +1.0 (RIGHT)
        public float confidence;   // 0.0 .. 1.0
        public float holdProgress; // 0.0 .. 1.0
        public String source = "none";

        public float rollDeg;
        public float pitchDeg;
        public float sampleHz;
        public float linRms;
        public float linHpRms;
        public float gyroRms;
        public float arcScore;
        public float arcConf;
        public float mlpLoss;
        public float mlpAcc;

        public final float[] gravity = new float[3];
        public final float[] linAcc = new float[3];
        public boolean hasLinAcc;
        public final float[] acc = new float[3];
        public final float[] gyro = new float[3];
        public final float[] rotVec = new float[4];
        public final float[] features = new float[GripNativeEngine.NUM_FEATURES];

        public boolean proxValid;
        public boolean proxNear;
        public float proxCm;

        public final float[] imuHand = new float[6];
        public boolean imuHandValid;

        public float sarAlgo;
        public boolean sarAlgoValid;

        public final float[] sarRaw = new float[3];
        public boolean sarRawValid;

        public float offhand;
        public boolean offhandValid;

        public Snapshot copy() {
            Snapshot s = new Snapshot();
            s.tsMs = tsMs;
            s.rawSide = rawSide;
            s.stableSide = stableSide;
            s.groundTruth = groundTruth;
            s.pose = pose;
            s.gate = gate;
            s.noiseFlags = noiseFlags;
            s.pickupActive = pickupActive;
            s.oneHandCollected = oneHandCollected;
            s.score = score;
            s.confidence = confidence;
            s.holdProgress = holdProgress;
            s.source = source;
            s.rollDeg = rollDeg;
            s.pitchDeg = pitchDeg;
            s.sampleHz = sampleHz;
            s.linRms = linRms;
            s.linHpRms = linHpRms;
            s.gyroRms = gyroRms;
            s.arcScore = arcScore;
            s.arcConf = arcConf;
            s.mlpLoss = mlpLoss;
            s.mlpAcc = mlpAcc;
            System.arraycopy(gravity, 0, s.gravity, 0, 3);
            System.arraycopy(linAcc, 0, s.linAcc, 0, 3);
            s.hasLinAcc = hasLinAcc;
            System.arraycopy(acc, 0, s.acc, 0, 3);
            System.arraycopy(gyro, 0, s.gyro, 0, 3);
            System.arraycopy(rotVec, 0, s.rotVec, 0, 4);
            System.arraycopy(features, 0, s.features, 0, GripNativeEngine.NUM_FEATURES);
            s.proxValid = proxValid;
            s.proxNear = proxNear;
            s.proxCm = proxCm;
            System.arraycopy(imuHand, 0, s.imuHand, 0, 6);
            s.imuHandValid = imuHandValid;
            s.sarAlgo = sarAlgo;
            s.sarAlgoValid = sarAlgoValid;
            System.arraycopy(sarRaw, 0, s.sarRaw, 0, 3);
            s.sarRawValid = sarRawValid;
            s.offhand = offhand;
            s.offhandValid = offhandValid;
            return s;
        }
    }

    interface Listener {
        void onSnapshot(Snapshot snapshot);
        void onSideChanged(Side prev, Side next, Snapshot snapshot);
    }

    void setListener(Listener listener);
    void start();
    void stop();
    void reloadProfile(Context ctx);
    void confirmLabel(GripProfile.Pose pose, int condId);
    void setMultiWindow(boolean inMultiWindow);
    void setSelfVibrating(boolean vibrating);
    float[] feedSwipeArc(float[] normalizedXy);
    void setOverride(OverrideMode mode);
    OverrideMode getOverride();
    void setDebounceMs(int ms);
    void setInvertTilt(boolean invert);
    void setGroundTruth(Side gt);
    Side getGroundTruth();
    int getLogCount();
    void clearLogs();
    String exportCsv(Context ctx);
    String getSensorsSummary();
}
