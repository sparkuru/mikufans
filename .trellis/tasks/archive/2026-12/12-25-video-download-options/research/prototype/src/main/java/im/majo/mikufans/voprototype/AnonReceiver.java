package im.majo.mikufans.voprototype;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Runs the independent, cookie-free anonymous control in the prototype's own UID. */
public final class AnonReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(final Context context, Intent intent) {
        Report.line("side=ANON phase=RUN status=triggered");
        Thread worker = new Thread(() -> ExperimentCore.runAnonymous(context), "vo-proto-anon");
        worker.setDaemon(true);
        worker.start();
    }
}
