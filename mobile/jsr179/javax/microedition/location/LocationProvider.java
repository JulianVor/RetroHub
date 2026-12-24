package javax.microedition.location;
/** Compile-time signature only. */
public abstract class LocationProvider {
    protected LocationProvider() {}
    public static LocationProvider getInstance(Criteria criteria) throws LocationException { return null; }
    public abstract Location getLocation(int seconds) throws LocationException,InterruptedException;
    public abstract void reset();
}
