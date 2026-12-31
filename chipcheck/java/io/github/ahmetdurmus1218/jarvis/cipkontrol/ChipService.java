package io.github.ahmetdurmus1218.jarvis.cipkontrol;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;

/** The same check inside an Android process of its own, for phones that open the chip's library only there. If the driver
 * takes this process down, the app itself stays. */
public final class ChipService extends Service {
    static final String FILE = "file";

    static native void run(String file);

    @Override public IBinder onBind(Intent intent) {
        String file = intent.getStringExtra(FILE);
        new Thread(() -> {
            System.loadLibrary("cip");
            run(file);
        }).start();
        return new Binder();
    }

    @Override public void onDestroy() {
        super.onDestroy();
        android.os.Process.killProcess(android.os.Process.myPid());
    }
}
