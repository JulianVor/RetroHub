package javax.microedition.location;
/** Compile-time signature only. */
public abstract class LocationProvider {
    public static final int OUT_OF_SERVICE=3;
    protected LocationProvider() {}
    public static Location getLastKnownLocation() { return null; }
    public static LocationProvider getInstance(Criteria criteria) throws LocationException { return null; }
    public abstract void setLocationListener(LocationListener listener,int interval,int timeout,int maxAge);
    public abstract void reset();
}
