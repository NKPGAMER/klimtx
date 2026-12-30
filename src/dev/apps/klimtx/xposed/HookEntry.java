package dev.apps.klimtx.xposed;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import dev.apps.klimtx.xposed.camera.CameraHorizonHook;
import java.util.List;

public class HookEntry implements IXposedHookLoadPackage {
    private static final String SELF_PKG = "dev.apps.klimtx";
    private static final String SETTINGS_PKG = "com.android.settings";
    private static final String CAMERA_PKG = "com.android.camera";
    private static final String ENTRY_TITLE = "KlimtX Manager";
    private static final long KLIMTX_HEADER_ID = 0x7A4B4C58L;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (SELF_PKG.equals(lpparam.packageName)) {
            hookSelf(lpparam.classLoader);
        } else if (SETTINGS_PKG.equals(lpparam.packageName)) {
            hookSettingsEntry(lpparam.classLoader);
        } else if (CAMERA_PKG.equals(lpparam.packageName)) {
            CameraHorizonHook.init(lpparam);
        }
    }

    private void hookSelf(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(
                "dev.apps.klimtx.core.CapabilityManager",
                cl,
                "isLsposedActive",
                XC_MethodReplacement.returnConstant(Boolean.TRUE)
            );
        } catch (Throwable t) {
            XposedBridge.log("[KlimtX] self-hook failed: " + t);
        }
    }

    private void hookSettingsEntry(final ClassLoader cl) {
        try {
            final Class<?> headerClass = XposedHelpers.findClass(
                "com.android.settingslib.miuisettings.preference.PreferenceActivity$Header", cl);
            final Class<?> miuiSettingsClass = XposedHelpers.findClass(
                "com.android.settings.MiuiSettings", cl);

            // 1. Inject KlimtX Manager header entry into Settings main list
            XposedHelpers.findAndHookMethod(miuiSettingsClass, "updateHeaderList", List.class,
                new XC_MethodHook() {
                    @Override
                    @SuppressWarnings("unchecked")
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            List<Object> headers = (List<Object>) param.args[0];
                            if (headers == null) return;
                            for (Object h : headers) {
                                if (h != null && XposedHelpers.getLongField(h, "id") == KLIMTX_HEADER_ID) {
                                    return;
                                }
                            }
                            Object entry = XposedHelpers.newInstance(headerClass);
                            XposedHelpers.setLongField(entry, "id", KLIMTX_HEADER_ID);
                            XposedHelpers.setObjectField(entry, "title", ENTRY_TITLE);
                            // Set non-zero iconRes so HyperOS HeaderAdapter keeps ImageView visible
                            try {
                                XposedHelpers.setIntField(entry, "iconRes", android.R.drawable.sym_def_app_icon);
                            } catch (Throwable ignored) {}
                            Intent launch = new Intent()
                                .setClassName(SELF_PKG, "dev.apps.klimtx.MainActivity")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            XposedHelpers.setObjectField(entry, "intent", launch);
                            int insertIdx = Math.min(2, headers.size());
                            headers.add(insertIdx, entry);
                        } catch (Throwable t) {
                            XposedBridge.log("[KlimtX] updateHeaderList inject failed: " + t);
                        }
                    }
                });

            // 2. Bind KlimtX app icon onto the injected header row (uses getItem / mHeaders)
            try {
                Class<?> adapterClass = XposedHelpers.findClass(
                    "com.android.settings.MiuiSettings$HeaderAdapter", cl);
                XposedBridge.hookAllMethods(adapterClass, "onBindViewHolder", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            if (param.args.length < 2) return;
                            Object holder = param.args[0];
                            int pos = ((Integer) param.args[1]).intValue();
                            Object h = null;
                            try {
                                h = XposedHelpers.callMethod(param.thisObject, "getItem", pos);
                            } catch (Throwable ignored) {}
                            if (h == null) {
                                try {
                                    List<?> items = (List<?>) XposedHelpers.getObjectField(param.thisObject, "mHeaders");
                                    if (items != null && pos >= 0 && pos < items.size()) {
                                        h = items.get(pos);
                                    }
                                } catch (Throwable ignored) {}
                            }
                            if (h == null || XposedHelpers.getLongField(h, "id") != KLIMTX_HEADER_ID) return;

                            ImageView iconView = null;
                            try {
                                iconView = (ImageView) XposedHelpers.getObjectField(holder, "icon");
                            } catch (Throwable ignored) {}
                            View itemView = null;
                            try {
                                itemView = (View) XposedHelpers.getObjectField(holder, "itemView");
                            } catch (Throwable ignored) {}
                            if (iconView == null && itemView != null) {
                                iconView = itemView.findViewById(android.R.id.icon);
                            }
                            if (iconView == null && itemView instanceof ViewGroup) {
                                iconView = findFirstImageView((ViewGroup) itemView);
                            }
                            if (iconView != null) {
                                Context ctx = iconView.getContext();
                                Drawable d = loadSelfIcon(ctx);
                                if (d != null) {
                                    iconView.clearColorFilter();
                                    iconView.setImageTintList(null);
                                    iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                                    iconView.setAdjustViewBounds(true);
                                    iconView.setImageDrawable(d);
                                    iconView.setVisibility(View.VISIBLE);
                                }
                            }
                        } catch (Throwable t) {
                            XposedBridge.log("[KlimtX] HeaderAdapter icon bind failed: " + t);
                        }
                    }
                });
            } catch (Throwable t) {
                XposedBridge.log("[KlimtX] HeaderAdapter hook skipped: " + t);
            }

            // 3. Handle tap on KlimtX Manager header entry
            XposedBridge.hookAllMethods(miuiSettingsClass, "onHeaderClick", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args.length < 1 || param.args[0] == null) return;
                        long id = XposedHelpers.getLongField(param.args[0], "id");
                        if (id == KLIMTX_HEADER_ID) {
                            Activity act = (Activity) param.thisObject;
                            Intent launch = new Intent()
                                .setClassName(SELF_PKG, "dev.apps.klimtx.MainActivity")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            act.startActivity(launch);
                            param.setResult(null);
                        }
                    } catch (Throwable t) {
                        XposedBridge.log("[KlimtX] onHeaderClick failed: " + t);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("[KlimtX] Settings hook failed: " + t);
        }
    }

    private static ImageView findFirstImageView(ViewGroup vg) {
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c instanceof ImageView) return (ImageView) c;
            if (c instanceof ViewGroup) {
                ImageView found = findFirstImageView((ViewGroup) c);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static Drawable loadSelfIcon(Context ctx) {
        Drawable raw = null;
        try {
            raw = ctx.getPackageManager().getApplicationIcon(SELF_PKG);
        } catch (Throwable ignored) {}
        if (raw == null) {
            try {
                Context modCtx = ctx.createPackageContext(SELF_PKG, Context.CONTEXT_IGNORE_SECURITY);
                int id = modCtx.getResources().getIdentifier("ic_launcher", "mipmap", SELF_PKG);
                if (id != 0) raw = modCtx.getDrawable(id);
            } catch (Throwable ignored) {}
        }
        if (raw == null) return null;
        try {
            int px = Math.round(28f * ctx.getResources().getDisplayMetrics().density);
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                px, px, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(bmp);
            raw.setBounds(0, 0, px, px);
            raw.draw(canvas);
            return new android.graphics.drawable.BitmapDrawable(ctx.getResources(), bmp);
        } catch (Throwable ignored) {
            return raw;
        }
    }
}
