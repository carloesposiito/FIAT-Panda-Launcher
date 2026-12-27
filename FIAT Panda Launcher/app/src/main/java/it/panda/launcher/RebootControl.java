package it.panda.launcher;

import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;

/**
 * Riavvio dell'autoradio. Ogni firmware lo permette a modo suo, quindi i metodi sono più d'uno: l'utente prova
 * quello che funziona nelle impostazioni e {@link #run} lo usa (anche dal tasto "Riavvia dispositivo").
 * {@link #run} può bloccare (comandi root): va chiamato fuori dal thread principale.
 */
public final class RebootControl {

    public enum Method {
        /** Prima PowerManager, poi "su -c reboot" (comportamento originale). */
        AUTO,
        /** PowerManager.reboot: serve il permesso REBOOT (app di sistema). */
        POWER_MANAGER,
        /** "su -c reboot". */
        ROOT_REBOOT,
        /** "su -c svc power reboot". */
        ROOT_SVC,
        /** "su -c setprop sys.powerctl reboot". */
        ROOT_POWERCTL,
        /** Richiesta di spegnimento di sistema: alcuni firmware la accettano senza root. */
        SHUTDOWN_INTENT,
        /** Tocca il riquadro rapido di riavvio dell'autoradio con il servizio di accessibilità. */
        TILE
    }

    private RebootControl() {
    }

    /** Metodo scelto nelle impostazioni (AUTO se mai scelto o non riconosciuto). */
    public static Method current(Context c) {
        try {
            return Method.valueOf(Prefs.getRebootMethod(c));
        } catch (IllegalArgumentException e) {
            return Method.AUTO;
        }
    }

    public static void setCurrent(Context c, Method method) {
        Prefs.setRebootMethod(c, method.name());
    }

    /** Cosa dire quando {@link #run} restituisce false. */
    public static int failureMessage(Context c) {
        if (current(c) != Method.TILE) {
            return R.string.reboot_failed;
        }
        return TileService.get() == null ? R.string.reboot_tile_off : R.string.reboot_tile_closed;
    }

    /** Riavvia con il metodo scelto. true se il comando è partito (il riavvio vero può arrivare dopo). */
    public static boolean run(Context c) {
        return run(c, current(c));
    }

    public static boolean run(Context c, Method method) {
        switch (method) {
            case POWER_MANAGER:
                return powerManager(c);
            case ROOT_REBOOT:
                return su("reboot");
            case ROOT_SVC:
                return su("svc power reboot");
            case ROOT_POWERCTL:
                return su("setprop sys.powerctl reboot");
            case SHUTDOWN_INTENT:
                return shutdownIntent(c);
            case TILE:
                return tile(c);
            default:
                return powerManager(c) || su("reboot");
        }
    }

    /** true se la tendina si è aperta; un riquadro non trovato lo segnala il servizio. Dal thread principale
     *  o no, il lavoro continua sul principale. */
    private static boolean tile(Context c) {
        TileService service = TileService.get();
        return service != null && service.tap(Prefs.getRebootTile(c));
    }

    private static boolean powerManager(Context c) {
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            if (pm == null) {
                return false;
            }
            pm.reboot(null);
            return true;
        } catch (SecurityException e) {
            return false; // senza permesso REBOOT
        }
    }

    private static boolean su(String command) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", command});
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false; // su assente o interrotto
        }
    }

    private static boolean shutdownIntent(Context c) {
        try {
            Intent i = new Intent("com.android.internal.intent.action.REQUEST_SHUTDOWN")
                    .putExtra("android.intent.extra.KEY_CONFIRM", false)
                    .putExtra("android.intent.extra.REASON", "reboot")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return true;
        } catch (Exception e) {
            return false; // nessuna attività lo gestisce o permesso negato
        }
    }
}
