package com.shuochen.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.FileOutputStream;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 28, qualifiers = "w360dp-h800dp-xhdpi")
public class SubscriptionScreenshotTest {
    @Test public void capture() throws Exception {
        Activity a = Robolectric.buildActivity(SubscriptionActivity.class).setup().get();
        View root = a.getWindow().getDecorView();
        int w = 720, h = 2000;
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, w, h);
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bmp));
        try (FileOutputStream out = new FileOutputStream("/tmp/subscription_v524.png")) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    @Test public void captureUpgradePopup() throws Exception {
        Activity a = Robolectric.buildActivity(SubscriptionActivity.class).setup().get();
        View root = a.getWindow().getDecorView();
        clickText(root, "立即升级");
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        Dialog d = ShadowDialog.getLatestDialog();
        if (d == null || !d.isShowing()) throw new AssertionError("upgrade dialog not shown");
        View dv = d.getWindow().getDecorView();
        int w = 720;
        dv.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.AT_MOST));
        int h = Math.max(1, dv.getMeasuredHeight());
        System.out.println("popup measured height=" + h);
        dv.layout(0, 0, w, h);
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        dv.draw(new Canvas(bmp));
        try (FileOutputStream out = new FileOutputStream("/tmp/subscription_popup_v524.png")) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private static boolean clickText(View v, String text) {
        if (v instanceof TextView && text.contentEquals(((TextView) v).getText())) {
            return v.performClick();
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (clickText(g.getChildAt(i), text)) return true;
            }
        }
        return false;
    }
}
