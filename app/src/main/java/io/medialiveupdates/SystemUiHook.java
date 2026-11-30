package io.medialiveupdates;

import android.app.Application;
import android.app.Instrumentation;
import android.os.Build;
import android.view.ViewGroup;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class SystemUiHook implements IXposedHookLoadPackage {
    static final String TARGET = "com.android.systemui";
    private static final String PHONE_BAR = TARGET + ".statusbar.phone.PhoneStatusBarView";
    private boolean initialized;

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam pkg) {
        if (!TARGET.equals(pkg.packageName) || !TARGET.equals(pkg.processName)) return;
        try {
            Method entry = declaredVoid(Instrumentation.class, "callApplicationOnCreate", Application.class);
            XposedBridge.hookMethod(entry, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        Application app = (Application) param.args[0];
                        if (initialized || !TARGET.equals(app.getPackageName())) return;
                        initialized = true;
                        install(app, pkg.classLoader);
                    } catch (Throwable ignored) {
                        // Never alter the application callback or its result.
                    }
                }
            });
        } catch (Throwable ignored) {
            // An incompatible hook bridge must leave the original method alone.
        }
    }

    private static void install(Application app, ClassLoader loader) {
        CapsuleRuntime runtime = new CapsuleRuntime(app);
        try {
            if (Build.VERSION.SDK_INT != 37) {
                runtime.unsupported();
                return;
            }
            Class<?> bar = Class.forName(PHONE_BAR, false, loader);
            if (!ViewGroup.class.isAssignableFrom(bar)) throw new NoSuchMethodException();
            Method attach = declaredVoid(bar, "onAttachedToWindow");
            XposedBridge.hookMethod(attach, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (param.hasThrowable()) return;
                        ViewGroup root = (ViewGroup) param.thisObject;
                        root.post(() -> runtime.onBar(root));
                    } catch (Throwable ignored) {
                        // No replacement, fallback value, or change to any SystemUI view here.
                    }
                }
            });
            runtime.start();
        } catch (Throwable ignored) {
            runtime.unsupported();
        }
    }

    private static Method declaredVoid(Class<?> owner, String name, Class<?>... parameters)
            throws NoSuchMethodException {
        Method method = owner.getDeclaredMethod(name, parameters);
        if (method.getReturnType() != void.class || Modifier.isStatic(method.getModifiers())
                || Modifier.isAbstract(method.getModifiers())) throw new NoSuchMethodException(name);
        return method;
    }
}
