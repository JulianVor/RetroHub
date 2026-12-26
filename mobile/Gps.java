import javax.microedition.location.*;

/** Listens to JSR-179 updates, which also arrive while there is no fix yet. */
final class Gps implements LocationListener {
    static final int LIMIT=180, GOOD=50, REFINE=8, FRESH=120;
    private final Position owner;
    private boolean cancelled,off;
    private int updates,satellites=-1;
    private String best;
    private int error=Integer.MAX_VALUE;
    String problem;

    Gps(Position owner) { this.owner=owner; }

    synchronized void cancel() { cancelled=true; notifyAll(); }

    public synchronized void providerStateChanged(LocationProvider provider,int state) {
        off=state==LocationProvider.OUT_OF_SERVICE;
        notifyAll();
    }

    public synchronized void locationUpdated(LocationProvider provider,Location at) {
        updates++;
        take(at);
        notifyAll();
    }

    /** Keeps the most accurate fix. */
    private void take(Location at) {
        if(at==null) return;
        try { satellites=satellites(at.getExtraInfo("application/X-jsr179-location-nmea"),satellites); }
        catch(RuntimeException ignored) {}
        QualifiedCoordinates c=at.isValid()?at.getQualifiedCoordinates():null;
        if(c==null) return;
        float metres=c.getHorizontalAccuracy();
        int now=metres>=1 && metres<99999?(int)metres:metres>=0 && metres<1?1:99999;
        if(best!=null && now>=error) return;
        error=now;
        best=scaled(c.getLatitude())+" "+scaled(c.getLongitude())+" "+(now==99999?0:now);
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

    private static int scaled(double degrees) { return (int)Math.floor(degrees*100000+0.5); }

    /** Latitude, longitude and accuracy, or null with a problem text. */
    String find() {
        LocationProvider provider=null;
        owner.progress("Warte auf GPS-Freigabe …");
        try {
            // A fix from the last two minutes answers at once.
            try {
                Location last=LocationProvider.getLastKnownLocation();
                long age=last==null?-1:System.currentTimeMillis()-last.getTimestamp();
                if(age>=0 && age<FRESH*1000L) take(last);
                if(best!=null && error<=GOOD) return best;
                best=null;
                error=Integer.MAX_VALUE;
            } catch(SecurityException denied) { throw denied; }
            catch(RuntimeException ignored) {}
            Criteria wish=new Criteria();
            wish.setHorizontalAccuracy(GOOD);
            provider=LocationProvider.getInstance(wish);
            if(provider==null) provider=LocationProvider.getInstance(null);
            if(provider==null) throw new LocationException();
            provider.setLocationListener(this,1,-1,-1);
            return search(System.currentTimeMillis());
        } catch(LocationException ex) {
            problem="GPS ist nicht bereit. Bitte in den Telefoneinstellungen unter Standort prüfen, ob GPS eingeschaltet ist.";
            return null;
        } finally {
            if(provider!=null) {
                try { provider.setLocationListener(null,-1,-1,-1); } catch(Throwable ignored) {}
                try { provider.reset(); } catch(Throwable ignored) {}
            }
        }
    }

    private String search(long start) {
        int found=-1;
        while(true) {
            int seconds=(int)((System.currentTimeMillis()-start)/1000);
            String text;
            synchronized(this) {
                if(cancelled) return null;
                if(best!=null) {
                    if(found<0) found=seconds;
                    if(error<=GOOD || seconds-found>=REFINE) return best;
                }
                if(seconds>=LIMIT) {
                    problem=updates==0?"Das GPS hat sich in drei Minuten nicht gemeldet. Bitte die Standort-Einstellungen im Telefon prüfen."
                        :"In drei Minuten kein Standort gefunden"+(satellites<0?"":" ("+satellites+" Satelliten sichtbar)")+". Bitte unter freiem Himmel erneut versuchen.";
                    return null;
                }
                text=best!=null?"Standort auf "+error+" m genau, wird verbessert …"
                    :off?"GPS ist gerade nicht verfügbar …"
                    :satellites>=0?"Suche Standort, Satelliten: "+satellites
                    :updates>0?"GPS läuft, suche Satelliten …":"GPS startet …";
            }
            owner.progress(text+"\n"+seconds+" s");
            synchronized(this) {
                try { if(!cancelled) wait(1000); }
                catch(InterruptedException ex) { return null; }
            }
        }
    }
}
