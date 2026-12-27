package it.panda.launcher;

import java.util.Locale;

/** Confronto tra il testo di un elemento della tendina e il nome del tile scritto dall'utente. */
final class TileLabel {

    private TileLabel() {
    }

    /** Uguale a meno di maiuscole e spazi; ammette lo stato dopo la virgola ("Riavvia, disattivato"). */
    static boolean matches(CharSequence shown, String wanted) {
        String name = normalize(wanted);
        if (shown == null || name.isEmpty()) {
            return false;
        }
        String text = normalize(shown.toString());
        return text.equals(name) || text.startsWith(name + ",");
    }

    private static String normalize(String s) {
        return s.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
