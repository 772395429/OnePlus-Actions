package com.huakun.localdiagnostics;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * A narrowly scoped, UI-only entry point. This code never reads ChatGPT's conversation views,
 * chat text, tokens, requests, intents, clipboard, logs, or privileged files.
 * It never runs su or creates any network connection.
 */
public final class ChatGptEntry implements IXposedHookLoadPackage {
    private static final String TARGET = "com.openai.chatgpt";
    private static final String TAG = "huakun.droidbridge.local.diagnostics.entry.v1";

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam params) {
        if (!TARGET.equals(params.packageName) || !TARGET.equals(params.processName)) {
            return;
        }
        try {
            // Use a framework lifecycle hook rather than unstable, obfuscated app internals.
            XposedHelpers.findAndHookMethod(Activity.class, "onPostResume", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(final MethodHookParam hook) {
                    try {
                        Activity activity = (Activity) hook.thisObject;
                        attachEntry(activity);
                    } catch (Throwable ignored) {
                        // Fail closed: a UI compatibility issue must not crash the host.
                    }
                }
            });
        } catch (Throwable ignored) {
            XposedBridge.log("Local diagnostics: lifecycle hook unavailable");
        }
    }

    private static void attachEntry(final Activity activity) {
        if (!TARGET.equals(activity.getPackageName()) || activity.isFinishing()
                || activity.isDestroyed() || !activity.isTaskRoot()) {
            return;
        }
        View view = activity.findViewById(android.R.id.content);
        if (!(view instanceof FrameLayout)) {
            return;
        }
        FrameLayout root = (FrameLayout) view;
        // No app-specific UI inspection: only lookup our own tag to avoid duplicate buttons.
        if (root.findViewWithTag(TAG) != null) {
            return;
        }
        Button button = new Button(activity);
        button.setTag(TAG);
        button.setText("诊断");
        button.setContentDescription("打开 DroidBridge 本地诊断");
        button.setAllCaps(false);
        button.setTextSize(12);
        button.setMinWidth(dp(activity, 56));
        button.setMinHeight(dp(activity, 48));
        button.setOnClickListener(v -> openDiagnostics(activity));
        button.setElevation(dp(activity, 6));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.END | Gravity.CENTER_VERTICAL);
        lp.setMarginEnd(dp(activity, 8));
        root.addView(button, lp);
    }

    private static void openDiagnostics(final Activity activity) {
        // Explicit launch only, no input extras and no startActivityForResult callback.
        // Prefer the custom debug root frontend; the modified stable edition works too.
        String[] roots = {"com.droidbridge.root.debug", "com.droidbridge.root"};
        for (String pkg : roots) {
            try {
                Intent open = new Intent();
                open.setComponent(new ComponentName(pkg, "com.droidbridge.root.LocalDiagnosticsActivity"));
                activity.startActivity(open);
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) {
                // Unsupported or uninstalled frontend: try the other exact package.
            }
        }
        new AlertDialog.Builder(activity)
                .setTitle("本地诊断尚未安装")
                .setMessage("请通过 APatch 安装此定制版 DroidBridge Root 模块并重启。原版 DroidBridge 没有此诊断页面。")
                .setPositiveButton("知道了", null)
                .show();
    }

    private static int dp(Activity activity, int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }
}
