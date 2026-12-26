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
            render("contacts","K","Kontakte",new String[][]{
                {"0","+49 170 1234567","Anna Beispiel"},
                {"1","040 123456","Bäckerei Muster"},
                {"2","carl@example.org","Carl Test"},
                {"3","","Dora"}});
            render("near","N","Umkreis 100 m (±12 m)",new String[][]{
                {"0","12 m · Bus","Eißendorfer Pferdeweg (Nord)"},
                {"1","64 m · Bus","An der Eiche"},
                {"2","91 m · Bus, S-Bahn","Harburg Rathaus"}});
            String chat="G\t0\t0\t2\nQWie lange braucht das Licht von der Sonne bis zur Erde?\nARund 8 Minuten und 20 Sekunden.\nA\n"
                +"ADie Sonne ist im Mittel 150 Millionen Kilometer entfernt, und Licht legt pro Sekunde etwa 300.000 Kilometer zurück. "
                +"Du siehst die Sonne also immer so, wie sie vor gut acht Minuten aussah.\nADonaudampfschifffahrtsgesellschaftskapitänsmütze";
            String[] states={chat,"G\t0\t0\t0","G\t0\t0\t1\nQHallo\nEDein ChatGPT-Limit ist erreicht."};
            for(int i=0;i<3;i++) {
                Image img=Image.createImage(240,226);
                new Chat(null,states[i],false).draw(img.getGraphics(),240,226);
                save(img,"chat"+i);
            }
            if(RetroHub.product("chatgpt")==null) throw new Exception("icon");
            for(int offset:new int[]{1,6}) {
                String data="M\t202612\t"+offset+"\t24";
                for(int i=1;i<=31;i++)
                    data+=i==22?"\n3\tf18a52,52c2aa\tf18a52\t09:00 Frühstück\t52c2aa\t15:30 Besprechung":
                          i%4==0?"\n1\t52c2aa\t52c2aa\tTermin":"\n0\t";
                Image picture=Image.createImage(240,226);
                new MonthView(null,data,22).draw(picture.getGraphics(),240,226);
                save(picture,"month"+offset);
            }
            String board="B\t16:27\nH\tEißendorfer Pferdeweg (Nord)\tok\thvv.de\n"
                +"141\t16:27\t0\tL0\tS Neugraben\te2001a,ffffff,h\n146\t16:34\t7\tL4\tAIRBUS\te2001a,ffffff,h\n"
                +"641\t16:42\t15\tP\tS Harburg Rathaus\t000000,ffffff,h\nX30\t16:50\t23\tX\tBergedorf\t1a9628,ffffff,h\n"
                +"H\tLandungsbrücken\tok\thvv.de\nU3\t16:30\t3\tL0\tBarmbek\tffdd00,000000,r\nS3\t16:32\t5\tL2\tPinneberg\t622181,ffffff,p\n"
                +"62\t16:45\t18\tP\tFinkenwerder\t009dd1,ffffff,f\nSEV 9\t17:45\t78\tP\tErfurt, Hauptbahnhof\t";
            for(int page=0;page<2;page++) {
                Image img=Image.createImage(240,226);
                new Departures(null,board,page).draw(img.getGraphics(),240,226);
                save(img,"bus"+page);
            }
            java.util.Vector tracks=new java.util.Vector();
            String[] names={"#377 Unterwegs im Norden","#376 Flos verfluchte Flöte (aus Bagdad)","#375 Der gepulste Doppler"};
            for(int i=0;i<3;i++) {
                PodcastFiles.Track t=new PodcastFiles.Track();
                t.title=names[i]; t.date="12.10.26"; t.seconds=i==0?0:i==1?813:-1;
                File art=new File("build/brainpain"+i+".png");
                if(art.isFile()) {
                    byte[] raw=java.nio.file.Files.readAllBytes(art.toPath());
                    t.image=Image.createImage(raw,0,raw.length);
                }
                tracks.addElement(t);
            }
            Image canvas=Image.createImage(240,226);
            new PodcastView(null,"Brainpain",tracks,0,377,1,true).draw(canvas.getGraphics(),240,226);
            save(canvas,"podcasts");
            PodcastFiles.Track sample=(PodcastFiles.Track)tracks.elementAt(1);
            sample.show="Brainpain";
            String[][] root={{"","Weiterhören","2 angefangen"},{"","Downloads","6 offline"},{"","Abos","Folgen entdecken"}};
            String[][] shows={{"","Brainpain","17"},{"","Gemischtes Hack","4"}};
            for(int i=0;i<=6;i++) {
                PodcastPanel panel=new PodcastPanel(null,i,i==5?null:sample,i==0?root:i==1?shows:null,0);
                if(i==PodcastPanel.SHOWS) {
                    for(int j=0;j<2;j++) {
                        File art=new File(j==0?"build/brainpain-show.png":"build/hack-show.png");
                        if(art.isFile()) {
                            byte[] bytes=java.nio.file.Files.readAllBytes(art.toPath());
                            panel.covers[j].image=Image.createImage(bytes,0,bytes.length);
                        }
                    }
                }
                panel.active=true;
                panel.note=i==4?"32 / 64 MB":"Abos synchronisieren …";
                if(i==3) panel.update(813,4317);
                if(i==4) panel.update(50,100);
                panel.draw(canvas.getGraphics(),240,226);
                save(canvas,"pod"+i);
            }
            homePreview(canvas);
            System.out.println("AGENDA_OK");
        } catch(Throwable ex) { ex.printStackTrace(); }
        notifyDestroyed();
    }

    private void homePreview(Image canvas) throws Exception {
        java.lang.reflect.Field field=RetroHub.class.getDeclaredField("menu");
        field.setAccessible(true);
        HomeScreen screen=new HomeScreen(this,(javax.microedition.lcdui.List)field.get(this));
        screen.weather("Hamburg\n24.12.2026 12:15\n10 °C · Regen\n");
        screen.update(1,"17:30 Abendessen","17:30");
        screen.update(2,"4 offen · Einkauf","4 offen");
        screen.summary("B\t14:28\nH\tHeimfeld\tok\nS3\t14:31\t3\tP\tStade");
        screen.update(7,"Brainpain · 13:33","13:33");
        for(int i=0;i<4;i++) {
            screen.select(i,1);
            screen.draw(canvas.getGraphics(),240,226);
            save(canvas,"home"+i);
        }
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
