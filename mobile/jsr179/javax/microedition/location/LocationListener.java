package javax.microedition.location;
/** Compile-time signature only. */
public interface LocationListener {
    void locationUpdated(LocationProvider provider,Location location);
    void providerStateChanged(LocationProvider provider,int state);
}
