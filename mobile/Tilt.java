import javax.microedition.io.Connector;
import javax.microedition.sensor.*;

/** Notices by the acceleration sensor how the phone is held. Only loaded for the map, phones without JSR-256 just stay upright. */
final class Tilt implements Runnable {
    private static final int EVERY=300;
    private final Maps owner;
    private boolean stopped;

    private Tilt(Maps owner) { this.owner=owner; }

    /** Returns a handle for stop(). */
    static Object start(Maps owner) {
        Tilt t=new Tilt(owner);
        new Thread(t).start();
        return t;
    }

    static void stop(Object handle) {
        Tilt t=(Tilt)handle;
        synchronized(t) { t.stopped=true; t.notifyAll(); }
    }

    public void run() {
        SensorConnection sensor=null;
        try {
            // The permission question has to appear on top of the map, and only once.
            while(!owner.watching()) if(!pause()) return;
            SensorInfo[] found=SensorManager.findSensors("acceleration",null);
            if(found==null || found.length==0) { owner.untilted(); return; }
            sensor=(SensorConnection)Connector.open(found[0].getUrl());
            int now=0,last=0;
            double sign=1;
            while(pause()) {
                if(!owner.watching()) continue;
                Data[] data=sensor.getData(1);
                if(data.length<3) { owner.untilted(); return; }
                double x=value(data[0]),y=value(data[1]),z=value(data[2]);
                // Whoever holds the phone straight up tells which sign this sensor gives gravity.
                if(Math.abs(y)>2*Math.abs(x) && Math.abs(y)>2*Math.abs(z)) sign=y<0?-1:1;
                int next=side(sign*x,y,z,now);
                // Two equal readings, so that a shake turns nothing.
                if(next==last && next!=now) owner.tilted(now=next);
                last=next;
            }
        } catch(Throwable missing) { owner.untilted(); }
        finally { if(sensor!=null) try { sensor.close(); } catch(Throwable ignored) {} }
    }

    private synchronized boolean pause() throws InterruptedException {
        if(!stopped) wait(EVERY);
        return !stopped;
    }

    private static double value(Data data) {
        if(data.getChannelInfo().getDataType()==ChannelInfo.TYPE_INT) {
            int[] v=data.getIntValues();
            return v[v.length-1];
        }
        double[] v=data.getDoubleValues();
        return v[v.length-1];
    }

    /** 0 upright, 90 with the right edge up, 270 with the left edge up. Lying flat or in between nothing changes. */
    static int side(double x,double y,double z,int now) {
        double ax=Math.abs(x),ay=Math.abs(y);
        if(Math.max(ax,ay)<Math.abs(z)*.5) return now;
        if(ax>1.5*ay) return x>0?90:270;
        return ay>1.5*ax?0:now;
    }
}
