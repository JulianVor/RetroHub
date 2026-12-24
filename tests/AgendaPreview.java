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
            for(int offset:new int[]{1,6}) {
                String data="M\t202612\t"+offset+"\t24";
                for(int i=1;i<=31;i++)
                    data+=i==22?"\n3\tf18a52,52c2aa\tf18a52\t09:00 Frühstück\t52c2aa\t15:30 Besprechung":
                          i%4==0?"\n1\t52c2aa\t52c2aa\tTermin":"\n0\t";
                Image picture=Image.createImage(240,226);
                new MonthView(null,data,22).draw(picture.getGraphics(),240,226);
                save(picture,"month"+offset);
            }
            String board="B\t16:27\nH\tErfurt, Anger\tok\ttransitous.org\n9\t16:27\t0\tL0\tErfurt, Daberstedt\n"
                +"4\t16:34\t7\tL4\tErfurt, Bindersleben\n9\t16:42\t15\tX\tErfurt, Daberstedt\n"
                +"SEV 51\t17:40\t73\tP\tErfurt, Hauptbahnhof\n9\t17:57\t90\tP\tNord\nH\tHbf\terror\thvv.de";
            for(int page=0;page<2;page++) {
                Image img=Image.createImage(240,226);
                new Departures(null,board,page).draw(img.getGraphics(),240,226);
                save(img,"bus"+page);
            }
            System.out.println("AGENDA_OK");
        } catch(Throwable ex) { ex.printStackTrace(); }
        notifyDestroyed();
    }

    private void render(String service,String mode,String title,String[][] rows) throws Exception {
        if(RetroHub.product(service)==null) throw new Exception("icon");
        Agenda screen=new Agenda(null,service,mode,title,rows,0,rows.length,1,null);
        Image img=Image.createImage(240,226);
        screen.draw(img.getGraphics(),240,226);
        save(img,service);
    }

    private void save(Image img,String service) throws Exception {
        int[] rgb=new int[240*226];
        img.getRGB(rgb,0,240,0,0,240,226);
        BufferedImage out=new BufferedImage(240,226,BufferedImage.TYPE_INT_RGB);
        out.setRGB(0,0,240,226,rgb,0,240);
        ImageIO.write(out,"png",new File("build/preview-"+service+".png"));
    }
}
