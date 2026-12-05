package com.esiang.micameraicon;

import android.app.Application;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.PackageItemInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.os.Build;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import dalvik.system.PathClassLoader;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MiCameraIconHook implements IXposedHookLoadPackage {
    private static final String TARGET = "com.android.camera";
    private static final String MODULE = "com.esiang.micameraicon";
    private static final String LAUNCHER = "com.google.android.apps.nexuslauncher";
    private static volatile Drawable pixelIcon;
    private static volatile ClassLoader cachedModuleLoader;
    private static volatile Resources cachedModuleRes;
    private static volatile String resolvedModuleApkPath;

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (!LAUNCHER.equals(lpparam.packageName)) return;
        XposedBridge.log("MiCameraIcon: hooked " + LAUNCHER);

        try {
            XposedHelpers.findAndHookMethod(PackageItemInfo.class, "loadIcon", PackageManager.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Object item = param.thisObject;
                            if (!(item instanceof PackageItemInfo)) return;
                            PackageItemInfo info = (PackageItemInfo) item;
                            if (!TARGET.equals(info.packageName)) return;
                            PackageManager pm = (PackageManager) param.args[0];
                            Drawable d = getPixelIcon(pm, lpparam.classLoader);
                            if (d != null) {
                                param.setResult(d);
                                XposedBridge.log("MiCameraIcon: replaced PackageItemInfo.loadIcon for " + TARGET);
                            }
                        } catch (Throwable t) {
                            XposedBridge.log("MiCameraIcon: error in loadIcon hook: " + t);
                        }
                    }
                });
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: failed hooking loadIcon: " + t);
        }

        try {
            XposedHelpers.findAndHookMethod(LauncherActivityInfo.class, "getIcon", int.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            LauncherActivityInfo info = (LauncherActivityInfo) param.thisObject;
                            if (info == null || info.getApplicationInfo() == null) return;
                            if (!TARGET.equals(info.getApplicationInfo().packageName)) return;
                            Application app = getCurrentApplication();
                            PackageManager pm = app != null ? app.getPackageManager() : null;
                            Drawable d = getPixelIcon(pm, lpparam.classLoader);
                            if (d != null) {
                                param.setResult(d);
                                XposedBridge.log("MiCameraIcon: replaced LauncherActivityInfo.getIcon for " + TARGET);
                            }
                        } catch (Throwable t) {
                            XposedBridge.log("MiCameraIcon: error in getIcon hook: " + t);
                        }
                    }
                });
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: failed hooking getIcon: " + t);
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

    private static String resolveModuleApkPath(PackageManager pm) {
        if (resolvedModuleApkPath != null) return resolvedModuleApkPath;
        try {
            if (pm != null) {
                ApplicationInfo modInfo = pm.getApplicationInfo(MODULE, 0);
                if (modInfo != null && modInfo.sourceDir != null) {
                    resolvedModuleApkPath = modInfo.sourceDir;
                    XposedBridge.log("MiCameraIcon: found module apk -> " + resolvedModuleApkPath);
                    return resolvedModuleApkPath;
                }
            }
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: getApplicationInfo failed: " + t);
        }

        // 兜底：从 /data/app 查找模块安装包路径
        try {
            java.io.File dataApp = new java.io.File("/data/app");
            if (dataApp.exists() && dataApp.isDirectory()) {
                String match = findApkRecursive(dataApp, MODULE);
                if (match != null) {
                    resolvedModuleApkPath = match;
                    XposedBridge.log("MiCameraIcon: found module apk via /data/app -> " + resolvedModuleApkPath);
                    return resolvedModuleApkPath;
                }
            }
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: scan /data/app failed: " + t);
        }
        return null;
    }

    private static String findApkRecursive(java.io.File dir, String pkgName) {
        java.io.File[] files = dir.listFiles();
        if (files == null) return null;
        for (java.io.File f : files) {
            if (f.isDirectory()) {
                String found = findApkRecursive(f, pkgName);
                if (found != null) return found;
            } else if (f.getName().endsWith(".apk") && f.getAbsolutePath().contains(pkgName)) {
                return f.getAbsolutePath();
            }
        }
        return null;
    }

    private static void ensureModuleResources(PackageManager pm, ClassLoader hostLoader) {
        if (cachedModuleRes != null && cachedModuleLoader != null) return;
        String apkPath = resolveModuleApkPath(pm);
        if (apkPath == null) return;
        try {
            cachedModuleLoader = new PathClassLoader(apkPath, hostLoader);
            AssetManager assetManager = AssetManager.class.newInstance();
            Method addAssetPath = AssetManager.class.getDeclaredMethod("addAssetPath", String.class);
            addAssetPath.setAccessible(true);
            addAssetPath.invoke(assetManager, apkPath);
            cachedModuleRes = new Resources(assetManager, null, null);
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: build module resources failed: " + t);
        }
    }

    private static int findMipmapId(ClassLoader loader, String name) {
        if (loader == null) return 0;
        try {
            Class<?> mipmapClass = Class.forName(MODULE + ".R$mipmap", true, loader);
            Field field = mipmapClass.getField(name);
            return field.getInt(null);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static Drawable getPixelIcon(PackageManager pm, ClassLoader hostLoader) {
        if (pixelIcon != null) {
            return pixelIcon.getConstantState() != null
                    ? pixelIcon.getConstantState().newDrawable().mutate()
                    : pixelIcon;
        }
        String resName = Build.VERSION.SDK_INT >= 26 ? "ic_micamera" : "pixelcamera_foreground";
        try {
            Application app = getCurrentApplication();
            if (app != null) {
                if (pm == null) pm = app.getPackageManager();
                Context moduleContext = app.createPackageContext(MODULE, Context.CONTEXT_IGNORE_SECURITY);
                int id = findMipmapId(moduleContext.getClassLoader(), resName);
                if (id != 0) {
                    Drawable d = moduleContext.getDrawable(id);
                    if (d != null) {
                        pixelIcon = d;
                        return d;
                    }
                }
            }

            ensureModuleResources(pm, hostLoader);
            if (cachedModuleRes != null && cachedModuleLoader != null) {
                int id = findMipmapId(cachedModuleLoader, resName);
                if (id != 0) {
                    Drawable d = Build.VERSION.SDK_INT >= 21
                            ? cachedModuleRes.getDrawable(id, null)
                            : cachedModuleRes.getDrawable(id);
                    if (d != null) {
                        pixelIcon = d;
                        return d;
                    }
                }
                XposedBridge.log("MiCameraIcon: mipmap '" + resName + "' not found in module (id=" + id + ")");
            }
            return null;
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: cannot load module icon: " + t);
            return null;
        }
    }
}
