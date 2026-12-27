package it.panda.launcher;

/**
 * Luminosità a due turni con orari fissi: il giorno parte a {@code dayStart}, la notte a {@code nightStart}
 * (minuti dalla mezzanotte). Solo logica pura, senza Android: i comandi veri stanno in {@link BrightnessControl}.
 */
public final class BrightnessSchedule {

    public static final int MINUTES_PER_DAY = 24 * 60;
    /** Sotto questa percentuale lo schermo diventerebbe illeggibile. */
    public static final int MIN_PERCENT = 5;

    private BrightnessSchedule() {
    }

    /** true se all'ora {@code now} è in corso il turno giorno. Il turno notte può attraversare la mezzanotte. */
    public static boolean isDay(int now, int dayStart, int nightStart) {
        if (dayStart == nightStart) {
            return true; // turni indistinguibili: vale sempre il giorno
        }
        return dayStart < nightStart
                ? now >= dayStart && now < nightStart
                : now >= dayStart || now < nightStart;
    }

    public static int percentFor(int now, int dayStart, int nightStart, int dayPercent, int nightPercent) {
        return clamp(isDay(now, dayStart, nightStart) ? dayPercent : nightPercent);
    }

    /** Minuti da {@code now} al prossimo cambio di turno (1..1440). Con turni uguali, un giorno intero. */
    public static int minutesToNextChange(int now, int dayStart, int nightStart) {
        int target = isDay(now, dayStart, nightStart) ? nightStart : dayStart;
        int wait = ((target - now) % MINUTES_PER_DAY + MINUTES_PER_DAY) % MINUTES_PER_DAY;
        return wait == 0 ? MINUTES_PER_DAY : wait;
    }

    public static int clamp(int percent) {
        return Math.max(MIN_PERCENT, Math.min(100, percent));
    }

    /** Percentuale → valore di Settings.System.SCREEN_BRIGHTNESS (1..255). */
    public static int toSystemValue(int percent) {
        return Math.max(1, Math.round(clamp(percent) * 255f / 100f));
    }

    /** 450 → "07:30". */
    public static String format(int minutes) {
        return String.format(java.util.Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60);
    }
}
