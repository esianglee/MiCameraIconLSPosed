package com.esiang.micameraicon;

import android.app.Application;
import android.content.Context;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.PackageItemInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Build;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MiCameraIconHook implements IXposedHookLoadPackage {
    private static final String TARGET = "com.android.camera";
    private static final String MODULE = "com.esiang.micameraicon";
    private static volatile Drawable pixelIcon;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"com.google.android.apps.nexuslauncher".equals(lpparam.packageName)) return;
        try {
            XposedHelpers.findAndHookMethod(PackageItemInfo.class, "loadIcon", PackageManager.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object item = param.thisObject;
                        if (!(item instanceof PackageItemInfo)) return;
                        PackageItemInfo info = (PackageItemInfo) item;
                        if (!TARGET.equals(info.packageName)) return;
                        Drawable d = getPixelIcon();
                        if (d != null) param.setResult(d);
                    }
                });
        } catch (Throwable t) {
            XposedBridge.log(t);
        }

        try {
            XposedHelpers.findAndHookMethod(LauncherActivityInfo.class, "getIcon", int.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            LauncherActivityInfo info = (LauncherActivityInfo) param.thisObject;
                            if (!TARGET.equals(info.getApplicationInfo().packageName)) return;
                            Drawable d = getPixelIcon();
                            if (d != null) param.setResult(d);
                        } catch (Throwable t) {
                            XposedBridge.log(t);
                        }
                    }
                });
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    private static Application getCurrentApplication() {
        try {
            Class<?> activityThreadClass = Class.forName("android.app.ActivityThread");
            Method currentAppMethod = activityThreadClass.getDeclaredMethod("currentApplication");
            currentAppMethod.setAccessible(true);
            Object app = currentAppMethod.invoke(null);
            if (app instanceof Application) {
                return (Application) app;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static int findMipmapId(Context moduleContext, String name) {
        try {
            Class<?> mipmapClass = Class.forName(MODULE + ".R$mipmap", true, moduleContext.getClassLoader());
            Field field = mipmapClass.getField(name);
            return field.getInt(null);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static Drawable getPixelIcon() {
        if (pixelIcon != null) {
            return pixelIcon.getConstantState() != null
                    ? pixelIcon.getConstantState().newDrawable().mutate()
                    : pixelIcon;
        }
        try {
            Application app = getCurrentApplication();
            if (app == null) return null;
            Context moduleContext = app.createPackageContext(MODULE, Context.CONTEXT_IGNORE_SECURITY);
            int id;
            if (Build.VERSION.SDK_INT >= 26) {
                id = findMipmapId(moduleContext, "ic_micamera");
            } else {
                id = findMipmapId(moduleContext, "pixelcamera_foreground");
            }
            if (id == 0) return null;
            Drawable d = moduleContext.getDrawable(id);
            pixelIcon = d;
            return d;
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: cannot load module icon: " + t);
            return null;
        }
    }
}
