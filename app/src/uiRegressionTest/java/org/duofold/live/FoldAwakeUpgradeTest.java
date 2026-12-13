package org.duofold.live;

import static org.junit.Assert.*;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,application=Application.class)
public class FoldAwakeUpgradeTest {
    @Test public void onlyCloudTwoGetsDefaultAndManualOffSticks() {
        Context app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences("standalone",0);
        prefs.edit().clear().putBoolean("keep_awake_opt_in",false).commit();
        Context stable = new ContextWrapper(app) {
            @Override public String getPackageName(){return "org.duofold.live";}
        };
        FoldAwakeDefault.persist(stable);
        assertFalse(FoldAwakeDefault.enabled(stable));
        Context cloud = new ContextWrapper(app) {
            @Override public String getPackageName(){return "org.duofold.live.cloud2.physical.test";}
        };
        FoldAwakeDefault.persist(cloud);
        assertEquals(BuildConfig.DEBUG,FoldAwakeDefault.enabled(cloud));
        FoldAwakeDefault.setEnabled(cloud,false);
        FoldAwakeDefault.persist(cloud);
        assertFalse(FoldAwakeDefault.enabled(cloud));
    }
}
