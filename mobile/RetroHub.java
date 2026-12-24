import java.io.*;
import javax.microedition.io.*;
import javax.microedition.lcdui.*;
import javax.microedition.midlet.MIDlet;
import javax.microedition.rms.RecordStore;

public class RetroHub extends MIDlet implements CommandListener, Runnable {
    private List menu, options;
    private List parent;
    private TextBox edit;
    private Command back = new Command("Zurück", Command.BACK, 1);
    private Command save = new Command("Speichern", Command.OK, 1);
    private final Command openOptions = new Command("Optionen", Command.SCREEN, 1);
    private Command exit = new Command("Ende", Command.EXIT, 1);
    private String base = "https://retrohub.example.org";
    private boolean busy;
    private boolean gettingWeather;
    private Command refresh = new Command("Neu laden", Command.OK, 1);
    private int bytes;
    private String last = "Noch kein Test";

    protected void startApp() {
        if (menu != null) return;
        try { storage(false); } catch (Exception ignored) {}
        menu = new List("RetroHub  /  0.2.11", List.IMPLICIT);
        menu.append("Wetter", sky("Heiter"));
        menu.append("Kalender", product("calendar"));
        menu.append("Aufgaben", product("tasks"));
        menu.addCommand(openOptions);
        parent=menu;
        options=new List("Optionen",List.IMPLICIT);
        options.append("W995 koppeln", icon(0x533489));
        options.append("Verbindung testen", icon(0x02876f));
        options.append("Server einstellen", icon(0x375ccd));
        options.append("Geräteinfo", icon(0xc66717));
        options.append("Statistik", icon(0x883baa));
        options.addCommand(back);
        options.setCommandListener(this);
        menu.addCommand(exit);
        menu.setCommandListener(this);
        show(menu);
    }

    static Image product(String name) {
        try { return Image.createImage("/icons/"+name+".png"); }
        catch(IOException missing) { return null; }
    }

    private Image icon(int color) {
        Image im = Image.createImage(22,22);
        Graphics g = im.getGraphics();
        g.setColor(color);
        g.fillRoundRect(0,0,22,22,8,8);
        g.setColor(0xffffff);
        for (int i=0;i<3;i++) g.fillRect(4+i*5,13-i*4,3,5+i*4);
        return im;
    }

    private void storage(boolean write) throws Exception {
        RecordStore db = RecordStore.openRecordStore("hub",true);
        try {
            if (write) {
                byte[] b = edit.getString().getBytes("UTF-8");
                if (db.getNumRecords()==0) db.addRecord(b,0,b.length);
                else db.setRecord(1,b,0,b.length);
            } else if (db.getNumRecords()>0) base = new String(db.getRecord(1),"UTF-8");
        } finally { db.closeRecordStore(); }
    }

    private void show(Displayable d) { Display.getDisplay(this).setCurrent(d); }

    private void info(String title, String text) {
        Form f = new Form(title);
        f.append(text);
        f.addCommand(back);
        f.setCommandListener(this);
        show(f);
    }

