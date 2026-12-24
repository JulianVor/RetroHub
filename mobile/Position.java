import javax.microedition.location.*;

/** One GPS fix through JSR-179. Kept apart so phones without that API can still run the app. */
final class Position implements Runnable {
    private final PhonePlanner owner;
    private volatile LocationProvider provider;
    private volatile boolean stopped;

    Position(PhonePlanner owner) { this.owner=owner; }

    void stop() {
        stopped=true;
        // Ends a waiting getLocation call and so the GPS use.
        try { if(provider!=null) provider.reset(); }
        catch(Throwable ignored) {}
    }

    public void run() {
        String place=null,error=null;
        try {
            if(System.getProperty("microedition.location.version")==null)
                error="Dieses Gerät bietet Apps kein GPS an.";
            else {
                place=find();
                if(place==null) error="Kein GPS-Signal. Unter freiem Himmel erneut versuchen.";
            }
        } catch(SecurityException ex) { error="Zugriff auf den Standort wurde nicht erlaubt."; }
        catch(LocationException ex) { error="Kein GPS-Signal. GPS in den Telefoneinstellungen prüfen und unter freiem Himmel erneut versuchen."; }
        catch(Throwable ex) { error="Standort nicht verfügbar."; }
        if(!stopped) owner.located(this,place,error);
    }

    private String find() throws LocationException,InterruptedException {
        Criteria wish=new Criteria();
        wish.setHorizontalAccuracy(50);
        provider=LocationProvider.getInstance(wish);
        if(provider==null) provider=LocationProvider.getInstance(null);
        if(provider==null) throw new LocationException();
        String best=null;
        int error=Integer.MAX_VALUE;
        // The first fix is often rough. Two short retries improve it.
        for(int n=0;n<3 && !stopped && error>30;n++) {
            Location at;
            try { at=provider.getLocation(n==0?110:8); }
            catch(LocationException ex) { if(best==null) throw ex; break; }
            QualifiedCoordinates c=at==null || !at.isValid()?null:at.getQualifiedCoordinates();
            if(c==null) continue;
            float metres=c.getHorizontalAccuracy();
            int now=metres>=1 && metres<99999?(int)metres:metres>=0 && metres<1?1:99999;
            if(best!=null && now>=error) continue;
            error=now;
            best=scaled(c.getLatitude())+" "+scaled(c.getLongitude())+" "+(now==99999?0:now);
        }
        return best;
    }

    private static int scaled(double degrees) {
        return (int)Math.floor(degrees*100000+0.5);
    }
}
