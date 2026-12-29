package app.valet;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts Valet with the head unit, where the head unit passes the message on. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()))) {
            ValetService.start(context);
        }
    }
}
