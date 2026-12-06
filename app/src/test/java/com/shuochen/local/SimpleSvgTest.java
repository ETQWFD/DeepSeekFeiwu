package com.shuochen.local;
import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=28, manifest=Config.NONE)
public class SimpleSvgTest {
  @Test public void renderSimple() throws Exception {
    Context c=ApplicationProvider.getApplicationContext();
    LocalImageGenerator.Result r=LocalImageGenerator.renderSimple(c,new LocalImageGenerator.Options(),"梅州夜景海报");
    assertNotNull(r.file); assertTrue(r.file.length()>100);
  }
}
