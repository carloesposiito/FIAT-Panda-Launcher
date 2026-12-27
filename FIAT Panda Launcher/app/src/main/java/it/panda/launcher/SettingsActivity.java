package it.panda.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.Toast;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import it.panda.launcher.apps.AppEntry;
import it.panda.launcher.apps.AppLoader;
import it.panda.launcher.obd.BluetoothPermissions;
import it.panda.launcher.obd.FuelType;
import it.panda.launcher.obd.ObdManager;

/**
 * Impostazioni: app della colonna, OBD, motore (per la stima dei consumi),
 * rotazione automatica e scorciatoie verso le impostazioni di Android. L'interfaccia è costruita in codice
 * perché è solo un elenco di opzioni.
 */
public class SettingsActivity extends Activity {

    private static final int REQUEST_BT = 1;

    private LinearLayout content;
    private AppLoader appLoader;
    /** Esito dell'ultimo "Controlla la radio", null se non ancora eseguito. */
    private List<it.panda.launcher.radio.RadioControl.Detection> radioReport;
    /** Esito dell'ultimo "Esamina l'app radio", null se non ancora eseguito. */
    private List<String> presetReport;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(24);
        content.setPadding(pad, dp(12), pad, pad);
        scroll.addView(content);
        setContentView(scroll);
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Immersive.apply(this);
        // l'elenco dei dispositivi può cambiare dopo essere passati dalle impostazioni Bluetooth
        build();
    }

    private it.panda.launcher.radio.PresetSync presetSync;

    private java.util.List<String> tileReport;

    private void build() {
        content.removeAllViews();
        buildAppsSection();
        buildDataSection();
        buildRadioSection();
        buildMuteSection();
        buildRebootSection();
        buildBrightnessSection();
        buildCarSection();
        buildDevSection();
    }

    @Override
    protected void onDestroy() {
        if (presetSync != null) {
            presetSync.cancel();
        }
        if (appLoader != null) {
            appLoader.shutdown();
        }
        super.onDestroy();
    }

    // ---------------------------------------------------------------- colonna app

    private void buildAppsSection() {
        addTitle(R.string.pref_apps_title);
        Button edit = addButton(R.string.pref_apps_edit);
        edit.setOnClickListener(v -> startActivity(new Intent(this, AppPickerActivity.class)));
    }

    // ---------------------------------------------------------------- adattatore OBD

    private void buildDataSection() {
        addTitle(R.string.pref_data_title);

        boolean enabled = Prefs.getObdEnabled(this);
        Switch use = new Switch(this);
        use.setText(R.string.pref_obd_enable);
        use.setTextColor(getColor(R.color.text));
        use.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        use.setChecked(enabled);
        use.setPadding(0, dp(8), 0, dp(8));
        use.setOnCheckedChangeListener((b, checked) -> {
            Prefs.setObdEnabled(this, checked);
            build();
        });
        content.addView(use);
        if (enabled) {
            addStepper(R.string.pref_obd_delay, Prefs.getObdDelaySeconds(this), 5, 0, 120, " s", v -> Prefs.setObdDelaySeconds(this, v));
            buildObdAdapter();
        }
    }

    /** Stato del collegamento e scelta dell'adattatore ELM327. */
    @SuppressLint("MissingPermission")
    private void buildObdAdapter() {
        // stato del collegamento (protocollo usato o ultimo errore)
        String state = obdStateText(ObdManager.lastState());
        String detail = ObdManager.lastDetail();
        TextView status = addHintText(getString(R.string.pref_obd_status, detail != null && !detail.isEmpty() ? state + " (" + detail + ")" : state));
        status.setTextColor(getColor(ObdManager.lastState() == ObdManager.State.CONNECTED ? R.color.ok
                : ObdManager.lastState() == ObdManager.State.ERROR ? R.color.crit : R.color.muted));

        addSubtitle(R.string.pref_obd_adapter);

        if (!BluetoothPermissions.canConnect(this)) {
            addHint(R.string.pref_need_permission);
            Button ask = addButton(R.string.pref_grant_permission);
            ask.setOnClickListener(v -> requestPermissions(BluetoothPermissions.runtimePermissions(), REQUEST_BT));
            return;
        }

        BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = bm != null ? bm.getAdapter() : null;
        List<BluetoothDevice> devices = new ArrayList<>();
        if (adapter != null) {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            if (bonded != null) {
                devices.addAll(bonded);
            }
        }

        RadioGroup group = new RadioGroup(this);
        String current = Prefs.getObdAddress(this);

        RadioButton none = radio(getString(R.string.pref_obd_none));
        group.addView(none);
        none.setChecked(current == null);
        none.setOnClickListener(v -> Prefs.setObdDevice(this, null, null));

        for (BluetoothDevice d : devices) {
            String name = d.getName() != null ? d.getName() : d.getAddress();
            RadioButton rb = radio(name + "  ·  " + d.getAddress());
            group.addView(rb);
            rb.setChecked(d.getAddress().equals(current));
            rb.setOnClickListener(v -> Prefs.setObdDevice(this, d.getAddress(), name));
        }
        content.addView(group);
        if (devices.isEmpty()) {
            addHint(R.string.pref_obd_no_devices);
        }

        Button bt = addButton(R.string.pref_bt_settings);
        bt.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
    }

    private String obdStateText(ObdManager.State s) {
        switch (s) {
            case CONNECTED:
                return getString(R.string.obd_connected_long);
            case CONNECTING:
                return getString(R.string.obd_connecting);
            case ERROR:
                return getString(R.string.obd_error);
            default:
                return getString(R.string.obd_not_configured);
        }
    }

    // ---------------------------------------------------------------- radio

    private void buildRadioSection() {
        addTitle(R.string.pref_radio_title);
        buildRadioAccess();
        buildRadioControl();
        buildPresets();
    }

    /** Come comandare le stazioni: controllo dei metodi disponibili, scelta in tendina e prova. */
    private void buildRadioControl() {
        addSubtitle(R.string.pref_radio_control);
        addHint(R.string.pref_radio_control_hint);
        android.content.ComponentName app = Prefs.getRadioApp(this);
        if (app == null) {
            addHint(R.string.pref_radio_need_app);
            return;
        }
        Button detect = addButton(R.string.pref_radio_detect);
        detect.setOnClickListener(v -> {
            radioReport = it.panda.launcher.radio.RadioControl.detect(this, app.getPackageName());
            build();
        });
        if (radioReport != null) {
            for (it.panda.launcher.radio.RadioControl.Detection d : radioReport) {
                TextView line = addHintText(getString(methodLabel(d.method)) + ": "
                        + getString(d.found ? R.string.method_found : R.string.method_missing)
                        + " (" + getString(d.noteRes) + ")");
                line.setTextColor(getColor(d.found ? R.color.ok : R.color.muted));
            }
        }

        addSubtitle(R.string.pref_radio_method);
        it.panda.launcher.radio.RadioControl.Method[] methods = it.panda.launcher.radio.RadioControl.Method.values();
        String[] labels = new String[methods.length];
        for (int i = 0; i < methods.length; i++) {
            labels[i] = getString(methodLabel(methods[i]));
        }
        addSpinner(labels, it.panda.launcher.radio.RadioControl.current(this).ordinal(),
                position -> it.panda.launcher.radio.RadioControl.setCurrent(this, methods[position]));

        // prova dei comandi con il metodo scelto
        Button prev = addButton(R.string.pref_radio_test_prev);
        prev.setOnClickListener(v -> testRadio(it.panda.launcher.radio.RadioControl.Command.PREVIOUS));
        Button next = addButton(R.string.pref_radio_test_next);
        next.setOnClickListener(v -> testRadio(it.panda.launcher.radio.RadioControl.Command.NEXT));
    }

    // ---------------------------------------------------------------- luminosità

    /** Luminosità a due turni con orari fissi, interruttore e prova dei due valori. */
    private void buildBrightnessSection() {
        addTitle(R.string.pref_brightness_title);
        addHint(R.string.pref_brightness_hint);
        boolean canWrite = BrightnessControl.canWrite(this);
        if (!canWrite) {
            addHint(R.string.pref_brightness_need_permission);
            Button grant = addButton(R.string.pref_brightness_grant);
            grant.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    android.net.Uri.parse("package:" + getPackageName()))));
        }
        addSwitch(R.string.pref_brightness_auto, Prefs.getBrightnessAuto(this), checked -> {
            Prefs.setBrightnessAuto(this, checked);
            BrightnessControl.refresh(this);
        });
        java.util.function.IntFunction<String> time = BrightnessSchedule::format;
        addStepper(R.string.pref_brightness_day_start, Prefs.getBrightnessDayStart(this), 30, 0,
                BrightnessSchedule.MINUTES_PER_DAY - 30, time, v -> {
                    Prefs.setBrightnessDayStart(this, v);
                    BrightnessControl.refresh(this);
                });
        addStepper(R.string.pref_brightness_day_percent, Prefs.getBrightnessDayPercent(this), 5,
                BrightnessSchedule.MIN_PERCENT, 100, "%", v -> {
                    Prefs.setBrightnessDayPercent(this, v);
                    BrightnessControl.refresh(this);
                });
        addStepper(R.string.pref_brightness_night_start, Prefs.getBrightnessNightStart(this), 30, 0,
                BrightnessSchedule.MINUTES_PER_DAY - 30, time, v -> {
                    Prefs.setBrightnessNightStart(this, v);
                    BrightnessControl.refresh(this);
                });
        addStepper(R.string.pref_brightness_night_percent, Prefs.getBrightnessNightPercent(this), 5,
                BrightnessSchedule.MIN_PERCENT, 100, "%", v -> {
                    Prefs.setBrightnessNightPercent(this, v);
                    BrightnessControl.refresh(this);
                });
        Button testDay = addButton(R.string.pref_brightness_test_day);
        testDay.setOnClickListener(v -> testBrightness(Prefs.getBrightnessDayPercent(this)));
        Button testNight = addButton(R.string.pref_brightness_test_night);
        testNight.setOnClickListener(v -> testBrightness(Prefs.getBrightnessNightPercent(this)));
    }

    private void testBrightness(int percent) {
        Toast.makeText(this, BrightnessControl.apply(this, percent)
                ? R.string.pref_brightness_test_ok : R.string.pref_brightness_test_fail, Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- riavvio

    /** Come riavviare l'autoradio: tendina dei metodi e prova (con conferma, perché riavvia davvero). */
    private void buildRebootSection() {
        addTitle(R.string.pref_reboot_title);
        addHint(R.string.pref_reboot_hint);
        RebootControl.Method[] methods = RebootControl.Method.values();
        String[] labels = new String[methods.length];
        for (int i = 0; i < methods.length; i++) {
            labels[i] = getString(rebootLabel(methods[i]));
        }
        addSpinner(labels, RebootControl.current(this).ordinal(),
                position -> RebootControl.setCurrent(this, methods[position]));
        buildRebootTile();
        Button test = addButton(R.string.pref_reboot_test);
        test.setOnClickListener(v -> new android.app.AlertDialog.Builder(this)
                .setMessage(R.string.reboot_confirm)
                .setPositiveButton(R.string.reboot_action, (d, w) -> new Thread(() -> {
                    boolean ok = RebootControl.run(getApplicationContext());
                    runOnUiThread(() -> Toast.makeText(this,
                            ok ? R.string.pref_radio_test_ok : RebootControl.failureMessage(this), Toast.LENGTH_LONG).show());
                }).start())
                .setNegativeButton(android.R.string.cancel, null)
                .show());
    }

    /** Accesso, nome del riquadro e diagnostica per il metodo "riquadro rapido". */
    private void buildRebootTile() {
        addSubtitle(R.string.reboot_method_tile);
        addHint(R.string.pref_tile_hint);
        addHint(TileService.get() != null ? R.string.pref_tile_access_on : R.string.pref_tile_access_off);
        Button access = addButton(R.string.pref_tile_access);
        access.setOnClickListener(v -> {
            try {
                startActivity(new android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (android.content.ActivityNotFoundException e) {
                Toast.makeText(this, R.string.pref_tile_access_missing, Toast.LENGTH_LONG).show();
            }
        });
        android.widget.EditText name = new android.widget.EditText(this);
        name.setSingleLine(true);
        name.setTextColor(getColor(R.color.text));
        name.setText(Prefs.getRebootTile(this));
        name.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                Prefs.setRebootTile(SettingsActivity.this, s.toString());
            }
        });
        content.addView(name);
        Button inspect = addButton(R.string.pref_tile_inspect);
        inspect.setOnClickListener(v -> {
            TileService service = TileService.get();
            boolean opened = service != null && service.inspect(found -> {
                if (!isDestroyed()) {
                    tileReport = found;
                    build();
                }
            });
            if (!opened) {
                Toast.makeText(this, service == null ? R.string.reboot_tile_off : R.string.reboot_tile_closed,
                        Toast.LENGTH_LONG).show();
            }
        });
        if (tileReport != null) {
            if (tileReport.size() == 1) { // solo l'intestazione
                addHint(R.string.pref_tile_inspect_none);
            }
            for (String line : tileReport) {
                addHintText(line);
            }
        }
    }

    private static int rebootLabel(RebootControl.Method method) {
        switch (method) {
            case TILE:
                return R.string.reboot_method_tile;
            case POWER_MANAGER:
                return R.string.reboot_method_pm;
            case ROOT_REBOOT:
                return R.string.reboot_method_root;
            case ROOT_SVC:
                return R.string.reboot_method_svc;
            case ROOT_POWERCTL:
                return R.string.reboot_method_powerctl;
            case SHUTDOWN_INTENT:
                return R.string.reboot_method_intent;
            default:
                return R.string.reboot_method_auto;
        }
    }

    /** Tendina con lo stile delle impostazioni; {@code onPick} riceve la posizione scelta. */
    private void addSpinner(String[] labels, int selected, java.util.function.IntConsumer onPick) {
        android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<String>(
                this, android.R.layout.simple_spinner_dropdown_item, labels) {
            @Override
            public View getView(int position, View convertView, android.view.ViewGroup parent) {
                return tint(super.getView(position, convertView, parent), false);
            }

            @Override
            public View getDropDownView(int position, View convertView, android.view.ViewGroup parent) {
                return tint(super.getDropDownView(position, convertView, parent), true);
            }

            private View tint(View row, boolean dropDown) {
                TextView t = (TextView) row;
                t.setTextColor(getColor(R.color.text));
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                if (dropDown) {
                    t.setBackgroundColor(getColor(R.color.panel));
                    t.setPadding(dp(16), dp(14), dp(16), dp(14));
                }
                return row;
            }
        };
        android.widget.Spinner spinner = new android.widget.Spinner(this);
        spinner.setAdapter(adapter);
        spinner.setPopupBackgroundResource(R.color.panel);
        spinner.setSelection(selected);
        spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                onPick.accept(position);
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });
        content.addView(spinner);
    }

    /** Stazioni radio: nome e visibilità di ciascuna, e il metodo per saltare a un preset. */
    private void buildPresets() {
        addSubtitle(R.string.pref_presets_title);
        addHint(R.string.pref_presets_hint);
        buildPresetList();
        buildPresetScan();

        android.content.ComponentName app = Prefs.getRadioApp(this);
        if (app != null) {
            Button inspect = addButton(R.string.pref_presets_inspect);
            inspect.setOnClickListener(v -> {
                presetReport = it.panda.launcher.radio.RadioControl.inspect(this, app.getPackageName());
                build();
            });
            if (presetReport != null) {
                for (String line : presetReport) {
                    addHintText(line);
                }
            }
        }

        addSubtitle(R.string.pref_presets_method);
        it.panda.launcher.radio.RadioControl.PresetMethod[] methods = it.panda.launcher.radio.RadioControl.PresetMethod.values();
        String[] labels = new String[methods.length];
        for (int i = 0; i < methods.length; i++) {
            labels[i] = getString(presetMethodLabel(methods[i]));
        }
        addSpinner(labels, it.panda.launcher.radio.RadioControl.currentPreset(this).ordinal(),
                position -> it.panda.launcher.radio.RadioControl.setCurrentPreset(this, methods[position]));
        Button test = addButton(R.string.pref_presets_test);
        test.setOnClickListener(v -> Toast.makeText(this,
                it.panda.launcher.radio.RadioControl.gotoPreset(this, 1) ? R.string.pref_radio_test_ok : R.string.pref_radio_test_fail,
                Toast.LENGTH_SHORT).show());

    }

    /** Una riga per stazione: la spunta la mostra nella Home, accanto il suo nome (serve la frequenza, quindi una scansione). */
    private void buildPresetList() {
        java.util.Map<Integer, String> presets = it.panda.launcher.radio.RadioPresets.parse(
                Prefs.getPresetFake(this) ? it.panda.launcher.radio.RadioPresets.DEMO : Prefs.getPresets(this));
        java.util.Set<Integer> hidden = it.panda.launcher.radio.RadioPresets.parseHidden(Prefs.getPresetsHidden(this));
        for (int slot = 1; slot <= it.panda.launcher.radio.RadioPresets.MAX; slot++) {
            int n = slot;
            String frequency = presets.get(n);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);

            android.widget.CheckBox box = new android.widget.CheckBox(this);
            box.setText(frequency == null ? getString(R.string.pref_presets_slot, n) : frequency);
            box.setTextColor(getColor(R.color.text));
            box.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            box.setChecked(!hidden.contains(n));
            box.setOnCheckedChangeListener((b, on) -> {
                java.util.Set<Integer> now = it.panda.launcher.radio.RadioPresets.parseHidden(Prefs.getPresetsHidden(this));
                if (on) {
                    now.remove(n);
                } else {
                    now.add(n);
                }
                Prefs.setPresetsHidden(this, it.panda.launcher.radio.RadioPresets.serializeHidden(now));
            });
            row.addView(box, new LinearLayout.LayoutParams(dp(180), android.view.ViewGroup.LayoutParams.WRAP_CONTENT));

            android.widget.EditText name = new android.widget.EditText(this);
            name.setText(frequency == null ? "" : Prefs.getPresetName(this, frequency));
            name.setEnabled(frequency != null);
            name.setHint("-");
            name.setSingleLine(true);
            name.setTextColor(getColor(R.color.text));
            name.setHintTextColor(getColor(R.color.muted));
            name.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                    | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            name.addTextChangedListener(new android.text.TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                }

                @Override
                public void afterTextChanged(android.text.Editable s) {
                    if (frequency != null) {
                        Prefs.setPresetName(SettingsActivity.this, frequency, s.toString());
                    }
                }
            });
            row.addView(name, new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            content.addView(row);
        }
    }

    private static int presetMethodLabel(it.panda.launcher.radio.RadioControl.PresetMethod method) {
        switch (method) {
            case QUEUE:
                return R.string.preset_method_queue;
            case CUSTOM_ACTION:
                return R.string.preset_method_action;
            case NUMBER_KEY_PACKAGE:
                return R.string.preset_method_key_pkg;
            case NUMBER_KEY_SYSTEM:
                return R.string.preset_method_key_system;
            default:
                return R.string.preset_method_none;
        }
    }

    private void testRadio(it.panda.launcher.radio.RadioControl.Command command) {
        boolean sent = it.panda.launcher.radio.RadioControl.send(this, command);
        Toast.makeText(this, sent ? R.string.pref_radio_test_ok : R.string.pref_radio_test_fail, Toast.LENGTH_SHORT).show();
    }

    private static int methodLabel(it.panda.launcher.radio.RadioControl.Method method) {
        switch (method) {
            case MEDIA_SESSION:
                return R.string.method_session;
            case MEDIA_BUTTON_PACKAGE:
                return R.string.method_button_pkg;
            case MEDIA_KEY_SYSTEM:
                return R.string.method_key_system;
            default:
                return R.string.method_none;
        }
    }

    /** Per la radio serve l'accesso alle notifiche, che si concede dalle impostazioni di sistema. */
    private void buildRadioAccess() {
        boolean granted = it.panda.launcher.radio.RadioWatcher.hasAccess(this);
        TextView status = addHintText(getString(granted ? R.string.pref_radio_access_on : R.string.pref_radio_access_off));
        status.setTextColor(getColor(granted ? R.color.ok : R.color.muted));
        buildRadioApp();
        if (!granted) {
            Button grant = addButton(R.string.pref_radio_grant);
            grant.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                } catch (android.content.ActivityNotFoundException e) {
                    android.widget.Toast.makeText(this, R.string.pref_radio_unavailable, android.widget.Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    /** App che si apre toccando la radio nella Home: si sceglie qui perché le autoradio cinesi hanno pacchetti diversi. */
    private void buildRadioApp() {
        addHintText(getString(R.string.pref_radio_app, appName(Prefs.getRadioApp(this), R.string.pref_radio_app_none)));
        Button pick = addButton(R.string.pref_radio_app_choose);
        pick.setOnClickListener(v -> pickApp(R.string.pref_radio_app_choose, app -> Prefs.setRadioApp(this, app)));
    }

    private String appName(android.content.ComponentName chosen, int none) {
        if (chosen == null) {
            return getString(none);
        }
        try {
            return String.valueOf(getPackageManager().getActivityInfo(chosen, 0).loadLabel(getPackageManager()));
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return chosen.getPackageName(); // disinstallata: si mostra il pacchetto
        }
    }

    private void pickApp(int title, java.util.function.Consumer<android.content.ComponentName> onPick) {
        if (appLoader == null) {
            appLoader = new AppLoader(this);
        }
        appLoader.load(apps -> {
            String[] labels = new String[apps.size()];
            for (int i = 0; i < labels.length; i++) {
                labels[i] = apps.get(i).label + "  ·  " + apps.get(i).component.getPackageName();
            }
            new android.app.AlertDialog.Builder(this)
                    .setTitle(title)
                    .setItems(labels, (d, which) -> {
                        onPick.accept(apps.get(which).component);
                        build();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        });
    }

    // ---------------------------------------------------------------- muto

    private void buildMuteSection() {
        addTitle(R.string.pref_mute_title);
        addSwitch(R.string.pref_mute_show, Prefs.getMuteShow(this), checked -> Prefs.setMuteShow(this, checked));
        addHint(R.string.pref_mute_hint);
        Mute.Method[] methods = Mute.Method.values();
        addSpinner(new String[]{getString(R.string.mute_method_system), getString(R.string.mute_method_zero)},
                Mute.current(this).ordinal(), position -> Prefs.setMuteMethod(this, methods[position].name()));
        Button test = addButton(R.string.pref_mute_test);
        test.setOnClickListener(v -> Toast.makeText(this,
                !Mute.toggle(this) ? R.string.mute_failed
                        : Mute.isMuted(this) ? R.string.pref_mute_on : R.string.pref_mute_off,
                Toast.LENGTH_SHORT).show());
    }

    // ---------------------------------------------------------------- scansione delle stazioni

    private void buildPresetScan() {
        boolean running = presetSync != null && presetSync.isRunning();
        Button scan = addButton(running ? R.string.preset_scanning : R.string.preset_scan);
        scan.setEnabled(!running);
        scan.setOnClickListener(v -> new android.app.AlertDialog.Builder(this)
                .setMessage(R.string.preset_sync_confirm)
                .setPositiveButton(R.string.preset_sync_start, (d, w) -> startPresetSync())
                .setNegativeButton(R.string.cancel, null)
                .show());
    }

    private void startPresetSync() {
        presetSync = new it.panda.launcher.radio.PresetSync(this, it.panda.launcher.radio.RadioPresets.MAX,
                new it.panda.launcher.radio.PresetSync.Callback() {
                    @Override
                    public void onProgress(int done, int total) {
                        if (done > 0 && done < total) {
                            Toast.makeText(SettingsActivity.this,
                                    getString(R.string.preset_sync_progress, done + 1, total), Toast.LENGTH_SHORT).show();
                        }
                    }

                    @Override
                    public void onDone(java.util.Map<Integer, String> presets, boolean restored,
                                       it.panda.launcher.radio.PresetSync.Error error) {
                        if (error == it.panda.launcher.radio.PresetSync.Error.NO_FREQUENCY) {
                            Toast.makeText(SettingsActivity.this, R.string.preset_sync_no_frequency, Toast.LENGTH_LONG).show();
                        } else if (error == it.panda.launcher.radio.PresetSync.Error.COMMAND_FAILED && presets.isEmpty()) {
                            Toast.makeText(SettingsActivity.this, R.string.preset_sync_failed, Toast.LENGTH_LONG).show();
                        }
                        if (!presets.isEmpty()) {
                            Prefs.setPresets(SettingsActivity.this, it.panda.launcher.radio.RadioPresets.serialize(presets));
                            Toast.makeText(SettingsActivity.this,
                                    getString(R.string.preset_sync_done, presets.size()), Toast.LENGTH_SHORT).show();
                        }
                        build();
                    }
                });
        presetSync.start();
        build();
    }

    // ---------------------------------------------------------------- motore

    private void buildCarSection() {
        addTitle(R.string.pref_car_title);
        addSubtitle(R.string.pref_engine_title);
        addStepper(R.string.pref_displacement, Prefs.getDisplacementCc(this), 50, 500, 6000, " cm³", v -> Prefs.setDisplacementCc(this, v));

        addSubtitle(R.string.pref_gauges_title);
        addStepper(R.string.pref_max_speed, Prefs.getMaxSpeed(this), 10, 60, 400, " km/h", v -> Prefs.setMaxSpeed(this, v));
        addStepper(R.string.pref_shift_rpm, Prefs.getShiftRpm(this), 100, 2000, 12000, " giri/min", v -> Prefs.setShiftRpm(this, v));
        addStepper(R.string.pref_min_rpm, Prefs.getMinRpm(this), 100, 500, 4000, " giri/min", v -> Prefs.setMinRpm(this, v));
        addStepper(R.string.pref_red_rpm, Prefs.getRedRpm(this), 100, 2000, 12000, " giri/min", v -> Prefs.setRedRpm(this, v));

        addSubtitle(R.string.pref_fuel_title);
        addFuelTypes(Prefs.getFuelType(this), t -> {
            Prefs.setFuelType(this, t);
            build(); // il prezzo di partenza e il suggerimento cambiano col carburante
        });
        if (!Prefs.getFuelType(this).estimatesFromAir()) {
            addHint(R.string.pref_fuel_diesel_hint);
        }
        addSwitch(R.string.pref_calib, Prefs.getFuelCalibration(this), checked -> Prefs.setFuelCalibration(this, checked));
        addStepper(R.string.pref_tank, Prefs.getTankLiters(this), 1, 20, 100, " l", v -> Prefs.setTankLiters(this, v));
        addSwitch(R.string.pref_detailed, Prefs.getDetailedConsumption(this), checked -> Prefs.setDetailedConsumption(this, checked));
        addStepper(R.string.pref_fuel_price, Prefs.getFuelPriceCents(this), 1, 100, 400,
                v -> String.format(java.util.Locale.ITALIAN, "%.2f €/l", v / 100.0), v -> Prefs.setFuelPriceCents(this, v));
        TextView factor = addHintText(calibrationText());
        Button reset = addButton(R.string.pref_calib_reset);
        reset.setOnClickListener(v -> new android.app.AlertDialog.Builder(this)
                .setMessage(R.string.pref_calib_reset_confirm)
                .setPositiveButton(R.string.reset, (d, w) -> {
                    Prefs.resetCalibration(this);
                    factor.setText(calibrationText());
                })
                .setNegativeButton(R.string.cancel, null)
                .show());
    }

    /** Scelta del carburante: benzina, GPL o gasolio. */
    private void addFuelTypes(FuelType current, java.util.function.Consumer<FuelType> onPick) {
        RadioGroup group = new RadioGroup(this);
        for (FuelType type : FuelType.values()) {
            RadioButton rb = radio(getString(fuelLabel(type)));
            group.addView(rb);
            rb.setChecked(type == current);
            rb.setOnClickListener(v -> onPick.accept(type));
        }
        content.addView(group);
    }

    private static int fuelLabel(FuelType type) {
        switch (type) {
            case LPG:
                return R.string.fuel_lpg;
            case DIESEL:
                return R.string.fuel_diesel;
            default:
                return R.string.fuel_petrol;
        }
    }

    private String calibrationText() {
        double f = it.panda.launcher.obd.FuelCalibrator.factorOf(Prefs.getCalibrationState(this));
        return getString(R.string.pref_calib_factor, f);
    }

    /** Riga con etichetta e tasti − / + (senza tastiera a schermo, che sulle autoradio spesso manca). */
    private void addStepper(int label, int value, int step, int min, int max, String unit,
                            java.util.function.IntConsumer save) {
        addStepper(label, value, step, min, max, v -> v + unit, save);
    }

    /** Come sopra, ma il valore mostrato lo scrive {@code format} (es. 1,85 €/l). */
    private void addStepper(int label, int value, int step, int min, int max,
                            java.util.function.IntFunction<String> format, java.util.function.IntConsumer save) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));

        TextView name = new TextView(this);
        name.setText(label);
        name.setTextColor(getColor(R.color.text));
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        row.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button minus = new Button(this);
        minus.setText("\u2212");
        TextView shown = new TextView(this);
        shown.setTextColor(getColor(R.color.accent));
        shown.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        shown.setGravity(android.view.Gravity.CENTER);
        Button plus = new Button(this);
        plus.setText("+");
        int[] current = {value};
        Runnable refresh = () -> shown.setText(format.apply(current[0]));
        refresh.run();
        minus.setOnClickListener(v -> {
            current[0] = Math.max(min, current[0] - step);
            save.accept(current[0]);
            refresh.run();
        });
        plus.setOnClickListener(v -> {
            current[0] = Math.min(max, current[0] + step);
            save.accept(current[0]);
            refresh.run();
        });
        row.addView(minus);
        row.addView(shown, new LinearLayout.LayoutParams(dp(150), LinearLayout.LayoutParams.WRAP_CONTENT));
        row.addView(plus);
        content.addView(row);
    }

    // ---------------------------------------------------------------- sviluppo

    private void buildDevSection() {
        addTitle(R.string.pref_dev_title);
        addSwitch(R.string.pref_demo, Prefs.getDemo(this), checked -> Prefs.setDemo(this, checked));
        addSwitch(R.string.pref_preset_demo, Prefs.getPresetDemo(this), checked -> Prefs.setPresetDemo(this, checked));
        Button home = addButton(R.string.pref_choose_home);
        home.setOnClickListener(v -> openSettings(Settings.ACTION_HOME_SETTINGS));
        Button system = addButton(R.string.pref_android_settings);
        system.setOnClickListener(v -> openSettings(Settings.ACTION_SETTINGS));
    }

    private void addSwitch(int label, boolean checked, java.util.function.Consumer<Boolean> save) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextColor(getColor(R.color.text));
        sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        sw.setChecked(checked);
        sw.setPadding(0, dp(8), 0, dp(8));
        sw.setOnCheckedChangeListener((b, on) -> save.accept(on));
        content.addView(sw);
    }

    private void openSettings(String action) {
        try {
            startActivity(new Intent(action));
        } catch (RuntimeException e) {
            // alcune autoradio non hanno la pagina "app predefinite": apri le impostazioni generali
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        build();
    }

    // ---------------------------------------------------------------- piccoli aiuti per l'interfaccia

    private void addTitle(int text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(getColor(R.color.accent));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setLetterSpacing(0.1f);
        t.setAllCaps(true);
        t.setPadding(0, dp(24), 0, dp(6));
        content.addView(t);
    }

    private void addSubtitle(int text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(getColor(R.color.text));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setPadding(0, dp(12), 0, dp(4));
        content.addView(t);
    }

    private void addHint(int text) {
        addHintText(getString(text));
    }

    private TextView addHintText(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(getColor(R.color.muted));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setPadding(0, 0, 0, dp(8));
        content.addView(t);
        return t;
    }

    private Button addButton(int text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        b.setLayoutParams(lp);
        content.addView(b);
        return b;
    }

    private RadioButton radio(String text) {
        RadioButton rb = new RadioButton(this);
        rb.setId(View.generateViewId());
        rb.setText(text);
        rb.setTextColor(getColor(R.color.text));
        rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        rb.setPadding(dp(8), dp(10), 0, dp(10));
        return rb;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            Immersive.apply(this); // dopo dialoghi e tendine le barre vanno nascoste di nuovo
        }
    }
}
