/** One GPS search. Only Gps touches JSR-179, so phones without that API can still run the app. */
final class Position implements Runnable {
    private final PhonePlanner owner;
    private Gps gps;
    private boolean stopped;

    Position(PhonePlanner owner) { this.owner=owner; }

    /** Returns at once. The search thread switches GPS off. */
    synchronized void stop() {
        stopped=true;
        if(gps!=null) gps.cancel();
    }

    void progress(String text) { owner.progress(this,text); }

    public void run() {
        String place=null,error=null;
        try {
            if(System.getProperty("microedition.location.version")==null) error="Dieses Gerät bietet Apps kein GPS an.";
            else {
                synchronized(this) {
                    if(stopped) return;
                    gps=new Gps(this);
                }
                place=gps.find();
                if(place==null) error=gps.problem;
            }
        } catch(SecurityException ex) { error="Zugriff auf den Standort wurde nicht erlaubt."; }
        catch(Throwable ex) { error="Standort nicht verfügbar ("+ex.getClass().getName()+")."; }
        owner.located(this,place,error);
    }
}
