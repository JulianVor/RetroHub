package javax.microedition.location;

/** Fake GPS for the emulator: one invalid, one rough and one good fix. */
public class LocationProvider {
    public static int calls;
    public static boolean blocked;
    private boolean cancelled;

    public static LocationProvider getInstance(Criteria criteria) {
        return criteria==null?new LocationProvider():null;
    }

    public synchronized Location getLocation(int seconds) throws InterruptedException {
        while(blocked && !cancelled) wait();
        if(cancelled) throw new InterruptedException();
        final int n=calls++;
        return new Location() {
            public boolean isValid() { return n>0; }
            public QualifiedCoordinates getQualifiedCoordinates() {
                return new QualifiedCoordinates(0,0,0,0,0) {
                    public double getLatitude() { return n==1?53:53.458771; }
                    public double getLongitude() { return -9.956549; }
                    public float getHorizontalAccuracy() { return n==1?400:12.7f; }
                };
            }
        };
    }

    public synchronized void reset() { cancelled=true; notifyAll(); }
}
