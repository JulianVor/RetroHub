package javax.microedition.location;

/** Fake GPS for the emulator: searching while blocked, then one rough and one good fix. */
public class LocationProvider {
    public static final int OUT_OF_SERVICE=3;
    public static volatile boolean blocked,active;
    private volatile LocationListener listener;

    public static LocationProvider getInstance(Criteria criteria) { return criteria==null?new LocationProvider():null; }

    public static Location getLastKnownLocation() { return at(1,1,0); }

    private static Location at(final double latitude,final float accuracy,final int satellites) {
        return new Location() {
            public boolean isValid() { return accuracy>0; }
            public String getExtraInfo(String type) {
                return satellites==0?null:"$GPGGA,1\r\n$GPGSV,2,1,0"+satellites+",01,40\r\n$GPGSV,2,2,0"+satellites+"*7F";
            }
            public QualifiedCoordinates getQualifiedCoordinates() {
                return new QualifiedCoordinates(0,0,0,0,0) {
                    public double getLatitude() { return latitude; }
                    public double getLongitude() { return -9.956549; }
                    public float getHorizontalAccuracy() { return accuracy; }
                };
            }
        };
    }

    public void setLocationListener(final LocationListener wanted,int interval,int timeout,int maxAge) {
        listener=wanted;
        active=wanted!=null;
        if(wanted==null) return;
        new Thread() {
            public void run() {
                try {
                    for(int n=0;listener==wanted;n++) {
                        Thread.sleep(150);
                        wanted.locationUpdated(LocationProvider.this,
                            blocked?at(0,0,n<8?0:7):n==0?at(53,400,7):at(53.458771,12.7f,7));
                    }
                } catch(InterruptedException ignored) {}
            }
        }.start();
    }

    public void reset() {}
}
