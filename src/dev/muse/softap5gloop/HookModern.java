package dev.muse.softap5gloop;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam;

/** Modern libxposed entry: hooks the OPPO region gate in system_server. */
public class HookModern extends XposedModule {
    private static final String TARGET_CLASS =
            "com.oplus.server.wifi.hotspot.OplusSoftapP2pBandControl";

    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        try {
            Class<?> clazz = Class.forName(TARGET_CLASS, false, param.getClassLoader());
            Method m = clazz.getDeclaredMethod("isSoftapInOnly2GRegion");
            hook(m).intercept(new XposedInterface.Hooker() {
                @Override
                public Object intercept(XposedInterface.Chain chain) {
                    return Boolean.FALSE;
                }
            });
            log(4, "SoftAP5G", "hooked isSoftapInOnly2GRegion -> false");
        } catch (Throwable t) {
            log(6, "SoftAP5G", "hook failed: " + t);
        }
    }
}
