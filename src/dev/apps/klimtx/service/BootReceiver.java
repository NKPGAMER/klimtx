package dev.apps.klimtx.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import dev.apps.klimtx.core.CapabilityManager;
import dev.apps.klimtx.core.KernelController;
import dev.apps.klimtx.core.KlimtConfig;
import dev.apps.klimtx.grip.GripCallService;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(final Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
            && !Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)) {
            return;
        }
        final PendingResult pending = goAsync();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    KlimtConfig cfg = KlimtConfig.load(context);
                    CapabilityManager.Status cap = CapabilityManager.refresh();
                    if (cap.hasRoot) {
                        KlimtConfig.syncFromModuleStorage(context, cfg);
                    }
                    // Unleash mode always resets to 0 on reboot for safety
                    cfg.unleashMode = 0;
                    cfg.save(context);
                    if (cfg.gripAwareEnabled == 1) {
                        GripCallService.syncState(context);
                    }
                    if (cap.hasRoot && cap.aureumKernel) {
                        KlimtConfig.syncToModuleStorage(cfg);
                        KernelController.restoreAllCores();
                        KernelController.applyCharging(cfg);
                        KernelController.applyPerformance(cfg);
                        if (cfg.needsGameWatcher()) {
                            GameWatcherService.syncState(context);
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    pending.finish();
                }
            }
        }, "KlimtX-BootApply").start();
    }
}
