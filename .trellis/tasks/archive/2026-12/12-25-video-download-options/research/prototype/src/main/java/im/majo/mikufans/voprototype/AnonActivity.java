package im.majo.mikufans.voprototype;

import android.app.Activity;
import android.os.Bundle;

/** Attempts a separate-UID anonymous control when the framework allows this package to launch. */
public final class AnonActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Report.line("side=ANON phase=RUN status=activity_triggered");
        Thread worker = new Thread(() -> ExperimentCore.runAnonymous(this), "vo-proto-app-anon");
        worker.setDaemon(true);
        worker.start();
        finish();
    }
}
