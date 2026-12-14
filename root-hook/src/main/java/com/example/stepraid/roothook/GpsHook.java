package com.example.stepraid.roothook;

import android.location.Location;
import android.os.Build;
import android.os.Bundle;
import com.example.stepraid.gps.GpsProtocol;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.util.List;

public final class GpsHook implements IXposedHookLoadPackage {
    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam param) {
        if (!"android".equals(param.packageName) || !"android".equals(param.processName)) return;
        if (Build.VERSION.SDK_INT != 36) {
            XposedBridge.log("PokePal GPS hook: unsupported Android API " + Build.VERSION.SDK_INT);
            return;
        }
        Class<?> mockProvider = XposedHelpers.findClass(
                "com.android.server.location.provider.MockLocationProvider", param.classLoader);
        Class<?> provider = XposedHelpers.findClass(
                "com.android.server.location.provider.AbstractLocationProvider", param.classLoader);
        Class<?> result = XposedHelpers.findClass("android.location.LocationResult", param.classLoader);
        XposedHelpers.findAndHookMethod(provider, "reportLocation", result, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam hook) {
                if (!mockProvider.isInstance(hook.thisObject)) return;
                Object state = XposedHelpers.callMethod(hook.thisObject, "getState");
                Object identity = XposedHelpers.getObjectField(state, "identity");
                if (identity == null) return;
                String owner = (String) XposedHelpers.callMethod(identity, "getPackageName");
                Object locations = XposedHelpers.callMethod(hook.args[0], "asList");
                for (Object item : (List<?>) locations) {
                    Location location = (Location) item;
                    Bundle extras = location.getExtras();
                    if (extras != null && GpsProtocol.shouldClearMock(owner,
                            extras.getBoolean(GpsProtocol.SIMULATED),
                            extras.getBoolean(GpsProtocol.ROOTED),
                            extras.getInt(GpsProtocol.VERSION))) {
                        location.setMock(false);
                        extras.putBoolean(GpsProtocol.ACK, true);
                        location.setExtras(extras);
                    }
                }
            }
        });
        XposedBridge.log("PokePal GPS hook: installed for API 36; Poke Pal root requests only");
    }
}
