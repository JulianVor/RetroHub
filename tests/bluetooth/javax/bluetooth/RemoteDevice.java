package javax.bluetooth;
/** Fake: two paired devices, only the headset can be switched off. */
public class RemoteDevice {
    public static volatile boolean reachable=true;
    public static volatile int asked;
    private final String address;
    protected RemoteDevice(String address) { this.address=address; }
    public String getFriendlyName(boolean ask) throws java.io.IOException {
        if(ask) {
            asked++;
            if(!reachable || !address.equals("00AA")) throw new java.io.IOException("page timeout");
        }
        return address.equals("00AA")?"Kopfhörer":"PC";
    }
    public final String getBluetoothAddress() { return address; }
}
