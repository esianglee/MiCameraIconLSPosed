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

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        XposedBridge.log("MiCameraIcon: handleLoadPackage -> " + lpparam.packageName);
        if (!LAUNCHER.equals(lpparam.packageName)) return;

        prepareModuleResources(lpparam);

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
                            Drawable d = getPixelIcon();
                            if (d != null) {
                                param.setResult(d);
                                XposedBridge.log("MiCameraIcon: replaced PackageItemInfo.loadIcon for " + TARGET);
                            } else {
                                XposedBridge.log("MiCameraIcon: getPixelIcon() returned null in loadIcon");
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
                            Drawable d = getPixelIcon();
                            if (d != null) {
                                param.setResult(d);
                                XposedBridge.log("MiCameraIcon: replaced LauncherActivityInfo.getIcon for " + TARGET);
                            } else {
                                XposedBridge.log("MiCameraIcon: getPixelIcon() returned null in getIcon");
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

    private static void prepareModuleResources(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            String apkPath = null;
            if (lpparam.appInfo != null && lpparam.appInfo.sourceDir != null) {
                apkPath = lpparam.appInfo.sourceDir;
            }
            if (apkPath == null && lpparam.classLoader != null) {
                // 尝试从 Xposed 注入的 LoadedApk / PathClassLoader 线索中查找模块路径
                Object pathList = XposedHelpers.getObjectField(lpparam.classLoader, "pathList");
                Object[] dexElements = (Object[]) XposedHelpers.getObjectField(pathList, "dexElements");
                if (dexElements != null) {
                    for (Object element : dexElements) {
                        Object dexFile = XposedHelpers.getObjectField(element, "dexFile");
                        if (dexFile != null) {
                            String name = (String) XposedHelpers.callMethod(dexFile, "getName");
                            if (name != null && name.contains(MODULE)) {
                                apkPath = name;
                                break;
                            }
                        }
                    }
                }
            }
            if (apkPath != null) {
                cachedModuleLoader = new PathClassLoader(apkPath, lpparam.classLoader);
                AssetManager assetManager = AssetManager.class.newInstance();
                Method addAssetPath = AssetManager.class.getDeclaredMethod("addAssetPath", String.class);
                addAssetPath.setAccessible(true);
                addAssetPath.invoke(assetManager, apkPath);
                cachedModuleRes = new Resources(assetManager, null, null);
                XposedBridge.log("MiCameraIcon: prepared module resources from " + apkPath);
            }
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: prepareModuleResources note: " + t);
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

    private static Drawable getPixelIcon() {
        if (pixelIcon != null) {
            return pixelIcon.getConstantState() != null
                    ? pixelIcon.getConstantState().newDrawable().mutate()
                    : pixelIcon;
        }
        String resName = Build.VERSION.SDK_INT >= 26 ? "ic_micamera" : "pixelcamera_foreground";
        try {
            Application app = getCurrentApplication();
            if (app != null) {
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
            }

            XposedBridge.log("MiCameraIcon: could not load drawable '" + resName + "'");
            return null;
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: cannot load module icon: " + t);
            return null;
        }
    }
}
