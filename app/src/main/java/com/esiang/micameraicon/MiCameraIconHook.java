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
import java.util.List;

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

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (!LAUNCHER.equals(lpparam.packageName)) return;
        XposedBridge.log("MiCameraIcon: hooked " + LAUNCHER);

        hookLoadIcon(lpparam.classLoader);
        hookLoadUnbadgedIcon(lpparam.classLoader);
        hookLauncherActivityGetIcon(lpparam.classLoader);
        hookLauncherActivityGetBadgedIcon(lpparam.classLoader);
        hookPackageManagerIcons(lpparam.classLoader);
        hookLauncherAppsActivityList(lpparam.classLoader);
    }

    private static void hookLoadIcon(final ClassLoader hostLoader) {
        XC_MethodHook hook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    PackageItemInfo info = (PackageItemInfo) param.thisObject;
                    if (info == null || !TARGET.equals(info.packageName)) return;
                    PackageManager pm = param.args.length > 0 && param.args[0] instanceof PackageManager
                            ? (PackageManager) param.args[0]
                            : getCurrentPackageManager();
                    Drawable d = getPixelIcon(pm, hostLoader);
                    if (d != null) {
                        param.setResult(d);
                        XposedBridge.log("MiCameraIcon: replaced PackageItemInfo.loadIcon (" + info.getClass().getSimpleName() + ")");
                    }
                } catch (Throwable t) {
                    XposedBridge.log("MiCameraIcon: error in loadIcon: " + t);
                }
            }
        };

        try {
            XposedHelpers.findAndHookMethod(PackageItemInfo.class, "loadIcon", PackageManager.class, hook);
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: failed hook loadIcon(PM): " + t);
        }
        try {
            XposedHelpers.findAndHookMethod(PackageItemInfo.class, "loadIcon", PackageManager.class, boolean.class, hook);
        } catch (Throwable ignored) {
        }
    }

    private static void hookLoadUnbadgedIcon(final ClassLoader hostLoader) {
        try {
            XposedHelpers.findAndHookMethod(PackageItemInfo.class, "loadUnbadgedIcon", PackageManager.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            PackageItemInfo info = (PackageItemInfo) param.thisObject;
                            if (info == null || !TARGET.equals(info.packageName)) return;
                            PackageManager pm = (PackageManager) param.args[0];
                            Drawable d = getPixelIcon(pm, hostLoader);
                            if (d != null) {
                                param.setResult(d);
                                XposedBridge.log("MiCameraIcon: replaced PackageItemInfo.loadUnbadgedIcon");
                            }
                        } catch (Throwable t) {
                            XposedBridge.log("MiCameraIcon: error in loadUnbadgedIcon: " + t);
                        }
                    }
                });
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: failed hook loadUnbadgedIcon: " + t);
        }
    }

    private static void hookLauncherActivityGetIcon(final ClassLoader hostLoader) {
        try {
            XposedHelpers.findAndHookMethod(LauncherActivityInfo.class, "getIcon", int.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            LauncherActivityInfo info = (LauncherActivityInfo) param.thisObject;
                            if (info == null || info.getApplicationInfo() == null) return;
                            if (!TARGET.equals(info.getApplicationInfo().packageName)) return;
                            Drawable d = getPixelIcon(getCurrentPackageManager(), hostLoader);
                            if (d != null) {
                                param.setResult(d);
                                XposedBridge.log("MiCameraIcon: replaced LauncherActivityInfo.getIcon");
                            }
                        } catch (Throwable t) {
                            XposedBridge.log("MiCameraIcon: error in getIcon: " + t);
                        }
                    }
                });
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: failed hook getIcon: " + t);
        }
    }

    private static void hookLauncherActivityGetBadgedIcon(final ClassLoader hostLoader) {
        try {
            XposedHelpers.findAndHookMethod(LauncherActivityInfo.class, "getBadgedIcon", int.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            LauncherActivityInfo info = (LauncherActivityInfo) param.thisObject;
                            if (info == null || info.getApplicationInfo() == null) return;
                            if (!TARGET.equals(info.getApplicationInfo().packageName)) return;
                            Drawable d = getPixelIcon(getCurrentPackageManager(), hostLoader);
                            if (d != null) {
                                param.setResult(d);
                                XposedBridge.log("MiCameraIcon: replaced LauncherActivityInfo.getBadgedIcon");
                            }
                        } catch (Throwable t) {
                            XposedBridge.log("MiCameraIcon: error in getBadgedIcon: " + t);
                        }
                    }
                });
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: failed hook getBadgedIcon: " + t);
        }
    }

    private static void hookPackageManagerIcons(final ClassLoader hostLoader) {
        XC_MethodHook stringHook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    if (param.args.length > 0 && TARGET.equals(param.args[0])) {
                        PackageManager pm = (PackageManager) param.thisObject;
                        Drawable d = getPixelIcon(pm, hostLoader);
                        if (d != null) {
                            param.setResult(d);
                            XposedBridge.log("MiCameraIcon: replaced PM.getApplicationIcon(String)");
                        }
                    }
                } catch (Throwable t) {
                    XposedBridge.log("MiCameraIcon: error in PM string icon: " + t);
                }
            }
        };

        XC_MethodHook appInfoHook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    if (param.args.length > 0 && param.args[0] instanceof ApplicationInfo) {
                        ApplicationInfo info = (ApplicationInfo) param.args[0];
                        if (!TARGET.equals(info.packageName)) return;
                        PackageManager pm = (PackageManager) param.thisObject;
                        Drawable d = getPixelIcon(pm, hostLoader);
                        if (d != null) {
                            param.setResult(d);
                            XposedBridge.log("MiCameraIcon: replaced PM.getApplicationIcon(ApplicationInfo)");
                        }
                    }
                } catch (Throwable t) {
                    XposedBridge.log("MiCameraIcon: error in PM appInfo icon: " + t);
                }
            }
        };

        XC_MethodHook componentHook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    if (param.args.length > 0 && param.args[0] instanceof ComponentName) {
                        ComponentName cn = (ComponentName) param.args[0];
                        if (!TARGET.equals(cn.getPackageName())) return;
                        PackageManager pm = (PackageManager) param.thisObject;
                        Drawable d = getPixelIcon(pm, hostLoader);
                        if (d != null) {
                            param.setResult(d);
                            XposedBridge.log("MiCameraIcon: replaced PM.getActivityIcon(ComponentName)");
                        }
                    }
                } catch (Throwable t) {
                    XposedBridge.log("MiCameraIcon: error in PM component icon: " + t);
                }
            }
        };

        XC_MethodHook intentHook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    if (param.args.length > 0 && param.args[0] instanceof Intent) {
                        Intent intent = (Intent) param.args[0];
                        String pkg = intent.getPackage();
                        if (pkg == null && intent.getComponent() != null) {
                            pkg = intent.getComponent().getPackageName();
                        }
                        if (!TARGET.equals(pkg)) return;
                        PackageManager pm = (PackageManager) param.thisObject;
                        Drawable d = getPixelIcon(pm, hostLoader);
                        if (d != null) {
                            param.setResult(d);
                            XposedBridge.log("MiCameraIcon: replaced PM.getActivityIcon(Intent)");
                        }
                    }
                } catch (Throwable t) {
                    XposedBridge.log("MiCameraIcon: error in PM intent icon: " + t);
                }
            }
        };

        try {
            XposedHelpers.findAndHookMethod("android.app.ApplicationPackageManager", hostLoader,
                    "getApplicationIcon", String.class, stringHook);
        } catch (Throwable ignored) {
        }
        try {
            XposedHelpers.findAndHookMethod("android.app.ApplicationPackageManager", hostLoader,
                    "getApplicationIcon", ApplicationInfo.class, appInfoHook);
        } catch (Throwable ignored) {
        }
        try {
            XposedHelpers.findAndHookMethod("android.app.ApplicationPackageManager", hostLoader,
                    "getActivityIcon", ComponentName.class, componentHook);
        } catch (Throwable ignored) {
        }
        try {
            XposedHelpers.findAndHookMethod("android.app.ApplicationPackageManager", hostLoader,
                    "getActivityIcon", Intent.class, intentHook);
        } catch (Throwable ignored) {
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
                        } catch (Throwable t) {
                            XposedBridge.log("MiCameraIcon: error in getActivityList: " + t);
                        }
                    }
                });
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: failed hook getActivityList: " + t);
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
