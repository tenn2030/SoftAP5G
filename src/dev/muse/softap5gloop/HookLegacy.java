package dev.muse.softap5gloop;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** Legacy Xposed entry: hooks the OPPO region gate in system_server. */
public class HookLegacy implements IXposedHookLoadPackage {
    private static final String TARGET_CLASS =
            "com.oplus.server.wifi.hotspot.OplusSoftapP2pBandControl";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"android".equals(lpparam.packageName)) {
            return;
        }
        try {
            Class<?> clazz = XposedHelpers.findClass(TARGET_CLASS, lpparam.classLoader);
            XposedHelpers.findAndHookMethod(clazz, "isSoftapInOnly2GRegion",
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            param.setResult(false);
                        }
                    });
            XposedBridge.log("[SoftAP5G] hooked isSoftapInOnly2GRegion -> false");
        } catch (Throwable t) {
            XposedBridge.log("[SoftAP5G] hook failed: " + t);
        }
    }
}
