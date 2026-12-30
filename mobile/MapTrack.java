import javax.microedition.location.*;

/** Continuous GPS for the map, only on request. Only loaded on phones with JSR-179. */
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
        } catch(SecurityException ex) { view.trackFailed(this,"Standort wurde nicht erlaubt."); }
        catch(Throwable ex) { view.trackFailed(this,"GPS ist nicht bereit. Standort-Einstellungen im Telefon prüfen."); }
    }

    /** Satellites in view from the GSV sentences, if the phone reports them. */
    static int satellites(String nmea,int satellites) {
        for(int at=nmea==null?-1:nmea.indexOf("GSV,");at>=0;at=nmea.indexOf("GSV,",at+1)) {
            int field=at+4;
            for(int i=0;i<2 && field>0;i++) field=nmea.indexOf(',',field)+1;
            int end=field;
            while(end<nmea.length() && Character.isDigit(nmea.charAt(end))) end++;
            if(field>0 && end>field && end-field<3) satellites=Integer.parseInt(nmea.substring(field,end));
        }
        return satellites;
    }

    public void providerStateChanged(LocationProvider from,int state) {}

    public void locationUpdated(LocationProvider from,Location at) {
        synchronized(this) { if(stopped || at==null) return; }
        try { satellites=satellites(at.getExtraInfo("application/X-jsr179-location-nmea"),satellites); }
        catch(RuntimeException ignored) {}
        QualifiedCoordinates c=at.isValid()?at.getQualifiedCoordinates():null;
        if(c==null) { view.searching(this,satellites); return; }
        float metres=c.getHorizontalAccuracy(),speed=at.getSpeed(),course=at.getCourse();
        view.located(this,c.getLatitude(),c.getLongitude(),metres>=0 && metres<99999?(int)metres:0,
            speed>=0 && speed<200?speed:0,course>=0 && course<=360?course:-1);
    }
}
