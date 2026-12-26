import javax.microedition.location.*;

/** Continuous GPS for the map. Only loaded on phones with JSR-179. */
final class MapTrack implements LocationListener,Runnable {
    private final MapView view;
    private LocationProvider provider;
    private boolean stopped;
    private int satellites=-1;

    private MapTrack(MapView view) { this.view=view; }

    /** Returns a handle for stop(). */
    static Object start(MapView view) {
        MapTrack t=new MapTrack(view);
        new Thread(t).start();
        return t;
    }

    static void stop(Object handle) {
        final MapTrack t=(MapTrack)handle;
        synchronized(t) { t.stopped=true; }
        // Releasing the receiver may take a moment on the phone.
        new Thread(new Runnable() { public void run() { t.release(); } }).start();
    }

    private synchronized void release() {
        if(provider==null) return;
        try { provider.setLocationListener(null,-1,-1,-1); } catch(Throwable ignored) {}
        try { provider.reset(); } catch(Throwable ignored) {}
        provider=null;
    }

    public void run() {
        try {
            Criteria wish=new Criteria();
            wish.setHorizontalAccuracy(50);
            LocationProvider found=LocationProvider.getInstance(wish);
            if(found==null) found=LocationProvider.getInstance(null);
            if(found==null) throw new LocationException();
            synchronized(this) {
                if(stopped) return;
                provider=found;
                found.setLocationListener(this,1,-1,-1);
            }
        } catch(SecurityException ex) { view.gpsFailed("Standort wurde nicht erlaubt."); }
        catch(Throwable ex) { view.gpsFailed("GPS ist nicht bereit. Standort-Einstellungen im Telefon prüfen."); }
    }

    public void providerStateChanged(LocationProvider from,int state) {}

    public void locationUpdated(LocationProvider from,Location at) {
        synchronized(this) { if(stopped || at==null) return; }
        try { satellites=Gps.satellites(at.getExtraInfo("application/X-jsr179-location-nmea"),satellites); }
        catch(RuntimeException ignored) {}
        QualifiedCoordinates c=at.isValid()?at.getQualifiedCoordinates():null;
        if(c==null) { view.searching(satellites); return; }
        float metres=c.getHorizontalAccuracy(),speed=at.getSpeed(),course=at.getCourse();
        view.located(c.getLatitude(),c.getLongitude(),metres>=0 && metres<99999?(int)metres:0,
            speed>=0 && speed<200?speed:0,course>=0 && course<=360?course:-1);
    }
}
