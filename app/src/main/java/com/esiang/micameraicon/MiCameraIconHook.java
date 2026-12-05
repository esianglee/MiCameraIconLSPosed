package com.esiang.micameraicon;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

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
    private static final String[] CACHE_CLASSES = {
            "com.android.launcher3.icons.cache.BaseIconCache",
            "com.android.launcher3.icons.IconCache"
    };

    private static volatile Drawable pixelIcon;
    private static volatile Bitmap pixelBitmap;
    private static volatile ClassLoader cachedModuleLoader;
    private static volatile Resources cachedModuleRes;
    private static volatile String resolvedModuleApkPath;

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (!LAUNCHER.equals(lpparam.packageName)) return;
        XposedBridge.log("MiCameraIcon: hooked " + LAUNCHER);

        for (String clsName : CACHE_CLASSES) {
            hookCacheClassMethods(clsName, lpparam.classLoader);
        }
    }

    private static void hookCacheClassMethods(String clsName, final ClassLoader hostLoader) {
        try {
            Class<?> clazz = XposedHelpers.findClassIfExists(clsName, hostLoader);
            if (clazz == null) {
                XposedBridge.log("MiCameraIcon: class not found " + clsName);
                return;
            }
            Method[] methods = clazz.getDeclaredMethods();
            int hookedCount = 0;
            for (final Method m : methods) {
                if (Modifier.isAbstract(m.getModifiers())) continue;
                Class<?>[] params = m.getParameterTypes();
                boolean hasLai = false;
                for (Class<?> p : params) {
                    if (LauncherActivityInfo.class.isAssignableFrom(p)) {
                        hasLai = true;
                        break;
                    }
                }
                String mName = m.getName().toLowerCase();
                boolean interestingName = mName.contains("icon") || mName.contains("cache") || mName.contains("load");
                if (!hasLai && !interestingName) continue;

                try {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                if (!isTargetCameraCall(param)) return;
                                Object result = param.getResult();
                                if (result == null) return;

                                if (result instanceof Drawable) {
                                    Drawable d = getPixelIcon(hostLoader);
                                    if (d != null) {
                                        param.setResult(d);
                                        XposedBridge.log("MiCameraIcon: replaced Drawable in " + m.getDeclaringClass().getSimpleName() + "." + m.getName());
                                    }
                                } else if (result instanceof Bitmap) {
                                    Bitmap bm = getPixelBitmap(hostLoader);
                                    if (bm != null) {
                                        param.setResult(bm);
                                        XposedBridge.log("MiCameraIcon: replaced Bitmap in " + m.getDeclaringClass().getSimpleName() + "." + m.getName());
                                    }
                                } else {
                                    replaceBitmapFieldIfPresent(result, hostLoader, m);
                                }
                            } catch (Throwable t) {
                                XposedBridge.log("MiCameraIcon: hook err " + m.getName() + ": " + t);
                            }
                        }
                    });
                    hookedCount++;
                } catch (Throwable ignored) {
                }
            }
            XposedBridge.log("MiCameraIcon: hooked " + hookedCount + " methods in " + clazz.getSimpleName());
        } catch (Throwable t) {
            XposedBridge.log("MiCameraIcon: hookCacheClassMethods err " + clsName + ": " + t);
        }
    }

    private static boolean isTargetCameraCall(XC_MethodHook.MethodHookParam param) {
        if (param.args != null) {
            for (Object arg : param.args) {
                if (arg == null) continue;
                if (arg instanceof LauncherActivityInfo) {
                    LauncherActivityInfo lai = (LauncherActivityInfo) arg;
                    if (lai.getApplicationInfo() != null && TARGET.equals(lai.getApplicationInfo().packageName)) {
                        return true;
                    }
                } else if (arg instanceof ComponentName) {
                    if (TARGET.equals(((ComponentName) arg).getPackageName())) {
                        return true;
                    }
                } else if (arg instanceof ApplicationInfo) {
                    if (TARGET.equals(((ApplicationInfo) arg).packageName)) {
                        return true;
                    }
                } else if (arg instanceof CharSequence) {
                    String s = arg.toString();
                    if (TARGET.equals(s) || s.startsWith(TARGET + "/")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static void replaceBitmapFieldIfPresent(Object obj, ClassLoader hostLoader, Method m) {
        Bitmap replacement = getPixelBitmap(hostLoader);
        if (replacement == null) return;
        Class<?> c = obj.getClass();
        while (c != null && c != Object.class) {
            for (Field f : c.getDeclaredFields()) {
                if (Bitmap.class.isAssignableFrom(f.getType())) {
                    try {
                        f.setAccessible(true);
                        Object cur = f.get(obj);
                        if (cur instanceof Bitmap && cur != replacement) {
                            f.set(obj, replacement);
                            XposedBridge.log("MiCameraIcon: replaced field " + f.getName() + " in " + m.getDeclaringClass().getSimpleName() + "." + m.getName());
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            c = c.getSuperclass();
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

    private static String resolveModuleApkPath() {
        if (resolvedModuleApkPath != null) return resolvedModuleApkPath;
        try {
            Application app = getCurrentApplication();
            if (app != null) {
                ApplicationInfo modInfo = app.getPackageManager().getApplicationInfo(MODULE, 0);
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

    private static void ensureModuleResources(ClassLoader hostLoader) {
        if (cachedModuleRes != null && cachedModuleLoader != null) return;
        String apkPath = resolveModuleApkPath();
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

    private static Drawable getPixelIcon(ClassLoader hostLoader) {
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
            Context moduleContext = app != null
                    ? app.createPackageContext(MODULE, Context.CONTEXT_IGNORE_SECURITY)
                    : null;
            ensureModuleResources(hostLoader);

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

    private static Bitmap getPixelBitmap(ClassLoader hostLoader) {
        if (pixelBitmap != null && !pixelBitmap.isRecycled()) {
            return pixelBitmap;
        }
        Drawable d = getPixelIcon(hostLoader);
        if (d == null) return null;
        if (d instanceof BitmapDrawable && ((BitmapDrawable) d).getBitmap() != null) {
            pixelBitmap = ((BitmapDrawable) d).getBitmap();
            return pixelBitmap;
        }
        int w = d.getIntrinsicWidth() > 0 ? d.getIntrinsicWidth() : 192;
        int h = d.getIntrinsicHeight() > 0 ? d.getIntrinsicHeight() : 192;
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bm);
        d.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
        d.draw(canvas);
        pixelBitmap = bm;
        return pixelBitmap;
    }
}
