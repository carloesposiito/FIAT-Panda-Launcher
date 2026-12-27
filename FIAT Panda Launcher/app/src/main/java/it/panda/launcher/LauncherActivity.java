package it.panda.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import it.panda.launcher.apps.AppEntry;
import it.panda.launcher.apps.AppLoader;
import it.panda.launcher.obd.BluetoothPermissions;
import it.panda.launcher.obd.Diagnostics;
import it.panda.launcher.obd.ObdManager;
import it.panda.launcher.obd.ObdSnapshot;
import it.panda.launcher.obd.TripComputer;
import it.panda.launcher.ui.ConsumptionChartView;
import it.panda.launcher.ui.Fonts;
import it.panda.launcher.ui.GaugeView;
import it.panda.launcher.ui.MetricCellView;

/**
 * Schermata Home: app e volume a sinistra; a destra la barra in alto (ora) e le pagine da scorrere
 * con le frecce in basso: auto (foto con i dati OBD ai lati), consumi, avvisi.
 */
public class LauncherActivity extends Activity
        implements ObdManager.Listener {

    private static final int REQUEST_BT = 1;
    /** Da questa frazione del fondo scala i giri sono "fuori giri" (6000 su 7000). */
    private static final Locale IT = Locale.ITALIAN;

    // colonna app
    private AppLoader appLoader;
    private List<AppEntry> allApps;
    private LinearLayout appList;
    private int appListHeight;

    // volume
    private AudioManager audio;

    // pagine
    private static final int HINT_NONE = 0, HINT_UP = 1, HINT_DOWN = 2;
    private static final int PAGE_CAR = 0, PAGE_CAR_DATA = 1;
    private View[] pages;
    private int page;
    private GestureDetector swipe;
    private LinearLayout pageDots;
    private boolean activityResumed;
    private boolean obdEnabled;
    // dati dimostrativi (impostazioni → Schermata)
    private boolean demo;
    private final Handler demoHandler = new Handler(Looper.getMainLooper());
    private long demoStartMs;

    // radio sulla Home, sopra il tachimetro
    private View homeRadioBlock;
    private ImageView homeRadioArt;
    private TextView homeRadioTitle;
    private it.panda.launcher.ui.RadioTunerView homeRadioDial;
    private it.panda.launcher.radio.RadioWatcher radio;
    // stazioni radio (preset) sotto il blocco radio
    private View presetsRow;
    private LinearLayout presetsList;
    private View radioPrevious, radioNext;
    private ImageButton muteButton;
    /** Preset mostrati e frequenza sintonizzata: servono a evidenziare il tasto giusto. */
    private java.util.Map<Integer, String> shownPresets = new java.util.HashMap<>();
    private String currentFrequency;

    // dati ai lati della foto dell'auto

    // ora
    private TextView date;

    // dati OBD
    private ObdManager obd;
    private String obdAddressAtPause;
    private boolean pausedOnce;
    private CarPage[] carPages;
    private int shiftRpm = 6000, redRpm = 6500, minRpm = 1500;

    // avvisi
    private Button alertsRead;
    private int diagReadsSeen;
    private boolean reading;
    private ObdSnapshot lastSnapshot;
    private boolean obdConnected;

    // consumi
    private TripCells tripCells;
    private List<Double> lastSpeedHistory;

    /** Aggiorna la colonna quando si installa o si disinstalla un'app. */
    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            loadApps();
        }
    };

    /** Ogni minuto e al cambio di data: aggiorna giorno e data. */
    private final BroadcastReceiver timeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateDate();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_launcher);
        Fonts.applyTo(findViewById(android.R.id.content));

        setupAppColumn();
        setupVolume();
        setupClock();
        setupData();
        setupTrip();
        setupRadio();
        setupPresets();
        setupPages();

        obd = new ObdManager(this);
        obd.setListener(this);
        if (!BluetoothPermissions.canConnect(this)) {
            requestPermissions(BluetoothPermissions.runtimePermissions(), REQUEST_BT);
        }
        obd.start();
        showTrip(obd.tripSummary());
    }

    // ================================================================ colonna app

    private void setupAppColumn() {
        appList = findViewById(R.id.app_list);
        // quante icone entrano dipende dall'altezza: si ricalcola quando cambia
        findViewById(R.id.app_scroll).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int h = b - t;
            if (h != appListHeight) {
                appListHeight = h;
                appList.post(this::fillAppColumn);
            }
        });

        findViewById(R.id.settings_button).setOnClickListener(
                v -> startActivity(new Intent(this, SettingsActivity.class)));

        findViewById(R.id.reboot_button).setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage(R.string.reboot_confirm)
                .setPositiveButton(R.string.reboot_action, (d, w) -> reboot())
                .setNegativeButton(R.string.cancel, null)
                .show());

        appLoader = new AppLoader(this);
        loadApps();

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        filter.addDataScheme("package");
        register(packageReceiver, filter);
    }

    /** Riavvia il dispositivo con il metodo scelto nelle impostazioni. Se non parte, avvisa. */
    private void reboot() {
        new Thread(() -> {
            if (!RebootControl.run(getApplicationContext())) {
                runOnUiThread(() -> Toast.makeText(this, RebootControl.failureMessage(this), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void loadApps() {
        appLoader.load(apps -> {
            allApps = apps;
            fillAppColumn();
        });
    }

    /** Riempie la colonna con le app scelte, fino a quante ne entrano. */
    private void fillAppColumn() {
        if (allApps == null || appListHeight <= 0) {
            return;
        }
        int cell = getResources().getDimensionPixelSize(R.dimen.app_cell);
        int icon = getResources().getDimensionPixelSize(R.dimen.app_icon);
        int slots = Math.max(1, appListHeight / cell);
        if (slots != Prefs.getAppSlots(this)) {
            Prefs.setAppSlots(this, slots);
        }

        appList.removeAllViews();
        int pad = Math.max(0, (cell - icon) / 2);
        for (AppEntry app : chosenApps(slots)) {
            ImageView v = new ImageView(this);
            v.setImageDrawable(app.icon);
            v.setScaleType(ImageView.ScaleType.FIT_CENTER);
            v.setPadding(pad, pad, pad, pad);
            v.setBackgroundResource(R.drawable.bg_app_item);
            v.setContentDescription(app.label);
            v.setOnClickListener(x -> openApp(app));
            v.setOnLongClickListener(x -> {
                // pressione lunga: informazioni sull'app (disinstalla, permessi...)
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", app.component.getPackageName(), null)));
                return true;
            });
            appList.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cell));
        }
    }

    /**
     * Le app scelte nelle impostazioni (quelle ancora installate), tutte: se non ci stanno si scorrono.
     * Se mai scelte, le prime {@code max} in ordine alfabetico.
     */
    private List<AppEntry> chosenApps(int max) {
        List<ComponentName> favorites = Prefs.getFavorites(this);
        if (favorites == null) {
            return allApps.subList(0, Math.min(max, allApps.size()));
        }
        Map<ComponentName, AppEntry> byComponent = new HashMap<>();
        for (AppEntry a : allApps) {
            byComponent.put(a.component, a);
        }
        List<AppEntry> out = new ArrayList<>();
        for (ComponentName cn : favorites) {
            AppEntry a = byComponent.get(cn);
            if (a != null) {
                out.add(a);
            }
        }
        return out;
    }

    private void openApp(AppEntry app) {
        openComponent(app.component);
    }

    /** Apre l'app scelta nelle impostazioni per la radio; se manca, avvisa dove sceglierla. */
    private void openRadioApp() {
        ComponentName radioApp = Prefs.getRadioApp(this);
        if (radioApp == null) {
            Toast.makeText(this, R.string.radio_app_unset, Toast.LENGTH_SHORT).show();
            return;
        }
        openComponent(radioApp);
    }

    private void openComponent(ComponentName component) {
        Intent i = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            Toast.makeText(this, R.string.app_open_failed, Toast.LENGTH_SHORT).show();
        }
    }

    // ================================================================ volume

    private void setupVolume() {
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        setupRepeat(findViewById(R.id.volume_down), AudioManager.ADJUST_LOWER);
        setupRepeat(findViewById(R.id.volume_up), AudioManager.ADJUST_RAISE);
        muteButton = findViewById(R.id.volume_mute);
        muteButton.setOnClickListener(v -> {
            if (!Mute.toggle(this)) {
                Toast.makeText(this, R.string.mute_failed, Toast.LENGTH_SHORT).show();
            }
            updateMute();
        });
    }

    /** Tocco: un passo. Tenendo premuto: dopo 350 ms un passo ogni 110 ms, che diventa ogni 50 ms dopo 8 passi. */
    @SuppressWarnings("ClickableViewAccessibility")
    private void setupRepeat(View button, int direction) {
        int[] steps = {0};
        Runnable repeat = new Runnable() {
            @Override
            public void run() {
                changeVolume(direction);
                steps[0]++;
                button.postDelayed(this, steps[0] < 8 ? 110 : 50);
            }
        };
        button.setOnClickListener(v -> {
            // il passo è già stato fatto alla pressione (serve per l'accessibilità e le tastiere)
        });
        button.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.setPressed(true);
                    steps[0] = 0; // riparte dai passi lenti
                    changeVolume(direction);
                    v.postDelayed(repeat, 350);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    v.removeCallbacks(repeat);
                    return true;
                default:
                    return true;
            }
        });
    }

    private void changeVolume(int direction) {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0);
        updateMute();
    }

    private void updateMute() {
        boolean show = Prefs.getMuteShow(this);
        findViewById(R.id.mute_group).setVisibility(show ? View.VISIBLE : View.GONE);
        boolean muted = Mute.isMuted(this);
        muteButton.setImageResource(muted ? R.drawable.ic_muted : R.drawable.ic_mute);
        muteButton.setSelected(muted);
    }

    // ================================================================ pagine

    private void setupPages() {
        pages = new View[]{findViewById(R.id.page_car), findViewById(R.id.page_car_gears)};
        pageDots = findViewById(R.id.page_dots);
        float density = getResources().getDisplayMetrics().density;
        for (int i = 0; i < pages.length; i++) {
            View dot = new View(this);
            dot.setBackgroundResource(R.drawable.bg_page_dot);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.round(8 * density), Math.round(8 * density));
            lp.setMargins(Math.round(5 * density), 0, Math.round(5 * density), 0);
            pageDots.addView(dot, lp);
        }
        swipe = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null) {
                    return false;
                }
                float d = getResources().getDisplayMetrics().density;
                float dx = e2.getX() - e1.getX(), dy = e2.getY() - e1.getY();
                boolean horizontal = Math.abs(dx) > 100 * d && Math.abs(dx) > 1.5f * Math.abs(dy);
                boolean fromPages = e1.getX() > getResources().getDimension(R.dimen.app_column);
                if (horizontal && fromPages && Math.abs(vx) > 300 * d) {
                    // dita verso sinistra = pagina successiva
                    int dir = dx < 0 ? 1 : -1;
                    showPage(step(dir), dir);
                    return true;
                }
                return false;
            }
        });

        page = Math.max(0, Math.min(pages.length - 1, Prefs.getPage(this)));
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == page ? View.VISIBLE : View.INVISIBLE);
        }
        applyAvailability();
    }

    /**
     * Con l'OBD spento (e senza dati simulati) l'unica pagina è la radio; altrimenti Home e Dati auto.
     * Le pagine dell'auto tornano com'erano riattivando l'OBD.
     */
    private void showRadioMode(boolean radioOnly) {
        View radioPage = findViewById(R.id.page_radio);
        radioPage.setVisibility(radioOnly ? View.VISIBLE : View.GONE);
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(!radioOnly && i == page ? View.VISIBLE : View.INVISIBLE);
        }
    }

    /** Pagine tra cui scorrere: Home e Dati auto con l'OBD attivo, altrimenti nessuna (c'è solo la radio, anche con i dati simulati). */
    private int pageCount() {
        return obdEnabled ? pages.length : 1; // 1: la radio da sola, niente scorrimento
    }

    /** Pagina successiva (dir = 1) o precedente (dir = -1), girando in tondo. */
    private int step(int dir) {
        return (page + dir + pageCount()) % pageCount();
    }

    /**
     * Applica le impostazioni: pagine disponibili, caselle dati (con l'OBD spento mostrano il trattino),
     * e se la pagina mostrata non è più disponibile si torna all'auto (la pagina salvata resta,
     * così riattivando la funzione si torna lì).
     */
    private void applyAvailability() {
        obdEnabled = Prefs.getObdEnabled(this);
        if (!obdEnabled && !demo) {
            showNoLiveData();
        }

        // la pagina salvata resta, così riattivando l'OBD si torna lì
        showRadioMode(!obdEnabled);
        updatePageDots();

        if (obd != null) { // il consumo dettagliato si accende e spegne dalle impostazioni
            showTrip(obd.tripSummary());
        }

        if (!demo) {
            radio.start();
        } else {
            radio.stop(); // con i dati simulati la radio la mostra demoTick, su una stazione finta
        }
        updatePresets(); // l'impostazione e i preset possono essere cambiati
    }

    /** Cambia pagina con una breve animazione; dir = 1 avanti (entra da destra), -1 indietro. */
    private void showPage(int next, int dir) {
        if (next == page || !obdEnabled) { // con l'OBD spento c'è solo la pagina radio
            return;
        }
        View out = pages[page];
        View in = pages[next];
        float shift = getResources().getDisplayMetrics().density * 48 * dir;
        out.animate().cancel();
        in.animate().cancel();
        out.animate().alpha(0f).translationX(-shift).setDuration(160).withEndAction(() -> {
            out.setVisibility(View.INVISIBLE);
            out.setAlpha(1f);
            out.setTranslationX(0);
        }).start();
        in.setAlpha(0f);
        in.setTranslationX(shift);
        in.setVisibility(View.VISIBLE);
        in.animate().alpha(1f).translationX(0).setDuration(200).start();

        page = next;
        Prefs.setPage(this, page); // all'avvio si riapre l'ultima pagina vista
        updatePageDots();
    }

    private void updatePageDots() {
        pageDots.setVisibility(pageCount() > 1 ? View.VISIBLE : View.GONE); // una sola pagina: niente puntini
        for (int i = 0; i < pageDots.getChildCount(); i++) {
            pageDots.getChildAt(i).setSelected(i == page);
        }
    }

    // ================================================================ radio

    private void setupRadio() {
        homeRadioBlock = findViewById(R.id.home_radio_block);
        homeRadioArt = findViewById(R.id.home_radio_art);
        homeRadioTitle = findViewById(R.id.home_radio_title);
        radio = new it.panda.launcher.radio.RadioWatcher(this, this::showRadio);
        homeRadioBlock.setOnClickListener(v -> openRadioApp());
        homeRadioDial = findViewById(R.id.home_radio_dial);
        homeRadioDial.setOnClickListener(v -> openRadioApp()); // solo la frequenza apre l'app radio
    }

    /** Stazione successiva (+1) o precedente (-1), dai tasti ◀ ▶. */
    private void stepRadio(int direction) {
        if (it.panda.launcher.radio.RadioControl.current(this) == it.panda.launcher.radio.RadioControl.Method.NONE) {
            return;
        }
        boolean sent = it.panda.launcher.radio.RadioControl.send(this, direction > 0
                ? it.panda.launcher.radio.RadioControl.Command.NEXT
                : it.panda.launcher.radio.RadioControl.Command.PREVIOUS);
        if (!sent) {
            Toast.makeText(this, R.string.radio_control_failed, Toast.LENGTH_SHORT).show();
        }
    }

    /** Tasti dei preset e tasti ◀ ▶. */
    private void setupPresets() {
        presetsRow = findViewById(R.id.home_presets_row);
        presetsList = findViewById(R.id.home_presets);
        radioPrevious = findViewById(R.id.home_radio_previous);
        radioNext = findViewById(R.id.home_radio_next);
        radioPrevious.setOnClickListener(v -> stepRadio(-1));
        radioNext.setOnClickListener(v -> stepRadio(1));
        updatePresets();
    }

    /** Mostra o nasconde la riga e ricrea i tasti dai preset salvati. */
    private void updatePresets() {
        boolean fake = Prefs.getPresetFake(this);
        java.util.Set<Integer> hidden = it.panda.launcher.radio.RadioPresets.parseHidden(Prefs.getPresetsHidden(this));
        boolean show = !it.panda.launcher.radio.RadioPresets.allHidden(hidden);
        boolean arrows = it.panda.launcher.radio.RadioControl.current(this)
                != it.panda.launcher.radio.RadioControl.Method.NONE;
        presetsRow.setVisibility(show || arrows ? View.VISIBLE : View.GONE);
        radioPrevious.setVisibility(arrows ? View.VISIBLE : View.GONE);
        radioNext.setVisibility(arrows ? View.VISIBLE : View.GONE);
        presetsList.setVisibility(show ? View.VISIBLE : View.GONE); // senza stazioni i tasti ◀ ▶ vanno al centro
        presetsList.removeAllViews();
        shownPresets = new java.util.LinkedHashMap<>();
        if (!show) {
            return;
        }
        java.util.Map<Integer, String> presets = it.panda.launcher.radio.RadioPresets.parse(
                fake ? it.panda.launcher.radio.RadioPresets.DEMO : Prefs.getPresets(this));
        List<Integer> visible = it.panda.launcher.radio.RadioPresets.visible(presets, hidden);
        float d = getResources().getDisplayMetrics().density;
        // le stazioni mostrate riempiono sempre tutto lo spazio, così la distanza dai tasti ◀ ▶ non cambia
        presetsList.setWeightSum(Math.max(1, visible.size())); // 1 anche per la sola scritta di aiuto
        if (visible.isEmpty()) {
            presetsList.addView(presetText(getString(R.string.preset_sync_hint), 16, R.color.muted),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, presetsList.getWeightSum()));
            return;
        }
        for (int n : visible) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            lp.setMargins((int) (7 * d), 0, (int) (7 * d), 0);
            // frequenza grande sopra, nome sotto
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.VERTICAL);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setPadding((int) (6 * d), 0, (int) (6 * d), 0);
            chip.addView(presetText(it.panda.launcher.radio.RadioPresets.label(presets.get(n)), 42, R.color.text));
            String name = Prefs.getPresetName(this, presets.get(n));
            chip.addView(presetText(name.isEmpty() ? "-" : name, 22, R.color.accent));
            chip.setBackgroundResource(R.drawable.bg_chip);
            chip.setOnClickListener(v -> gotoPreset(n));
            chip.setTag(n);
            presetsList.addView(chip, lp);
        }
        shownPresets = presets;
        markSelectedPreset();
    }

    private TextView presetText(String text, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(getColor(color));
        t.setTypeface(Fonts.bold(this));
        t.setGravity(android.view.Gravity.CENTER);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false); // testi grandi: niente vuoto sopra e sotto
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }

    /** Bordo rosso sul tasto la cui frequenza è quella sintonizzata ora. */
    private void markSelectedPreset() {
        int selected = it.panda.launcher.radio.RadioPresets.numberOf(shownPresets, currentFrequency);
        for (int i = 0; i < presetsList.getChildCount(); i++) {
            View c = presetsList.getChildAt(i);
            if (c.getTag() instanceof Integer) {
                c.setBackgroundResource((Integer) c.getTag() == selected ? R.drawable.bg_chip_selected : R.drawable.bg_chip);
            }
        }
    }

    private void gotoPreset(int n) {
        if (it.panda.launcher.radio.RadioControl.currentPreset(this)
                == it.panda.launcher.radio.RadioControl.PresetMethod.NONE) {
            Toast.makeText(this, R.string.preset_unset, Toast.LENGTH_SHORT).show();
        } else if (!it.panda.launcher.radio.RadioControl.gotoPreset(this, n)) {
            Toast.makeText(this, R.string.preset_goto_failed, Toast.LENGTH_SHORT).show();
        }
    }

    /** Sezione radio: frequenza dalla notifica dell'app radio, oppure il segnaposto se non c'è nulla da mostrare. */
    private void showRadio(it.panda.launcher.radio.RadioWatcher.Info info, boolean hasAccess) {
        String frequency = info == null ? null : it.panda.launcher.radio.RadioWatcher.frequencyOf(info);
        // senza frequenza (radio spenta o accesso alle notifiche mancante, che si legge nelle impostazioni) resta "Radio"
        homeRadioArt.setAlpha(frequency == null ? 0.35f : 0.6f);
        String shown = frequency != null ? frequency : getString(R.string.radio_idle);
        homeRadioTitle.setText(shown);
        homeRadioDial.setFrequency(frequency);
        currentFrequency = frequency;
        markSelectedPreset();
    }

    // ================================================================ ora e data

    private void setupClock() {
        date = findViewById(R.id.date);
        date.setTypeface(Fonts.bold(this));
        clock = findViewById(R.id.clock);
        clock.setTypeface(Fonts.bold(this));
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.addAction(Intent.ACTION_DATE_CHANGED);
        register(timeReceiver, f);
        updateDate();
    }

    private TextView clock;

    private void updateDate() {
        // ora con i due punti in rosso racing
        String time = new SimpleDateFormat("HH:mm", IT).format(new Date());
        android.text.SpannableString spannable = new android.text.SpannableString(time);
        int colon = time.indexOf(':');
        if (colon >= 0) {
            spannable.setSpan(new android.text.style.ForegroundColorSpan(getColor(R.color.racing)), colon, colon + 1,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        clock.setText(spannable);
        String text = new SimpleDateFormat("EEEE d MMMM", IT).format(new Date());
        date.setText(text.isEmpty() ? text : text.substring(0, 1).toUpperCase(IT) + text.substring(1));
    }

    // ================================================================ dati motore

    private void setupData() {
        carPages = new CarPage[]{
                new CarPage(findViewById(R.id.page_car)),
                new CarPage(findViewById(R.id.page_car_gears))};

        // le linee dalle caselle della seconda pagina ai punti della carrozzeria (frazioni della foto)
        View dataPage = findViewById(R.id.page_car_gears);
        it.panda.launcher.ui.CarLinesView lines = dataPage.findViewById(R.id.car_lines);
        lines.setImage(dataPage.findViewById(R.id.car_image_data));
        lines.link(dataPage.findViewById(R.id.cell_coolant), 0.22f, 0.42f);
        lines.link(dataPage.findViewById(R.id.cell_battery), 0.36f, 0.36f);
        lines.link(dataPage.findViewById(R.id.cell_intake), 0.48f, 0.34f);
        lines.link(dataPage.findViewById(R.id.cell_load), 0.60f, 0.30f);
        lines.link(dataPage.findViewById(R.id.cell_throttle), 0.30f, 0.80f);
        lines.link(dataPage.findViewById(R.id.cell_fuel), 0.72f, 0.62f);
        lines.link(dataPage.findViewById(R.id.cell_fuel_left), 0.82f, 0.66f);
        lines.link(dataPage.findViewById(R.id.cell_range), 0.90f, 0.70f);

        alertsRead = findViewById(R.id.alerts_read);
        alertsRead.setOnClickListener(v -> {
            reading = true;
            alertsRead.setEnabled(false);
            alertsRead.setText(R.string.alerts_reading);
            if (demo) { // senza auto: dopo un attimo compaiono avvisi finti
                demoHandler.postDelayed(() -> {
                    demoFaults = true;
                    reading = false;
                    updateAlerts();
                }, 1200);
            } else {
                obd.requestDiagnostics();
            }
        });
        updateAlerts();
    }

    @Override
    public void onObdState(ObdManager.State state, String detail) {
        if (demo) {
            return;
        }
        // lo stato si legge nelle impostazioni (sezione OBD)
        obdConnected = state == ObdManager.State.CONNECTED;
        if (!obdConnected) {
            showNoLiveData();
            lastSnapshot = null;
            diagReadsSeen = 0;
            reading = false;
        }
        updateAlerts();
    }

    @Override
    public void onObdData(ObdSnapshot s) {
        if (!demo) {
            showSnapshot(s);
        }
    }

    private void showSnapshot(ObdSnapshot s) {
        for (CarPage p : carPages) {
            p.show(s);
        }
        lastSpeedHistory = s.speedHistory;
        showTrip(s.trip);

        lastSnapshot = s;
        if (s.diagReads != diagReadsSeen) { // lettura di spia e codici completata
            diagReadsSeen = s.diagReads;
            reading = false;
        }
        updateAlerts();
    }

    /**
     * Una pagina con i dati dell'auto. La Home (page_home) mostra i giri in cifre con una barra che si riempie
     * fino ai giri di cambio marcia e un indicatore di marcia (freccia su oltre quei giri, giù sotto i giri minimi in marcia, trattini neutri altrimenti); la seconda pagina
     * (page_car) lo schema delle marce con la freccia.
     * I campi dell'altra variante sono null.
     */
    private final class CarPage {
        final boolean rpmMode;
        final GaugeView speedGauge;
        final MetricCellView coolant, battery, fuel;
        final MetricCellView intake, load, throttle, fuelLeft, range;
        final MetricCellView rpmCell;
        final ImageView rpmArrow;
        final it.panda.launcher.ui.ShiftLightsView rpmBar;
        private android.animation.ObjectAnimator blink;
        private int shownHint = -1;

        CarPage(View root) {
            speedGauge = root.findViewById(R.id.speed_gauge); // solo nella Home
            if (speedGauge != null) {
                speedGauge.setUnit(getString(R.string.unit_kmh));
            }
            rpmCell = root.findViewById(R.id.cell_rpm);
            rpmArrow = root.findViewById(R.id.rpm_shift_arrow);
            rpmBar = root.findViewById(R.id.rpm_bar);
            rpmMode = rpmCell != null;
            if (rpmMode) {
                rpmArrow.setColorFilter(getColor(R.color.muted));
            }
            coolant = root.findViewById(R.id.cell_coolant);
            battery = root.findViewById(R.id.cell_battery);
            fuel = root.findViewById(R.id.cell_fuel);
            intake = root.findViewById(R.id.cell_intake);
            load = root.findViewById(R.id.cell_load);
            throttle = root.findViewById(R.id.cell_throttle);
            fuelLeft = root.findViewById(R.id.cell_fuel_left);
            range = root.findViewById(R.id.cell_range);
            clear();
        }

        void show(ObdSnapshot s) {
            if (rpmMode) {
                speedGauge.setValue(s.speedKmh);
                rpmCell.setValue(s.rpm != null ? oneDecimal(s.rpm / 1000.0) : dash()); // migliaia di giri, come sui contagiri veri
                rpmBar.setFraction(s.rpm == null ? 0f : (float) (s.rpm / Math.max(1, shiftRpm)));
                // scalare solo in marcia: al minimo da fermi i giri sono bassi per natura
                boolean moving = s.speedKmh != null && s.speedKmh >= 10;
                setHint(s.rpm == null ? HINT_NONE
                        : s.rpm >= shiftRpm ? HINT_UP
                        : moving && s.rpm > 400 && s.rpm < minRpm ? HINT_DOWN : HINT_NONE);
            }

            // dati auto: icona colorata e riempita in base al valore
            if (coolant == null) {
                // la Home mostra solo il serbatoio
            } else if (s.coolantC != null) {
                coolant.setValue(String.valueOf(Math.round(s.coolantC)));
                coolant.setStatus(getColor(s.coolantC < 70 ? R.color.cold : s.coolantC >= 103 ? R.color.crit : R.color.ok),
                        level(s.coolantC, 40, 120));
            } else {
                coolant.clear();
            }
            if (battery == null) {
                // idem
            } else if (s.batteryV != null) {
                battery.setValue(oneDecimal(s.batteryV));
                boolean running = s.rpm != null && s.rpm > 500;
                // >= 13,2 V alternatore in carica (fulmine); a motore spento 12,7 V = carica piena, 11,8 V = scarica
                boolean charging = s.batteryV >= 13.2;
                int color = charging ? R.color.ok
                        : running ? R.color.crit
                        : s.batteryV >= 12.2 ? R.color.muted : R.color.crit;
                battery.setStatus(getColor(color), charging ? 1f : level(s.batteryV, 11.8, 12.7), charging);
            } else {
                battery.clear();
            }
            if (s.fuelLevelPct != null) {
                fuel.setValue(String.valueOf(Math.round(s.fuelLevelPct)));
                fuel.setStatus(getColor(s.fuelLevelPct < 10 ? R.color.crit : s.fuelLevelPct < 20 ? R.color.accent : R.color.ok),
                        (float) (s.fuelLevelPct / 100.0));
            } else {
                fuel.clear();
            }
            if (intake != null) { // dati misurati e stime della seconda pagina
                setPlain(intake, s.intakeC);
                setPlain(load, s.loadPct);
                setPlain(throttle, s.throttlePct);
                Double left = s.fuelLevelPct != null ? s.fuelLevelPct / 100.0 * Prefs.getTankLiters(LauncherActivity.this) : null;
                if (left != null) {
                    fuelLeft.setValue(oneDecimal(left));
                    fuelLeft.setStatus(getColor(s.fuelLevelPct < 10 ? R.color.crit : s.fuelLevelPct < 20 ? R.color.accent : R.color.ok),
                            (float) (s.fuelLevelPct / 100.0));
                } else {
                    fuelLeft.clear();
                }
                // autonomia: carburante residuo diviso il consumo medio del trip (serve qualche km percorso)
                Double avg = s.trip != null ? s.trip.averageL100() : null;
                if (left != null && avg != null && avg > 0) {
                    range.setValue(String.valueOf(Math.round(left / avg * 100.0)));
                    range.setStatus(getColor(R.color.text), 1f);
                } else {
                    range.clear();
                }
            }
        }

        private void setPlain(MetricCellView cell, Double v) {
            if (v != null) {
                cell.setValue(String.valueOf(Math.round(v)));
                cell.setStatus(getColor(R.color.text), 1f); // icona chiara: il dato c'è
            } else {
                cell.clear();
            }
        }

        /**
         * Indicatore di marcia a sinistra dei giri: freccia su (cambia) o giù (scala) che pulsa in grigio chiaro,
         * oppure trattini neutri fermi quando non c'è nessun consiglio.
         */
        void setHint(int hint) {
            if (hint == shownHint) {
                return;
            }
            shownHint = hint;
            if (blink != null) {
                blink.cancel();
                blink = null;
            }
            if (hint == HINT_NONE) {
                rpmArrow.setImageResource(R.drawable.ic_shift_neutral);
                rpmArrow.setRotation(0f);
                rpmArrow.setColorFilter(getColor(R.color.muted));
                rpmArrow.setAlpha(0.5f);
                return;
            }
            rpmArrow.setImageResource(R.drawable.ic_shift_up);
            rpmArrow.setRotation(hint == HINT_DOWN ? 180f : 0f);
            rpmArrow.setColorFilter(0xFFD3D9E2);
            rpmArrow.setAlpha(0.3f);
            blink = android.animation.ObjectAnimator.ofFloat(rpmArrow, View.ALPHA, 0.3f, 1f);
            blink.setDuration(550);
            blink.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            blink.setRepeatMode(android.animation.ValueAnimator.REVERSE);
            blink.start();
        }
        /** Senza dati: trattini e barra spenta. */
        void clear() {
            if (rpmMode) {
                speedGauge.setValue(null);
                rpmCell.clear();
                rpmBar.setFraction(0f);
                setHint(HINT_NONE);
            }
            if (coolant != null) {
                coolant.clear();
                battery.clear();
                intake.clear();
                load.clear();
                throttle.clear();
                fuelLeft.clear();
                range.clear();
            }
            fuel.clear();
        }
    }

    // ================================================================ dati dimostrativi

    private final Runnable demoTick = new Runnable() {
        @Override
        public void run() {
            double t = (SystemClock.elapsedRealtime() - demoStartMs) / 1000.0;
            showSnapshot(demoSnapshot(t, demoFaults));
            showRadio(new it.panda.launcher.radio.RadioWatcher.Info("FM " + DEMO_FREQUENCY, "Radio Demo"), true);
            demoHandler.postDelayed(this, 500);
        }
    };

    /** Frequenza mostrata dalla radio con i dati simulati. */
    private static final String DEMO_FREQUENCY = "98.5 MHz"; // la prima di RadioPresets.DEMO, così si vede il tasto selezionato

    /** Dopo "Leggi allarmi" in demo compaiono spia e codici finti. */
    private boolean demoFaults;

    private void startDemo() {
        demo = true;
        demoFaults = false;
        obdConnected = true;
        diagReadsSeen = 1;
        demoStartMs = SystemClock.elapsedRealtime();
        demoHandler.removeCallbacks(demoTick);
        demoHandler.post(demoTick);
    }

    private void stopDemo() {
        demo = false;
        demoFaults = false;
        demoHandler.removeCallbacks(demoTick);
        obdConnected = false;
        diagReadsSeen = 0;
        lastSnapshot = null;
        showNoLiveData();
        updateAlerts();
    }

    /** Valori che variano piano, anche a tre cifre, per vedere come stanno nelle caselle. */
    private static ObdSnapshot demoSnapshot(double t, boolean faults) {
        ObdSnapshot s = new ObdSnapshot();
        double wave = 0.5 + 0.5 * Math.sin(t / 6);
        s.speedKmh = 150 * wave;
        s.rpm = 800 + 5400 * wave;
        s.coolantC = 95 + 10 * Math.sin(t / 9);
        s.batteryV = 14.0 + 0.4 * Math.sin(t / 5);
        s.fuelLevelPct = 100 - (t % 100);
        s.loadPct = 20 + 60 * wave;
        s.throttlePct = 10 + 50 * wave;
        s.intakeC = 30 + 8 * wave;
        s.milOn = faults;
        s.diagReads = 1;
        s.dtcStored = new ArrayList<>();
        s.dtcPending = new ArrayList<>();
        if (faults) {
            s.dtcStored.add("P0301");
            s.dtcStored.add("P0420");
            s.dtcPending.add("P0171");
        }
        // trip finto: cresce col tempo, così le sei caselle e il grafico hanno qualcosa da mostrare
        double km = t * 0.03;
        s.trip = new TripComputer.Summary(km * 0.065, km, t * 2, t * 1.8, 150);
        s.speedHistory = new ArrayList<>();
        for (int i = 0; i < 180; i++) {
            // andamento lento e credibile: tratti veloci, rallentamenti e qualche sosta
            double tt = t - (180 - i) * 10;
            double w = 0.5 + 0.5 * Math.sin(tt / 70) * Math.cos(tt / 230);
            s.speedHistory.add(Math.max(0, 130 * w - 15));
        }
        return s;
    }

    /** Valore riportato tra 0 e 1 per riempire le icone. */
    private static float level(double v, double min, double max) {
        return (float) Math.max(0, Math.min(1, (v - min) / (max - min)));
    }

    /** OBD scollegato: via i dati in tempo reale (il trip resta). */
    private void showNoLiveData() {
        for (CarPage p : carPages) {
            p.clear();
        }
    }

    /** Fondo scala del tachimetro e soglie dei giri, come scelti nelle impostazioni. */
    private void applyGaugeScales() {
        int maxSpeed = Prefs.getMaxSpeed(this);
        for (CarPage p : carPages) {
            if (p.rpmMode) {
                p.speedGauge.configure(maxSpeed, 0, maxSpeed > 210 ? 40 : 20);
            }
        }
        shiftRpm = Prefs.getShiftRpm(this);
        redRpm = Prefs.getRedRpm(this);
        minRpm = Prefs.getMinRpm(this);
    }

    // ================================================================ avvisi

    /** Aggiorna il tasto "Leggi allarmi" e la lista degli errori della seconda pagina. */
    private void updateAlerts() {
        alertsRead.setEnabled(obdConnected && !reading);
        alertsRead.setText(reading ? R.string.alerts_reading : R.string.alerts_read);
        fillAlertsPage(Diagnostics.evaluate(lastSnapshot));
    }

    /** Firma degli avvisi mostrati: la lista si ricostruisce solo quando cambia. */
    private String alertsShown;

    /** Lista degli errori: una riga per avviso (spia motore, codici, avvisi dai valori). */
    private void fillAlertsPage(List<Diagnostics.Alert> alerts) {
        StringBuilder sig = new StringBuilder(obdConnected ? "on" : "off").append(diagReadsSeen > 0 ? "R" : "U");
        for (Diagnostics.Alert a : alerts) {
            sig.append('|').append(a.severity).append(a.code).append(a.title).append(a.detail);
        }
        if (sig.toString().equals(alertsShown)) {
            return;
        }
        alertsShown = sig.toString();

        LinearLayout list = findViewById(R.id.alerts_list);
        list.removeAllViews(); // nessun avviso (o OBD scollegato): lista vuota e nient'altro

        float d = getResources().getDisplayMetrics().density;
        for (Diagnostics.Alert a : alerts) {
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setPadding(0, Math.round(10 * d), 0, Math.round(10 * d));

            View bar = new View(this);
            bar.setBackgroundColor(getColor(a.severity == Diagnostics.Severity.RED ? R.color.crit : R.color.accent));
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(Math.round(4 * d), LinearLayout.LayoutParams.MATCH_PARENT);
            barLp.setMarginEnd(Math.round(14 * d));
            item.addView(bar, barLp);

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            String title = a.code != null ? a.code + "  ·  " + a.title : a.title;
            texts.addView(alertText(title, R.color.text, 18, true));
            texts.addView(alertText(a.detail, R.color.muted, 15, false));
            item.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            list.addView(item);
            View line = new View(this);
            line.setBackgroundColor(getColor(R.color.line));
            list.addView(line, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1));
        }
    }

    private TextView alertText(String text, int color, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(getColor(color));
        t.setTextSize(sp);
        t.setLineSpacing(0, 1.15f);
        if (bold) {
            t.setTypeface(Fonts.bold(this));
        } else {
            t.setTypeface(Fonts.regular(this));
        }
        t.setPadding(0, Math.round(2 * getResources().getDisplayMetrics().density), 0, 0);
        return t;
    }

    // ================================================================ consumi e trip

    private void setupTrip() {
        // i dati dell'intervallo stanno nella terza colonna della Home
        tripCells = new TripCells(findViewById(R.id.page_car));

        // azzeramento solo con conferma: in auto un tocco per sbaglio è facile
        findViewById(R.id.trip_reset_small).setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage(R.string.trip_reset_confirm)
                .setPositiveButton(R.string.reset, (d, w) -> {
                    obd.resetTrip();
                    lastSpeedHistory = obd.speedHistory();
                    showTrip(obd.tripSummary());
                })
                .setNegativeButton(R.string.cancel, null)
                .show());
    }

    private void showTrip(TripComputer.Summary s) {
        if (s == null) {
            return;
        }
        TripCells t = tripCells;
        long minutes = Math.round(s.seconds / 60.0);
        Double speed = s.averageSpeedKmh();
        double tank = Math.max(1, Prefs.getTankLiters(this));
        t.distance.setValue(s.distanceKm < 100 ? oneDecimal(s.distanceKm) : String.valueOf(Math.round(s.distanceKm)));
        if (minutes < 60) {
            t.time.setValue(String.valueOf(minutes));
            t.time.setUnit("min");
        } else {
            t.time.setValue(String.format(IT, "%d:%02d", minutes / 60, minutes % 60));
            t.time.setUnit("h");
        }
        t.fuelUsed.setValue(String.format(IT, "%.2f", s.fuelLiters));
        t.fuelPct.setValue(oneDecimal(s.fuelLiters / tank * 100.0));
        // con "Consumo dettagliato": velocità media e costo
        t.detailBlock.setVisibility(Prefs.getDetailedConsumption(this) ? View.VISIBLE : View.GONE);
        t.avgSpeed.setValue(speed != null ? String.valueOf(Math.round(speed)) : dash());
        t.cost.setValue(String.format(IT, "%.2f", s.fuelLiters * Prefs.getFuelPriceCents(this) / 100.0));
        t.chart.setData(lastSpeedHistory, speed);
    }

    /** Le caselle dell'intervallo (terza colonna della Home): distanza, tempo, carburante consumato, riga extra e grafico. */
    private static final class TripCells {
        final MetricCellView distance, time, avgSpeed, fuelUsed, fuelPct, cost;
        final View detailBlock;
        final ConsumptionChartView chart;

        TripCells(View root) {
            distance = root.findViewById(R.id.cell_distance);
            time = root.findViewById(R.id.cell_time);
            avgSpeed = root.findViewById(R.id.cell_avg_speed);
            fuelUsed = root.findViewById(R.id.cell_fuel_used);
            fuelPct = root.findViewById(R.id.cell_fuel_pct);
            cost = root.findViewById(R.id.cell_cost);
            detailBlock = root.findViewById(R.id.home_detail_block);
            chart = root.findViewById(R.id.consumption_chart);
            chart.setScale(50, 100, "media %.0f"); // il grafico mostra la velocità
        }
    }
    // ================================================================ utilità

    private String dash() {
        return getString(R.string.no_value);
    }

    private static String oneDecimal(double v) {
        return String.format(IT, "%.1f", v);
    }

    private void register(BroadcastReceiver receiver, IntentFilter filter) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }
    }

    // ================================================================ ciclo di vita

    @Override
    protected void onResume() {
        super.onResume();
        Immersive.apply(this);
        activityResumed = true;
        obd.setVisible(true);
        applyGaugeScales();
        BrightnessControl.refresh(this, false); // recupera un cambio di turno perso mentre l'autoradio era spenta
        boolean wantDemo = Prefs.getDemo(this);
        if (wantDemo) { // onPause ferma il timer: si riparte a ogni ritorno nella Home
            startDemo();
        } else if (demo) {
            stopDemo();
        }
        updateDate();
        updateMute();
        fillAppColumn(); // le app scelte possono essere cambiate nelle impostazioni
        lastSpeedHistory = obd.speedHistory();
        showTrip(obd.tripSummary());
        // se nelle impostazioni è stato scelto un altro adattatore, ricollegati
        String address = Prefs.getObdAddress(this);
        boolean wasEnabled = obdEnabled;
        applyAvailability();
        if (pausedOnce && (!java.util.Objects.equals(obdAddressAtPause, address) || wasEnabled != obdEnabled)) {
            obd.restart();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        activityResumed = false;
        demoHandler.removeCallbacks(demoTick);
        for (CarPage p : carPages) {
            if (p.rpmMode) {
                p.setHint(HINT_NONE); // l'animazione non deve girare con la Home in secondo piano
            }
        }
        obd.setVisible(false);
        obdAddressAtPause = Prefs.getObdAddress(this);
        pausedOnce = true;
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(packageReceiver);
        unregisterReceiver(timeReceiver);
        appLoader.shutdown();
        obd.stop();
        radio.stop();
        super.onDestroy();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        swipe.onTouchEvent(ev); // scorrimento tra le pagine con il dito, senza bloccare i tocchi normali
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            Immersive.apply(this); // dopo dialoghi e tendine le barre vanno nascoste di nuovo
        }
    }

    @Override
    public void onBackPressed() {
        // è la schermata Home: "indietro" non deve chiuderla
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_BT) {
            obd.restart();
        }
    }
}
