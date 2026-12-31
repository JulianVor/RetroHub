import com.nokia.mid.ui.DeviceControl;

/** Lights besides the screen. Only loaded on demand, phones without this interface stay dark. */
final class Lights {
    private Lights() {}

    /** Null if the phone accepted it. */
    static String set(int number,int level) {
        try { DeviceControl.setLights(number,level); return null; }
        catch(IllegalArgumentException unknown) { return "gibt es nicht"; }
        catch(Throwable missing) { return "nicht unterstützt"; }
    }
}
