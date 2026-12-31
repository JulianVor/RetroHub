import javax.microedition.sensor.*;

/** All sensors the phone knows, with a mark for those in use. Only loaded by the device test. */
final class Probe {
    private Probe() {}

    static String sensors() {
        try {
            SensorInfo[] all=SensorManager.findSensors(null,null);
            String out="";
            for(int i=0;i<all.length;i++) out+=(i>0?", ":"")+all[i].getQuantity()+(all[i].isAvailable()?"":" (aus)");
            return out;
        } catch(Throwable missing) { return "keine"; }
    }
}
