package com.huakun.chatgpt.rootterminal;

import android.app.Activity;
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

/** Only a foreground, user-clicked entry. Never reads chat content or intercepts networking. */
public final class ChatGptEntry implements IXposedHookLoadPackage {
    private static final String TARGET = "com.openai.chatgpt";
    private static final String TAG = "huakun.chatgpt.rootterminal.local.entry";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam p) {
        if (!TARGET.equals(p.packageName) || !TARGET.equals(p.processName)) return;
        try {
            XposedHelpers.findAndHookMethod(Activity.class, "onPostResume", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam hook) {
                    try {
                        attach((Activity) hook.thisObject);
                    } catch (Throwable ignored) {
                        // Fail closed on incompatible app layouts.
                    }
                }
            });
        } catch (Throwable ignored) {
            XposedBridge.log("Local Root Terminal: lifecycle hook unavailable");
        }
    }

    private static void attach(Activity activity) {
        if (!TARGET.equals(activity.getPackageName()) || activity.isFinishing()
                || activity.isDestroyed() || !activity.isTaskRoot()) return;
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof FrameLayout)) return;
        FrameLayout parent = (FrameLayout) content;
        if (parent.findViewWithTag(TAG) != null) return;
        Button entry = new Button(activity);
        entry.setTag(TAG);
        entry.setText("Root");
        entry.setContentDescription("打开本地 Root 终端");
        entry.setAllCaps(false);
        entry.setTextSize(12);
        entry.setMinWidth(dp(activity, 56));
        entry.setMinHeight(dp(activity, 48));
        entry.setFilterTouchesWhenObscured(true);
        entry.setElevation(dp(activity, 6));
        entry.setOnClickListener(v -> RootTerminalPanel.open(activity));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.END | Gravity.CENTER_VERTICAL);
        params.setMarginEnd(dp(activity, 8));
        parent.addView(entry, params);
    }

    private static int dp(Activity a, int value) {
        return Math.round(value * a.getResources().getDisplayMetrics().density);
    }
}
