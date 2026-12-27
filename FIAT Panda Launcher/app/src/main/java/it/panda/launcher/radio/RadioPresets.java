package it.panda.launcher.radio;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Preset dell'app radio: numero → frequenza, come letti dalla notifica durante la sincronizzazione.
 * Solo logica pura (salvataggio in testo, scelta di quali mostrare, tasti numerici); i comandi stanno in
 * {@link RadioControl}.
 */
public final class RadioPresets {

    /** Le stazioni sono sempre queste: poche, con tasti grandi da premere bene alla guida. */
    public static final int MAX = 3;

    /** Stazioni finte per provare i tasti senza un'app radio. */
    public static final String DEMO = "1=98.5 MHz;2=101.3 MHz;3=88.0 MHz";

    private RadioPresets() {
    }

    /** "1=98.5 MHz;2=101.3 MHz" → {1: "98.5 MHz", 2: "101.3 MHz"}; voci non valide ignorate. */
    public static Map<Integer, String> parse(String raw) {
        Map<Integer, String> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        for (String part : raw.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            try {
                int n = Integer.parseInt(part.substring(0, eq).trim());
                String f = part.substring(eq + 1).trim();
                if (n > 0 && !f.isEmpty()) {
                    out.put(n, f);
                }
            } catch (NumberFormatException ignored) {
                // voce rovinata: si salta
            }
        }
        return out;
    }

    public static String serialize(Map<Integer, String> presets) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, String> e : presets.entrySet()) {
            if (sb.length() > 0) {
                sb.append(';');
            }
            sb.append(e.getKey()).append('=').append(e.getValue().replace(";", "").replace("=", ""));
        }
        return sb.toString();
    }

    /** "2,5,7" → {2, 5, 7}. */
    public static Set<Integer> parseHidden(String csv) {
        Set<Integer> out = new TreeSet<>();
        if (csv == null) {
            return out;
        }
        for (String p : csv.split(",")) {
            try {
                out.add(Integer.parseInt(p.trim()));
            } catch (NumberFormatException ignored) {
                // vuoto o rovinato
            }
        }
        return out;
    }

    public static String serializeHidden(Set<Integer> hidden) {
        StringBuilder sb = new StringBuilder();
        for (int n : new TreeSet<>(hidden)) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(n);
        }
        return sb.toString();
    }

    /** Preset da mostrare: tra i primi {@link #MAX}, non nascosti, con frequenza nota; in ordine di numero. */
    public static List<Integer> visible(Map<Integer, String> presets, Set<Integer> hidden) {
        List<Integer> out = new ArrayList<>();
        for (int n : presets.keySet()) {
            if (n <= MAX && !hidden.contains(n)) {
                out.add(n);
            }
        }
        Collections.sort(out);
        return out;
    }

    /** Tutte le stazioni nascoste: nella Home restano solo i tasti ◀ ▶. */
    public static boolean allHidden(Set<Integer> hidden) {
        for (int n = 1; n <= MAX; n++) {
            if (!hidden.contains(n)) {
                return false;
            }
        }
        return true;
    }

    /** Etichetta corta di una frequenza: "98.5 MHz" → "98.5", "88.5Mhz" → "88.5", "999 kHz" resta com'è. */
    public static String label(String frequency) {
        return frequency.replaceAll("(?i)\\s*mhz", "").trim();
    }

    /** Numero del preset che ha questa frequenza, 0 se nessuno. */
    public static int numberOf(Map<Integer, String> presets, String frequency) {
        if (frequency != null) {
            String want = label(frequency);
            for (Map.Entry<Integer, String> e : presets.entrySet()) {
                if (label(e.getValue()).equals(want)) {
                    return e.getKey();
                }
            }
        }
        return 0;
    }

    /** Codice del tasto numerico per il preset n (1..9, 10 = tasto 0); -1 fuori da questo intervallo. */
    public static int numberKeyCode(int n) {
        if (n >= 1 && n <= 9) {
            return android.view.KeyEvent.KEYCODE_1 + (n - 1);
        }
        return n == 10 ? android.view.KeyEvent.KEYCODE_0 : -1;
    }

    /**
     * Quale azione personalizzata della sessione è il preset n: la prima il cui testo contiene n come numero a sé
     * ("preset 3", "P3", ma non "13"); altrimenti la n-esima dell'elenco. -1 se non c'è.
     */
    public static int pickAction(List<String> labels, int n) {
        Pattern p = Pattern.compile("(?<!\\d)" + n + "(?!\\d)");
        for (int i = 0; i < labels.size(); i++) {
            if (p.matcher(labels.get(i)).find()) {
                return i;
            }
        }
        return n >= 1 && n <= labels.size() ? n - 1 : -1;
    }
}
