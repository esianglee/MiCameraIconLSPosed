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
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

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
    private static final String[] TARGET_CLASSES = {
            "com.android.launcher3.icons.BaseIconFactory",
            "com.android.launcher3.icons.LauncherIcons",
            "com.android.launcher3.icons.IconProvider",
            "com.android.launcher3.icons.cache.BaseIconCache",
            "com.android.launcher3.icons.IconCache",
            "com.android.launcher3.icons.cache.IconCacheUpdateHandler"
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

        for (String clsName : TARGET_CLASSES) {
            hookTargetClass(clsName, lpparam.classLoader);
        }
    }

    private static void hookTargetClass(String clsName, final ClassLoader hostLoader) {
        try {
            Class<?> clazz = XposedHelpers.findClassIfExists(clsName, hostLoader);
            if (clazz == null) return;
            Method[] methods = clazz.getDeclaredMethods();
            int hookedCount = 0;
            for (final Method m : methods) {
                if (Modifier.isAbstract(m.getModifiers())) continue;
                try {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                if (!isStrictCameraCall(param)) return;

                                Object result = param.getResult();
                                if (result instanceof Drawable) {
                                    Drawable d = getPixelIcon(hostLoader);
                                    if (d != null) {
                                        param.setResult(d);
                                        XposedBridge.log("MiCameraIcon: replaced Drawable in " + m.getName());
                                    }
                                    return;
                                }
                                if (result instanceof Bitmap) {
                                    Bitmap bm = getCenteredPixelBitmap(hostLoader);
                                    if (bm != null) {
                                        param.setResult(bm);
                                        XposedBridge.log("MiCameraIcon: replaced Bitmap in " + m.getName());
                                    }
                                    return;
                                }
                                if (result != null && !isAndroidOrJavaType(result)) {
                                    replaceIconBitmapInResult(result, hostLoader, m.getName(), 0, newSet());
                                }
                            } catch (Throwable t) {
                                XposedBridge.log("MiCameraIcon: err " + m.getName() + ": " + t);
                            }
                        }
                    });
                    hookedCount++;
                } catch (Throwable ignored) {
                }
            }
            if (hookedCount > 0) {
                XposedBridge.log("MiCameraIcon: hooked " + hookedCount + " in " + clazz.getSimpleName());
            }
        } catch (Throwable ignored) {
        }
    }

    private static Set<Object> newSet() {
        return Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
    }

    private static boolean isAndroidOrJavaType(Object obj) {
        String name = obj.getClass().getName();
        return name.startsWith("java.") || name.startsWith("android.content.")
                || name.startsWith("android.os.") || name.startsWith("android.graphics.");
    }

    private static boolean isStrictCameraCall(XC_MethodHook.MethodHookParam param) {
        if (param.args == null || param.args.length == 0) return false;
        Set<Object> visited = newSet();
        for (Object arg : param.args) {
            if (matchesStrictCamera(arg, 0, visited)) return true;
        }
        return false;
    }

    private static boolean matchesStrictCamera(Object obj, int depth, Set<Object> visited) {
        if (obj == null || depth > 4 || visited.contains(obj)) return false;
        visited.add(obj);

        if (obj instanceof LauncherActivityInfo) {
            LauncherActivityInfo lai = (LauncherActivityInfo) obj;
            return lai.getApplicationInfo() != null && TARGET.equals(lai.getApplicationInfo().packageName);
        }
        if (obj instanceof ComponentName) {
            return TARGET.equals(((ComponentName) obj).getPackageName());
        }
        if (obj instanceof ApplicationInfo) {
            return TARGET.equals(((ApplicationInfo) obj).packageName);
        }
        if (obj instanceof CharSequence) {
            String s = obj.toString();
            return TARGET.equals(s) || s.startsWith(TARGET + "/");
        }

        Class<?> c = obj.getClass();
        String cName = c.getName();
        if (cName.startsWith("java.") || cName.startsWith("android.content.")
                || cName.startsWith("android.os.") || cName.startsWith("android.graphics.")) {
            return false;
        }

        while (c != null && c != Object.class) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object val = f.get(obj);
                    if (val != null && matchesStrictCamera(val, depth + 1, visited)) {
                        return true;
                    }
                } catch (Throwable ignored) {
                }
            }
            c = c.getSuperclass();
        }
        return false;
    }

    private static void replaceIconBitmapInResult(Object obj, ClassLoader hostLoader, String methodName, int depth, Set<Object> visited) {
        if (obj == null || depth > 2 || visited.contains(obj)) return;
        visited.add(obj);
        Bitmap replacement = getCenteredPixelBitmap(hostLoader);
        if (replacement == null) return;

        Class<?> c = obj.getClass();
        while (c != null && c != Object.class) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                String fName = f.getName().toLowerCase();
                try {
                    f.setAccessible(true);
                    Object val = f.get(obj);
                    if (val instanceof Bitmap) {
                        if ((fName.equals("icon") || fName.contains("icon")) && val != replacement) {
                            f.set(obj, replacement);
                            XposedBridge.log("MiCameraIcon: replaced icon field '" + f.getName() + "' in " + methodName);
                        }
                    } else if (val != null && !isAndroidOrJavaType(val) && (fName.contains("icon") || fName.contains("info") || fName.contains("entry"))) {
                        replaceIconBitmapInResult(val, hostLoader, methodName, depth + 1, visited);
                    }
                } catch (Throwable ignored) {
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

    private static Bitmap getCenteredPixelBitmap(ClassLoader hostLoader) {
        if (pixelBitmap != null && !pixelBitmap.isRecycled()) {
            return pixelBitmap;
        }
        Drawable d = getPixelIcon(hostLoader);
        if (d == null) return null;

        final int size = 256;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        if (d instanceof BitmapDrawable && ((BitmapDrawable) d).getBitmap() != null) {
            Bitmap src = ((BitmapDrawable) d).getBitmap();
            int sw = src.getWidth();
            int sh = src.getHeight();
            if (sw > 0 && sh > 0) {
                float scale = Math.min((float) size / sw, (float) size / sh);
                int dw = Math.round(sw * scale);
                int dh = Math.round(sh * scale);
                int left = (size - dw) / 2;
                int top = (size - dh) / 2;
                canvas.drawBitmap(src, new Rect(0, 0, sw, sh), new Rect(left, top, left + dw, top + dh), paint);
                pixelBitmap = out;
                return pixelBitmap;
            }
        }

        Drawable copy = d.getConstantState() != null ? d.getConstantState().newDrawable().mutate() : d;
        copy.setBounds(0, 0, size, size);
        copy.draw(canvas);
        pixelBitmap = out;
        return pixelBitmap;
    }
}
