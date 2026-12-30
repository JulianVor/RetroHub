package javax.microedition.sensor;
/** Compile-time signature only. */
public interface SensorConnection extends javax.microedition.io.Connection {
    Data[] getData(int count) throws java.io.IOException;
}
