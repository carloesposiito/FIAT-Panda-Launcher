package it.panda.launcher.radio;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BluetoothPackageTest {
    @Test
    public void bluetoothAppsAreRecognised() {
        for (String p : new String[]{"com.android.bluetooth", "com.syu.bt", "com.x.btmusic", "com.x.a2dp"}) {
            assertTrue(p, RadioWatcher.isBluetoothPackage(p, null));
        }
        for (String p : new String[]{"com.syu.radio", "com.x.subtitle", ""}) {
            assertFalse(p, RadioWatcher.isBluetoothPackage(p, null));
        }
    }

    @Test
    public void chosenRadioAppIsNeverBluetooth() {
        assertFalse(RadioWatcher.isBluetoothPackage("com.syu.bt", "com.syu.bt"));
    }
}
