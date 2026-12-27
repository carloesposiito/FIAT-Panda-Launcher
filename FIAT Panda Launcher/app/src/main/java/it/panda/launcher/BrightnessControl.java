package it.panda.launcher;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

import java.util.Calendar;

/**
 * Luminosità automatica a orari fissi: scrive Settings.System.SCREEN_BRIGHTNESS (lo stesso valore dello slider
 * del pannello delle notifiche) e programma un allarme al prossimo cambio di turno. Serve il permesso
 * "Modifica impostazioni di sistema", che l'utente concede una volta. La logica dei turni sta in
 * {@link BrightnessSchedule}.
 */
public final class BrightnessControl {

    static final String ACTION_SWITCH = "it.panda.launcher.BRIGHTNESS_SWITCH";

    private BrightnessControl() {
    }

    public static boolean canWrite(Context c) {
        return Settings.System.canWrite(c);
    }

    /** Imposta la luminosità (in %) in modo manuale. false se manca il permesso o il sistema rifiuta. */
    public static boolean apply(Context c, int percent) {
        if (!canWrite(c)) {
            return false;
        }
        try {
            Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            return Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS,
                    BrightnessSchedule.toSystemValue(percent));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static int nowMinutes() {
        Calendar now = Calendar.getInstance();
        return now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
    }

    /** Dopo un cambio nelle impostazioni o dall'allarme: applica sempre il turno in corso e riprogramma. */
    public static void refresh(Context c) {
        refresh(c, true);
    }

    /**
     * Programma il prossimo cambio; se la funzione è spenta annulla l'allarme. Applica il turno in corso solo se
     * {@code force} o se è cambiato dall'ultima applicazione, così una regolazione a mano resta fino al turno dopo.
     */
    public static void refresh(Context c, boolean force) {
        Context app = c.getApplicationContext();
        if (!Prefs.getBrightnessAuto(app)) {
            alarmManager(app).cancel(pending(app));
            return;
        }
        int day = Prefs.getBrightnessDayStart(app), night = Prefs.getBrightnessNightStart(app);
        int now = nowMinutes();
        String shift = (BrightnessSchedule.isDay(now, day, night) ? "D" : "N")
                + Calendar.getInstance().get(Calendar.DAY_OF_YEAR);
        if (force || !shift.equals(Prefs.getBrightnessShift(app))) {
            if (apply(app, BrightnessSchedule.percentFor(now, day, night,
                    Prefs.getBrightnessDayPercent(app), Prefs.getBrightnessNightPercent(app)))) {
                Prefs.setBrightnessShift(app, shift);
            }
        }
        long wait = BrightnessSchedule.minutesToNextChange(now, day, night) * 60_000L;
        // inesatto ma attivo anche a riposo: un minuto di scarto non conta e non serve il permesso per gli allarmi esatti
        alarmManager(app).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + wait, pending(app));
    }

    private static AlarmManager alarmManager(Context c) {
        return (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
    }

    private static PendingIntent pending(Context c) {
        Intent i = new Intent(c, BrightnessReceiver.class).setAction(ACTION_SWITCH);
        return PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
