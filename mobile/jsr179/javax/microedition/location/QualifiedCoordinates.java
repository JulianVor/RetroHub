package javax.microedition.location;
/** Compile-time signature only. */
public class QualifiedCoordinates extends Coordinates {
    public QualifiedCoordinates(double latitude,double longitude,float altitude,float horizontal,float vertical) {
        super(latitude,longitude,altitude);
    }
    public float getHorizontalAccuracy() { return 0; }
}
