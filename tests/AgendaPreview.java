import javax.microedition.lcdui.Image;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.File;

public class AgendaPreview extends RetroHub {
    public void startApp() {
        super.startApp();
        try {
            ClassLoader.getSystemClassLoader().loadClass("PreviewFonts").getMethod("configure").invoke(null);
            render("calendar","C","Privat",new String[][]{
                {"","24.12. 09:00–09:45","Frühstück mit Jana"},
                {"","24.12. 11:30–12:30","Besprechung"},
                {"","25.12. ganztägig","Weihnachten"},
                {"","26.12. 14:30–16:00","Kaffee bei Oma"},
                {"","27.12. 11:00–12:00","Laufen"}});
            render("tasks","T","Einkauf",new String[][]{
                {"","","Hafermilch"},
                {"","24.12.2026","Geschenke einpacken"},
                {"","","Brötchen und frische Erdbeeren"},
                {"","","Kaffeebohnen"},
                {"","","Blumen"}});
            System.out.println("AGENDA_OK");
        } catch(Throwable ex) { ex.printStackTrace(); }
        notifyDestroyed();
    }

    private void render(String service,String mode,String title,String[][] rows) throws Exception {
        if(RetroHub.product(service)==null) throw new Exception("icon");
        Agenda screen=new Agenda(null,service,mode,title,rows,0,rows.length,1,null);
        Image img=Image.createImage(240,226);
        screen.draw(img.getGraphics(),240,226);
        int[] rgb=new int[240*226];
        img.getRGB(rgb,0,240,0,0,240,226);
        BufferedImage out=new BufferedImage(240,226,BufferedImage.TYPE_INT_RGB);
        out.setRGB(0,0,240,226,rgb,0,240);
        ImageIO.write(out,"png",new File("build/preview-"+service+".png"));
    }
}
