package com.shuochen.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

import androidx.test.core.app.ApplicationProvider;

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
public class LoginScreenshotTest {
    @Test
    public void captureLogin() throws Exception {
        android.content.Context c = ApplicationProvider.getApplicationContext();
        com.shuochen.util.LicenseStore.accept(c);
        com.shuochen.util.CloudSync.logout(c);
        Activity a = Robolectric.buildActivity(LoginActivity.class).setup().get();
        View root = a.getWindow().getDecorView();
        int w = 720, h = 1600;
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, w, h);
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bmp));
        try (FileOutputStream out = new FileOutputStream("/tmp/login_v522.png")) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
