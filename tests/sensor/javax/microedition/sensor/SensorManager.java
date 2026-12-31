package javax.microedition.sensor;

/** Fake acceleration sensor. The test sets the values in thousandths of gravity. */
public final class SensorManager {
    public static volatile int x,y=1000,z;
    public static volatile boolean open,denied;
    public static volatile int reads;

    public static SensorInfo[] findSensors(String quantity,String context) {
        return new SensorInfo[]{new SensorInfo() { public String getUrl() { return "sensor:acceleration"; }
            public String getQuantity() { return "acceleration"; }
            public boolean isAvailable() { return true; } }};
    }
}