    public void commandAction(Command c, Displayable d) {
        if (c==exit) { notifyDestroyed(); return; }
        if (c==back) { show(d==options ? menu : parent); return; }
        if (busy) return;
        if (c==refresh) {
            busy=true;
            gettingWeather=true;
            info("Wetter","Lade Vorhersage …");
            new Thread(this).start();
            return;
        }
        if (c==save) {
            String s = edit.getString().trim();
            int p = s.startsWith("https://") ? 8 : s.startsWith("http://") ? 7 : 0;
            if (s.endsWith("/")) s=s.substring(0,s.length()-1);
            if (p==0 || s.length()<=p || s.indexOf('/',p)>=0 || s.indexOf('@')>=0
                    || s.indexOf('?')>=0 || s.indexOf('#')>=0 || s.indexOf(' ')>=0) {
                info("Adresse prüfen","Nur http(s)://Host mit optionalem Port");
                return;
            }
            edit.setString(s);
            try { storage(true); base=s; show(options); }
            catch(Exception e) { info("Fehler","Speichern fehlgeschlagen"); }
            return;
        }
        if(d==menu) {
            if(c==openOptions) { show(options); return; }
            parent=menu;
            int choice=menu.getSelectedIndex();
            if(choice==0) weatherView(cache(null), "Gespeichert");
            else openPlanner(choice);
            return;
        }
        if(d!=options) return;
        parent=options;
        switch(options.getSelectedIndex()) {
        case 0:
            openPlanner(3);
            break;
        case 1:
            gettingWeather=false;
            busy=true;
            info("Verbindung","Teste " + base);
            new Thread(this).start();
            break;
        case 2:
            edit = new TextBox("Server ohne Pfad",base,128,TextField.URL);
            edit.addCommand(save);
            edit.addCommand(back);
            edit.setCommandListener(this);
            show(edit);
            break;
        case 3:
            info("Nur lokal",System.getProperty("microedition.platform")+"\n"+
                System.getProperty("microedition.configuration")+"\n"+
                System.getProperty("microedition.profiles")+"\n"+
                menu.getWidth()+" × "+menu.getHeight()+" nutzbar\n"+
                Runtime.getRuntime().freeMemory()/1024+" KB frei im Heap");
            break;
        case 4: info("Diese Sitzung",last+"\nGültige Nutzdaten: "+bytes+" B");
        }
    }

    private PhonePlanner planner;

    private void openPlanner(int choice) {
        if(planner==null) planner=new PhonePlanner(Display.getDisplay(this));
        planner.open(base,choice,parent);
    }

    static boolean valid(byte[] b) throws IOException {
        if (b.length!=22) return false;
        String s=new String(b,"UTF-8");
        if (s.length()!=22 || !s.startsWith("RH1 OK ") || !s.endsWith(" 21C\n")) return false;
        for(int i=7;i<17;i++) if(s.charAt(i)<'0'||s.charAt(i)>'9') return false;
        return true;
    }

    static int probe(String host) throws IOException {
        HttpConnection h=(HttpConnection)Connector.open(host+"/v1/ping",Connector.READ_WRITE,true);
        try {
            if (h.getResponseCode()!=200 || (h.getLength()!=-1 && h.getLength()!=22))
                throw new IOException();
            DataInputStream in=h.openDataInputStream();
            try {
                byte[] b=new byte[22];
                in.readFully(b);
                if (!valid(b) || (h.getLength()==-1 && in.read()!=-1)) throw new IOException();
                return b.length;
            } finally { in.close(); }
        } finally { h.close(); }
    }

    private Image sky(String text) {
        Image im=Image.createImage(26,26);
        Graphics g=im.getGraphics();
        g.setColor(0x227ac6);
        g.fillRect(0,0,26,26);
        g.setColor(0xffcc33);
        if(text.indexOf("Klar")>=0 || text.indexOf("Heiter")>=0)
            g.fillArc(10,2,14,14,0,360);
        g.setColor(0xffffff);
        if(text.indexOf("Klar")<0) {
            g.fillArc(6,6,12,12,0,360);
            g.fillRoundRect(2,11,22,7,6,6);
        }
        if(text.indexOf("regen")>=0 || text.indexOf("Regen")>=0 || text.indexOf("Schnee")>=0)
            for(int i=6;i<24;i+=6) g.drawLine(i,20,i-2,23);
        if(text.indexOf("Gewitter")>=0) {
            g.setColor(0xffcc33);
            g.fillTriangle(10,14,17,14,9,25);
        }
        return im;
    }

    static String decode(byte[] data) throws IOException {
        if(data.length>512) throw new IOException();
        String s=new String(data,"UTF-8");
        int lines=0;
        for(int i=0;i<s.length();i++) {
            char ch=s.charAt(i);
            if(ch=='\n') lines++;
            else if(ch<32 || ch==0xfffd) throw new IOException();
        }
        if(!s.startsWith("W1 ") || lines!=9 || !s.endsWith("\n")) throw new IOException();
        return s.substring(3);
    }

