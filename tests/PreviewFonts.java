// Desktop-only font approximation for the headless emulator.
public class PreviewFonts {
    public static void configure() {
        org.microemu.device.j2se.J2SEFontManager fonts=(org.microemu.device.j2se.J2SEFontManager)
            org.microemu.device.DeviceFactory.getDevice().getFontManager();
        for(String style:new String[]{"plain","bold"}) {
            fonts.setFont("system",style,"small",fonts.createSystemFont("Arial",style,13,true));
            fonts.setFont("system",style,"large",fonts.createSystemFont("Arial",style,26,true));
        }
        fonts.setAntialiasing(true);
    }
}
