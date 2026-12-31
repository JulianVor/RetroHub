package javax.microedition.sensor;

/** Fake acceleration sensor. The test sets the values in thousandths of gravity. */
public final class SensorManager {
    public static volatile int x,y=1000,z;
    public static volatile boolean open,denied;
    public static volatile int reads;
    /** Connected headphones. */
    public static volatile int plugged;
    public static volatile boolean plugOpen;

    public static SensorInfo[] findSensors(String quantity,String context) {
        SensorInfo plug=new SensorInfo() {
            public String getUrl() { return "sensor:handsfree_presence"; }
            public String getQuantity() { return "com.sonyericsson.io.sensor.handsfree_presence"; }
            public boolean isAvailable() { return true; } };
        SensorInfo tilt=new SensorInfo() { public String getUrl() { return "sensor:acceleration"; }
            public String getQuantity() { return "acceleration"; }
            public boolean isAvailable() { return true; } };
        return quantity==null?new SensorInfo[]{tilt,plug}:new SensorInfo[]{tilt};
    }
}
