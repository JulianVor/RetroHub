package javax.bluetooth;
/** Compile-time signature only. */
public class LocalDevice {
    LocalDevice() {}
    public static LocalDevice getLocalDevice() throws BluetoothStateException { return null; }
    public static boolean isPowerOn() { return false; }
    public DiscoveryAgent getDiscoveryAgent() { return null; }
}