    static byte[] loadWeather(String host) throws IOException {
        HttpConnection h=(HttpConnection)Connector.open(host+"/v1/weather",Connector.READ_WRITE,true);
        try {
            int status=h.getResponseCode();
            if(status==404) return null;
            if(status!=200 || h.getLength()>512) throw new IOException();
            DataInputStream in=h.openDataInputStream();
            try {
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                int ch;
                while((ch=in.read())!=-1) {
                    if(out.size()>=512) throw new IOException();
                    out.write(ch);
                }
                if(h.getLength()>=0 && h.getLength()!=out.size()) throw new IOException();
                return out.toByteArray();
            } finally { in.close(); }
        } finally { h.close(); }
    }

    // A single snapshot tied to the configured server.
    private String cache(String value) {
        try {
            RecordStore db=RecordStore.openRecordStore("forecast",true);
            try {
                if(value!=null) {
                    byte[] data=(base+"\n"+value).getBytes("UTF-8");
                    if(db.getNumRecords()==0) db.addRecord(data,0,data.length);
                    else db.setRecord(1,data,0,data.length);
                    return value;
                }
                if(db.getNumRecords()>0) {
                    String s=new String(db.getRecord(1),"UTF-8");
                    if(s.startsWith(base+"\n")) return s.substring(base.length()+1);
                }
            } finally { db.closeRecordStore(); }
        } catch(Exception ignored) {}
        return null;
    }

    private void weatherView(String data,String state) {
        Displayable f;
        if(data!=null && data.length()>0) {
            try { f=new WeatherCanvas(data,state); }
            catch(IllegalArgumentException ex) { f=new Form("Daten prüfen · Neu laden"); }
        } else {
            Form empty=new Form("Wetter");
            empty.append(state.equals("Gespeichert") ? "Ort im Dashboard wählen, dann Neu laden." : state);
            f=empty;
        }
        f.addCommand(back);
        f.addCommand(refresh);
        f.setCommandListener(this);
        show(f);
    }

    private void updateWeather() {
        String data=null, note;
        int size=0;
        try {
            byte[] raw=loadWeather(base);
            if(raw==null) {
                cache("");
                note="Ort im Dashboard wählen oder Server prüfen.";
            } else {
                data=decode(raw);
                size=raw.length;
                note=cache(data)==null ? "Speichern fehlgeschlagen" : "Stand";
            }
        } catch(Exception e) {
            data=cache(null);
            note=data==null || data.length()==0 ? "Abruf fehlgeschlagen" : "Alter Stand · Abruf fehlgeschlagen";
        }
        final String result=data, state=note;
        final int received=size;
        Display.getDisplay(this).callSerially(new Runnable() {
            public void run() {
                busy=false;
                bytes+=received;
                last="Wetter: "+received+" B";
                if(Display.getDisplay(RetroHub.this).getCurrent()!=menu) weatherView(result,state);
            }
        });
    }

    public void run() {
        if(gettingWeather) { updateWeather(); return; }
        long t=System.currentTimeMillis();
        String result;
        try {
            int n=probe(base);
            bytes+=n;
            result="Testwert: 21 °C\n"+n+" B in "+(System.currentTimeMillis()-t)+" ms";
        } catch(Exception e) { result="Test fehlgeschlagen. Adresse und Netz prüfen."; }
        final String message=result;
        Display.getDisplay(this).callSerially(new Runnable() {
            public void run() {
                last=message;
                busy=false;
                if(Display.getDisplay(RetroHub.this).getCurrent()!=options &&
                   Display.getDisplay(RetroHub.this).getCurrent()!=menu) info("Verbindungstest",last);
            }
        });
    }

    protected void pauseApp() {}
    protected void destroyApp(boolean unconditional) { if(planner!=null) planner.clear(); }
}
