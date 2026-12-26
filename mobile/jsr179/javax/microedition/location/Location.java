package javax.microedition.location;
/** Compile-time signature only. */
public class Location {
    protected Location() {}
    public String getExtraInfo(String type) { return null; }
    public long getTimestamp() { return 0; }
    public float getSpeed() { return Float.NaN; }
    public float getCourse() { return Float.NaN; }
    public boolean isValid() { return false; }
    public QualifiedCoordinates getQualifiedCoordinates() { return null; }
}
