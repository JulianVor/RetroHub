package javax.bluetooth;
public class DiscoveryAgent {
    public static final int PREKNOWN=1;
    public RemoteDevice[] retrieveDevices(int option) { return new RemoteDevice[]{new RemoteDevice("00BB"),new RemoteDevice("00AA")}; }
}
