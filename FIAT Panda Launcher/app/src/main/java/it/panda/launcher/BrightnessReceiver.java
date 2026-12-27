package it.panda.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Riceve l'allarme di cambio turno e l'avvio del dispositivo: applica la luminosità e riprogramma. */
public class BrightnessReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        BrightnessControl.refresh(context);
    }
}
