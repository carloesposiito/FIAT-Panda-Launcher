package it.panda.launcher.radio;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Sincronizzazione dei preset: salta a ciascun preset da 1 a {@code count}, legge la frequenza dalla notifica
 * dell'app radio e alla fine rimette la stazione di partenza (se è un preset). Gira sul thread principale con
 * brevi attese, senza bloccarlo.
 */
public final class PresetSync {

    public enum Error {
        /** Manca l'accesso alle notifiche, o la radio è spenta (nessuna frequenza da cui partire). */
        NO_FREQUENCY,
        /** Nessun metodo scelto, o il comando non è partito. */
        COMMAND_FAILED
    }

    public interface Callback {
        void onProgress(int done, int total);

        /** error null: finita; {@code presets} contiene solo i preset letti. */
        void onDone(Map<Integer, String> presets, boolean restored, Error error);
    }

    /** Attesa minima dopo il salto, poi si controlla ogni POLL_MS fino a TIMEOUT_MS. */
    private static final long FIRST_MS = 700, POLL_MS = 300, TIMEOUT_MS = 2500;

    private final Context context;
    private final int count;
    private final Callback callback;
    private final RadioWatcher watcher;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<Integer, String> found = new LinkedHashMap<>();
    private boolean running;
    private int index;
    private long waited;
    private String original;
    private String previous;

    public PresetSync(Context context, int count, Callback callback) {
        this.context = context.getApplicationContext();
        this.count = count;
        this.callback = callback;
        this.watcher = new RadioWatcher(this.context, null);
    }

    public boolean isRunning() {
        return running;
    }

    public void start() {
        if (running) {
            return;
        }
        original = watcher.peekFrequency();
        if (original == null) {
            callback.onDone(found, false, Error.NO_FREQUENCY);
            return;
        }
        running = true;
        previous = original;
        index = 0;
        next();
    }

    /** Ferma subito, senza richiamare il callback (es. la Home si chiude). */
    public void cancel() {
        running = false;
        handler.removeCallbacksAndMessages(null);
    }

    private void next() {
        index++;
        callback.onProgress(index - 1, count);
        if (index > count) {
            finish(null);
            return;
        }
        if (!RadioControl.gotoPreset(context, index)) {
            finish(Error.COMMAND_FAILED);
            return;
        }
        waited = FIRST_MS;
        handler.postDelayed(this::poll, FIRST_MS);
    }

    /** Aspetta che la frequenza cambi; se non cambia entro il tempo massimo vale quella che c'è (preset doppio). */
    private void poll() {
        if (!running) {
            return;
        }
        String f = watcher.peekFrequency();
        boolean changed = f != null && !RadioPresets.label(f).equals(RadioPresets.label(previous));
        if (changed || waited >= TIMEOUT_MS) {
            if (f != null) {
                found.put(index, f);
                previous = f;
            }
            next();
            return;
        }
        waited += POLL_MS;
        handler.postDelayed(this::poll, POLL_MS);
    }

    private void finish(Error error) {
        running = false;
        boolean restored = false;
        if (!found.isEmpty()) {
            int back = RadioPresets.numberOf(found, original);
            restored = back > 0 && RadioControl.gotoPreset(context, back);
        }
        callback.onDone(found, restored, error);
    }
}
