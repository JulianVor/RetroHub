import java.util.Vector;
import javax.bluetooth.*;

/** Notices when a Bluetooth headset stops answering. Java is not told about it, so the headset is asked for its name. */
final class Headset implements Runnable {
    static int every=3000;
    private final PlayerExtras owner;
    private final String address;
    private volatile boolean stopped;

    private Headset(PlayerExtras owner,String address) { this.owner=owner; this.address=address; }

    /** Returns a handle for stop(). */
    static Object watch(PlayerExtras owner,String address) {
        Headset h=new Headset(owner,address);
        new Thread(h).start();
        return h;
    }

    static void stop(Object handle) { ((Headset)handle).stopped=true; }

    /** Address and name of all paired devices. Null while Bluetooth is off, asking then would switch it on. */
    static Vector paired() throws Exception {
        if(!LocalDevice.isPowerOn()) return null;
        RemoteDevice[] all=LocalDevice.getLocalDevice().getDiscoveryAgent().retrieveDevices(DiscoveryAgent.PREKNOWN);
        Vector out=new Vector();
        for(int i=0;all!=null && i<all.length;i++) {
            String name=null;
            try { name=all[i].getFriendlyName(false); } catch(Exception unknown) {}
            out.addElement(new String[]{all[i].getBluetoothAddress(),name==null || name.length()==0?all[i].getBluetoothAddress():name});
        }
        return out;
    }

    private RemoteDevice find() throws Exception {
        if(!LocalDevice.isPowerOn()) return null;
        RemoteDevice[] all=LocalDevice.getLocalDevice().getDiscoveryAgent().retrieveDevices(DiscoveryAgent.PREKNOWN);
        for(int i=0;all!=null && i<all.length;i++) if(all[i].getBluetoothAddress().equals(address)) return all[i];
        return null;
    }

    private static boolean answers(RemoteDevice device) {
        try {
            if(!LocalDevice.isPowerOn()) return false;
            String name=device.getFriendlyName(true);
            return name!=null && name.length()>0;
        } catch(java.io.IOException gone) { return false; }
    }

    public void run() {
        try {
            RemoteDevice device=find();
            // Whoever listens without the headset must not be interrupted, and calling a missing one disturbs the radio.
            if(device==null || !answers(device)) { owner.log("Headset antwortet nicht"); return; }
            owner.log("Headset antwortet");
            while(!stopped) {
                Thread.sleep(every);
                if(stopped) return;
                if(!answers(device)) {
                    // One missed answer may just be a busy radio.
                    Thread.sleep(every/6);
                    if(stopped) return;
                    if(answers(device)) continue;
                    if(!stopped) { owner.log("Headset weg"); owner.lost(this); }
                    return;
                }
            }
        } catch(Throwable missing) { owner.log("Bluetooth: "+missing.getClass().getName()); }
    }
}
