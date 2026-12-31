import javax.microedition.io.Connector;
import javax.microedition.sensor.*;

/** Sony Ericsson's sensor for connected headphones. Only loaded on demand, phones without it lack the class or the sensor. */
final class Presence implements Runnable {
    static int every=500;
    private final PlayerExtras owner;
    private SensorConnection sensor;
    private volatile boolean stopped;

    private Presence(PlayerExtras owner) { this.owner=owner; }

    /** Returns a handle for stop(). */
    static Object watch(PlayerExtras owner) {
        Presence p=new Presence(owner);
        new Thread(p).start();
        return p;
    }

    static void stop(Object handle) {
        final Presence p=(Presence)handle;
        p.stopped=true;
        // Reading may wait for the next change, closing ends that. Never on the thread of the screen.
        new Thread(new Runnable() { public void run() { p.close(); } }).start();
    }

    private void close() {
        SensorConnection s;
        synchronized(this) { s=sensor; sensor=null; }
        try { if(s!=null) s.close(); } catch(Exception closed) {}
    }

    /** The newest value. Nothing is documented, so every type counts. Null if there is none. */
    private static Object newest(Data[] data) {
        if(data==null || data.length==0) return null;
        int type=data[0].getChannelInfo().getDataType();
        if(type==ChannelInfo.TYPE_INT) {
            int[] v=data[0].getIntValues();
            return v.length==0?null:new Integer(v[v.length-1]);
        }
        if(type==ChannelInfo.TYPE_DOUBLE) {
            double[] v=data[0].getDoubleValues();
            return v.length==0?null:new Integer((int)v[v.length-1]);
        }
        Object[] v=data[0].getObjectValues();
        return v.length==0?null:v[v.length-1];
    }

    private static boolean absent(Object value) {
        String s=value.toString().toLowerCase();
        return s.equals("0") || s.equals("false");
    }

    public void run() {
        try {
            SensorInfo[] all=SensorManager.findSensors(null,null);
            String url=null;
            for(int i=0;i<all.length;i++) if(all[i].getQuantity().indexOf("handsfree")>=0) url=all[i].getUrl();
            if(url==null) { owner.log("Kopfhörer: kein Sensor"); return; }
            SensorConnection s=(SensorConnection)Connector.open(url);
            synchronized(this) { sensor=s; }
            Object before=null;
            while(!stopped) {
                long asked=System.currentTimeMillis();
                Object now=newest(s.getData(1));
                if(stopped) break;
                if(now!=null && !now.equals(before)) {
                    owner.log("Kopfhörer: "+now);
                    // A long wait for the first value means it was reported because it changed.
                    boolean changed=before!=null || System.currentTimeMillis()-asked>2000;
                    if(changed && absent(now)) owner.unplugged(this);
                    before=now;
                }
                Thread.sleep(every);
            }
        } catch(Throwable failed) { if(!stopped) owner.log("Kopfhörer: "+failed.getClass().getName()); }
        close();
    }
}
