import javax.microedition.lcdui.Image;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.File;

public class WeatherPreview extends RetroHub {
    public void startApp() {
        super.startApp();
        try {
            ClassLoader.getSystemClassLoader().loadClass("PreviewFonts").getMethod("configure").invoke(null);
            String sample="Musterstadt\n24.12.2026 12:15\n10 °C · Bedeckt\n18 km/h · 0,0 mm\n"+
                "Do 8/10° Regen 98%\nFr 9/12° Regen 90%\nSa 10/12° Bedeckt 1%\n"+
                "So 4/10° Bedeckt 50%\nMo 4/8° Regen 80%\n";
            String extreme="Sehr langer Ortsname mit mehreren Ortsteilen\n24.12.2026 12:15\n-10 °C · Eisregen\n118 km/h · 10,0 mm\n"+
                "Do -18/-10° Schnee 100%\nFr -9/12° Gewitter 90%\nSa -10/12° Heiter 1%\n"+
                "So 4/10° Klar 50%\nMo 4/8° Nebel –\n";
            render(sample,226,"compact");
            render(sample,260,"weather");
            render(extreme,260,"winter");
            javax.microedition.lcdui.Display display=javax.microedition.lcdui.Display.getDisplay(this);
            PlannerDemo demo=new PlannerDemo(display,display.getCurrent());
            demo.open(true);
            demo.open(false);
            javax.microedition.lcdui.List lists=(javax.microedition.lcdui.List)field(demo,"groups");
            if(lists.size()!=3) throw new Exception("lists");
            lists.setSelectedIndex(1,true);
            demo.commandAction(javax.microedition.lcdui.List.SELECT_COMMAND,lists);
            javax.microedition.lcdui.List tasks=(javax.microedition.lcdui.List)field(demo,"items");
            if(!tasks.getString(0).endsWith("Fahrrad prüfen")) throw new Exception("wrong list");
            demo.commandAction(javax.microedition.lcdui.List.SELECT_COMMAND,tasks);
            demo.commandAction((javax.microedition.lcdui.Command)field(demo,"done"),null);
            if(!((boolean[][])field(demo,"checked"))[1][0]) throw new Exception("completion");
            System.out.println("PREVIEW_OK");
        } catch(Throwable ex) { ex.printStackTrace(); }
        notifyDestroyed();
    }

    private Object field(Object demo,String name) throws Exception {
        java.lang.reflect.Field field=demo.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(demo);
    }

    private void render(String data,int h,String name) throws Exception {
        WeatherCanvas chart=new WeatherCanvas(decode(("W1 "+data).getBytes("UTF-8")),"Gespeichert");
        Image img=Image.createImage(240,h);
        chart.draw(img.getGraphics(),240,h);
        int[] rgb=new int[240*h];
        img.getRGB(rgb,0,240,0,0,240,h);
        BufferedImage out=new BufferedImage(240,h,BufferedImage.TYPE_INT_RGB);
        out.setRGB(0,0,240,h,rgb,0,240);
        ImageIO.write(out,"png",new File("build/"+name+".png"));
    }
}
