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
            sample+="13:10 14:11 15:11 16:10 17:9 18:8 19:8 20:7 21:7 22:7 23:6 00:6 01:5 02:5 03:5 04:5 05:5 06:6 07:7 08:8 09:9 10:10 11:10 12:11\n";
            extreme+="13:-10 14:-11 15:-11 16:-10 17:-9 18:-8 19:-8 20:-7 21:-7 22:-7 23:-6 00:-6 01:-5 02:-5 03:-5 04:-5 05:-5 06:-6 07:-7 08:-8 09:-9 10:-10 11:-10 12:-11\n";
            render(sample,226,"compact");
            render(sample,260,"weather");
            render(sample,226,"scrolled");
            render(extreme,260,"winter");
            several=new String[]{"Ort A\n"+sample.substring(sample.indexOf('\n')+1),sample,"Bad Musterstadt\n"};
            render(sample,260,"places");
            page=2;
            render(sample,260,"missing");
            several=null;
            System.out.println("PREVIEW_OK");
        } catch(Throwable ex) { ex.printStackTrace(); }
        notifyDestroyed();
    }

    private String[] several;
    private int page=1;

    private void render(String data,int h,String name) throws Exception {
        WeatherCanvas chart=new WeatherCanvas(decode(("W2 "+data).getBytes("UTF-8")),"Gespeichert");
        if(several!=null) chart=new WeatherCanvas(several,"Stand",page);
        Image img=Image.createImage(240,h);
        chart.draw(img.getGraphics(),240,h);
        if(name.equals("scrolled")) {
            for(int i=0;i<5;i++) {
                chart.keyPressed(chart.getKeyCode(javax.microedition.lcdui.Canvas.DOWN));
                chart.draw(img.getGraphics(),240,h);
            }
        }
        int[] rgb=new int[240*h];
        img.getRGB(rgb,0,240,0,0,240,h);
        BufferedImage out=new BufferedImage(240,h,BufferedImage.TYPE_INT_RGB);
        out.setRGB(0,0,240,h,rgb,0,240);
        ImageIO.write(out,"png",new File("build/"+name+".png"));
    }
}
