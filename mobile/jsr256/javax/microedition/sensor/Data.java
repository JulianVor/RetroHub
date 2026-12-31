package javax.microedition.sensor;
/** Compile-time signature only. */
public interface Data {
    ChannelInfo getChannelInfo();
    int[] getIntValues();
    double[] getDoubleValues();
    Object[] getObjectValues();
}
