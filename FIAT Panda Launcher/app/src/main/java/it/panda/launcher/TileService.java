package it.panda.launcher;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Accessibilità usata solo su richiesta: apre i riquadri rapidi e tocca quello con il nome scelto (riavvio sulle
 * autoradio che non lo permettono alle app). Non ascolta eventi.
 */
public class TileService extends AccessibilityService {
    /** La tendina si apre con un'animazione: si riprova ogni tanto, sfogliando le pagine dei riquadri. */
    private static final long STEP_MS = 400;
    private static final int STEPS = 8;

    private static volatile TileService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());

    /** Il servizio collegato, null se l'utente non l'ha attivato. */
    static TileService get() {
        return instance;
    }

    @Override
    protected void onServiceConnected() {
        instance = this;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }

    /** Apre i riquadri e tocca quello chiamato {@code name}; se non lo trova richiude e avvisa. */
    boolean tap(String name) {
        return search(name, null);
    }

    /** Apre i riquadri, raccoglie tutto il testo che vede senza toccare nulla, richiude e lo consegna. */
    boolean inspect(Consumer<List<String>> onDone) {
        return search(null, onDone);
    }

    private boolean search(String name, Consumer<List<String>> onDone) {
        handler.removeCallbacksAndMessages(null);
        if (!performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)) {
            return false;
        }
        handler.postDelayed(() -> step(name, onDone, new LinkedHashSet<>(), 1), STEP_MS);
        return true;
    }

    private void step(String name, Consumer<List<String>> onDone, Set<String> seen, int count) {
        List<AccessibilityNodeInfo> nodes = shadeNodes();
        for (AccessibilityNodeInfo node : nodes) {
            CharSequence text = node.getText();
            CharSequence description = node.getContentDescription();
            if (name != null && (TileLabel.matches(text, name) || TileLabel.matches(description, name))) {
                click(node);
                return;
            }
            CharSequence shown = text != null && text.length() > 0 ? text : description;
            if (shown != null && shown.length() > 0) {
                String type = String.valueOf(node.getClassName());
                seen.add(shown + " · " + type.substring(type.lastIndexOf('.') + 1)
                        + (node.isClickable() ? " · toccabile" : ""));
            }
        }
        if (count < STEPS) {
            if (count % 2 == 0) {
                nextPage(nodes);
            }
            handler.postDelayed(() -> step(name, onDone, seen, count + 1), STEP_MS);
            return;
        }
        String header = onDone == null ? null : header();
        close();
        if (onDone != null) {
            List<String> report = new ArrayList<>(seen);
            report.add(0, header);
            onDone.accept(report);
        } else {
            Toast.makeText(this, getString(R.string.reboot_tile_missing, name), Toast.LENGTH_LONG).show();
        }
    }

    /** Modello, versione e finestre viste: distingue "tendina non aperta" da "tendina senza testo". */
    private String header() {
        StringBuilder s = new StringBuilder(Build.MODEL + " · Android API " + Build.VERSION.SDK_INT + " · finestre:");
        for (AccessibilityWindowInfo window : getWindows()) {
            AccessibilityNodeInfo root = window.getRoot();
            s.append(' ').append(root == null ? "?" : root.getPackageName());
        }
        return s.toString();
    }

    /** Tutti gli elementi delle finestre che non sono del launcher (che ha i suoi tasti "Riavvia"). */
    private List<AccessibilityNodeInfo> shadeNodes() {
        List<AccessibilityNodeInfo> nodes = new ArrayList<>();
        for (AccessibilityWindowInfo window : getWindows()) {
            AccessibilityNodeInfo root = window.getRoot();
            if (root != null && !getPackageName().contentEquals(String.valueOf(root.getPackageName()))) {
                nodes.add(root);
            }
        }
        for (int i = 0; i < nodes.size(); i++) { // la lista cresce mentre la si scorre
            AccessibilityNodeInfo node = nodes.get(i);
            for (int child = 0; child < node.getChildCount(); child++) {
                AccessibilityNodeInfo next = node.getChild(child);
                if (next != null) {
                    nodes.add(next);
                }
            }
        }
        return nodes;
    }

    private static void nextPage(List<AccessibilityNodeInfo> nodes) {
        for (AccessibilityNodeInfo node : nodes) {
            if (node.isScrollable() && node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                return;
            }
        }
    }

    /** Il testo di solito non è toccabile: si risale al riquadro, altrimenti si tocca lo schermo lì. */
    private void click(AccessibilityNodeInfo node) {
        for (AccessibilityNodeInfo n = node; n != null; n = n.getParent()) {
            if (n.isClickable() && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return;
            }
        }
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        Path path = new Path();
        path.moveTo(bounds.exactCenterX(), bounds.exactCenterY());
        dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 50)).build(), null, null);
    }

    private void close() {
        performGlobalAction(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ? GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE : GLOBAL_ACTION_BACK);
    }
}
