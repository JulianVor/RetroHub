package javax.bluetooth;
public class LocalDevice {
    public static volatile boolean on=true;
    public static LocalDevice getLocalDevice() { return new LocalDevice(); }
    public static boolean isPowerOn() { return on; }
    public DiscoveryAgent getDiscoveryAgent() { return new DiscoveryAgent(); }
}
