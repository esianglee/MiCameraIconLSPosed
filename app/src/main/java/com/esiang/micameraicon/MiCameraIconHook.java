package com.esiang.micameraicon;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageItemInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.UserHandle;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Enumeration;
import java.util.List;

import dalvik.system.BaseDexClassLoader;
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
    private static volatile boolean loggedListDetails = false;
    private static volatile boolean scannedLauncherClasses = false;

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (!LAUNCHER.equals(lpparam.packageName)) return;
        XposedBridge.log("MiCameraIcon: hooked " + LAUNCHER);

        hookLauncherAppsActivityList(lpparam.classLoader);
        scanIconClassesOnce(lpparam.classLoader);
    }

    private static void scanIconClassesOnce(final ClassLoader hostLoader) {
        if (scannedLauncherClasses) return;
        scannedLauncherClasses = true;
        try {
            if (!(hostLoader instanceof BaseDexClassLoader)) {
                XposedBridge.log("MiCameraIcon: hostLoader is not BaseDexClassLoader: " + hostLoader);
                return;
            }
            Object pathList = XposedHelpers.getObjectField(hostLoader, "pathList");
            Object[] dexElements = (Object[]) XposedHelpers.getObjectField(pathList, "dexElements");
            if (dexElements == null) return;

            StringBuilder matched = new StringBuilder("MiCameraIcon: icon classes -> ");
            int count = 0;

            for (Object element : dexElements) {
                Object dexFile = XposedHelpers.getObjectField(element, "dexFile");
                if (dexFile == null) continue;
                Enumeration<String> entries = (Enumeration<String>) XposedHelpers.callMethod(dexFile, "entries");
                while (entries != null && entries.hasMoreElements()) {
                    String clsName = entries.nextElement();
                    String lower = clsName.toLowerCase();
                    if ((lower.contains("iconcache") || lower.contains("baseiconcache") || lower.contains("iconfactory"))
                            && !clsName.contains("$")) {
                        matched.append(clsName).append(" | ");
                        count++;
                        if (count >= 15) break;
                    }
                }
                if (count >= 15) break;
            }
            XposedBridge.log(count > 0 ? matched.toString() : "MiCameraIcon: no iconcache/iconfactory class found");
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: scan classes error: " + t);
        }
    }

    private static void hookLauncherAppsActivityList(final ClassLoader hostLoader) {
        try {
            XposedHelpers.findAndHookMethod(LauncherApps.class, "getActivityList", String.class, UserHandle.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            String pkgArg = (String) param.args[0];
                            if (pkgArg != null && !TARGET.equals(pkgArg)) return;
                            Object res = param.getResult();
                            if (res instanceof List<?>) {
                                List<?> list = (List<?>) res;
                                for (Object item : list) {
                                    if (item instanceof LauncherActivityInfo) {
                                        LauncherActivityInfo lai = (LauncherActivityInfo) item;
                                        if (lai.getApplicationInfo() != null
                                                && TARGET.equals(lai.getApplicationInfo().packageName)) {
                                            if (!loggedListDetails) {
                                                loggedListDetails = true;
                                                ComponentName cn = lai.getComponentName();
                                                ApplicationInfo ai = lai.getApplicationInfo();
                                                ActivityInfo actInfo = null;
                                                try {
                                                    Field f = LauncherActivityInfo.class.getDeclaredField("mActivityInfo");
                                                    f.setAccessible(true);
                                                    Object v = f.get(lai);
                                                    if (v instanceof ActivityInfo) actInfo = (ActivityInfo) v;
                                                } catch (Throwable ignored) {
                                                }
                                                XposedBridge.log("MiCameraIcon: lai cmp=" + (cn != null ? cn.flattenToShortString() : "null")
                                                        + ", aiIcon=0x" + Integer.toHexString(ai.icon)
                                                        + ", actIcon=0x" + (actInfo != null ? Integer.toHexString(actInfo.icon) : "0"));
                                            }
                                            break;
                                        }
                                    }
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                });
        } catch (Throwable ignored) {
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

    private static PackageManager getCurrentPackageManager() {
        Application app = getCurrentApplication();
        return app != null ? app.getPackageManager() : null;
    }

    private static String resolveModuleApkPath(PackageManager pm) {
        if (resolvedModuleApkPath != null) return resolvedModuleApkPath;
        try {
            if (pm != null) {
                ApplicationInfo modInfo = pm.getApplicationInfo(MODULE, 0);
                if (modInfo != null && modInfo.sourceDir != null) {
                    resolvedModuleApkPath = modInfo.sourceDir;
                    return resolvedModuleApkPath;
                }
            }
        } catch (Throwable ignored) {
        }

        try {
            File dataApp = new File("/data/app");
            if (dataApp.exists() && dataApp.isDirectory()) {
                String found = findApkRecursive(dataApp, MODULE);
                if (found != null) {
                    resolvedModuleApkPath = found;
                    return resolvedModuleApkPath;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String findApkRecursive(File dir, String pkgName) {
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            if (f.isDirectory()) {
                String match = findApkRecursive(f, pkgName);
                if (match != null) return match;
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
        } catch (Throwable ignored) {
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

    private static Drawable loadDrawableByName(Context moduleContext, String resName) {
        if (moduleContext != null) {
            int id = findMipmapId(moduleContext.getClassLoader(), resName);
            if (id != 0) {
                Drawable d = moduleContext.getDrawable(id);
                if (d != null) return d;
            }
        }
        if (cachedModuleRes != null && cachedModuleLoader != null) {
            int id = findMipmapId(cachedModuleLoader, resName);
            if (id != 0) {
                Drawable d = Build.VERSION.SDK_INT >= 21
                        ? cachedModuleRes.getDrawable(id, null)
                        : cachedModuleRes.getDrawable(id);
                if (d != null) return d;
            }
        }
        return null;
    }

    private static Drawable getPixelIcon(PackageManager pm, ClassLoader hostLoader) {
        if (pixelIcon != null) {
            return pixelIcon.getConstantState() != null
                    ? pixelIcon.getConstantState().newDrawable().mutate()
                    : pixelIcon;
        }
        String[] candidates = Build.VERSION.SDK_INT >= 26
                ? new String[]{"ic_micamera", "pixelcamera_foreground"}
                : new String[]{"pixelcamera_foreground", "ic_micamera"};
        try {
            Application app = getCurrentApplication();
            Context moduleContext = null;
            if (app != null) {
                if (pm == null) pm = app.getPackageManager();
                moduleContext = app.createPackageContext(MODULE, Context.CONTEXT_IGNORE_SECURITY);
            }
            ensureModuleResources(pm, hostLoader);

            for (String name : candidates) {
                Drawable d = loadDrawableByName(moduleContext, name);
                if (d != null) {
                    pixelIcon = d;
                    return d;
                }
            }
            return null;
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: getPixelIcon error: " + t);
            return null;
        }
    }
}
