package com.shuochen.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.FileOutputStream;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 28, qualifiers = "w360dp-h800dp-xhdpi")
public class NewScreensScreenshotTest {
    private void shot(Class<? extends Activity> cls, String path) throws Exception {
        Activity a = Robolectric.buildActivity(cls).setup().get();
        View root = a.getWindow().getDecorView();
        int w = 720, h = 1600;
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, w, h);
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bmp));
        try (FileOutputStream out = new FileOutputStream(path)) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    @Test public void capturePermissionCenter() throws Exception {
        shot(PermissionCenterActivity.class, "/tmp/permission_v523.png");
    }

    @Test public void captureVoiceSample() throws Exception {
        shot(VoiceSampleActivity.class, "/tmp/voice_sample_v523.png");
    }

    @Test public void captureModelMarket() throws Exception {
        shot(ModelMarketActivity.class, "/tmp/model_market_v523.png");
    }

    @Test public void captureSubscription() throws Exception {
        shot(SubscriptionActivity.class, "/tmp/subscription_v524.png");
    }

    @Test public void captureModelMarketImages() throws Exception {
        Activity a = Robolectric.buildActivity(ModelMarketActivity.class).setup().get();
        View root = a.getWindow().getDecorView();
        int w = 720, h = 1600;
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, w, h);
        ScrollView sv = findScroll(root);
        if (sv != null) sv.scrollTo(0, 100000);
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bmp));
        try (FileOutputStream out = new FileOutputStream("/tmp/model_market_v524.png")) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private static ScrollView findScroll(View v) {
        if (v instanceof ScrollView) return (ScrollView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                ScrollView s = findScroll(g.getChildAt(i));
                if (s != null) return s;
            }
        }
        return null;
    }
}
