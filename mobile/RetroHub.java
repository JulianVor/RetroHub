import java.io.*;
import javax.microedition.io.*;
import javax.microedition.lcdui.*;
import javax.microedition.midlet.MIDlet;
import javax.microedition.rms.RecordStore;

public class RetroHub extends MIDlet implements CommandListener, Runnable {
    static final String VERSION="0.27.2";
    private List menu,options,layouts,previews;
    private volatile boolean previewAllowed;
    private Displayable parent;
    private HomeScreen home;
    // On a Canvas the W995 puts OK on the left key and SCREEN on the middle one. Lists open with the middle key by themselves.
    private final Command openApp=new Command("Öffnen",Command.SCREEN,1);
    private final Command homeOptions=new Command("Optionen",Command.OK,1);
    private TextBox edit;
    private Command back = new Command("Zurück", Command.BACK, 1);
    private Command save = new Command("Speichern", Command.OK, 1);
    private final Command openOptions = new Command("Optionen", Command.SCREEN, 1);
    private final Command quit=new Command("Beenden",Command.OK,1);
    private final Command minimize=new Command("Minimieren",Command.SCREEN,1);
    private Command exit = new Command("Ende", Command.EXIT, 1);
    private String base = "https://retrohub.example.org";
    private boolean busy;
    private boolean gettingWeather;
    private boolean autoStart=true;
    private volatile boolean stopped;
    private volatile boolean startupWeather;
    private Displayable weatherScreen;
    private Command refresh = new Command("Neu laden", Command.OK, 1);
    private int bytes;
    private String last = "Noch kein Test";

    static RetroHub app;
    static final Downloads downloads=new Downloads();

    protected void startApp() {
        app=this;
        if (menu != null) return;
        try { storage(false); } catch (Exception ignored) {}
        List catalog = new List("RetroHub  /  "+VERSION, List.IMPLICIT);
        catalog.append("Wetter", sky("Heiter"));
        catalog.append("Kalender", product("calendar"));
        catalog.append("Aufgaben", product("tasks"));
        catalog.append("Abfahrten", Departures.icon());
        catalog.append("Kontakte", product("contacts"));
        catalog.append("ChatGPT", product("chatgpt"));
        catalog.append("Fotos", product("photos"));
        catalog.append("Podcasts", Podcasts.icon());
        catalog.append("Karten", Maps.icon());
        home=new HomeScreen(this,catalog);
        menu=new List(catalog.getTitle(),List.IMPLICIT);
        for(int i=0;i<catalog.size();i++) menu.append(catalog.getString(i),catalog.getImage(i));
        menu.addCommand(openOptions);
        home.weather(cache(null));
        home.addCommand(openApp);
        home.addCommand(homeOptions);
        home.addCommand(exit);
        home.setCommandListener(this);
        layouts=new List("Hauptmenü",List.IMPLICIT);
        for(int i=0;i<HomeScreen.STYLES.length;i++) layouts.append(HomeScreen.STYLES[i],null);
        layouts.addCommand(back);
        layouts.setCommandListener(this);
        previews=new List("Menüvorschau",List.IMPLICIT);
        for(int i=0;i<HomeScreen.PREVIEWS.length;i++) previews.append(HomeScreen.PREVIEWS[i],null);
        previews.addCommand(back);
        previews.setCommandListener(this);
        options=new List("Optionen",List.IMPLICIT);
        options.append("W995 koppeln", icon(0x533489));
        options.append("Verbindung testen", icon(0x02876f));
        options.append("Server einstellen", icon(0x375ccd));
        options.append("Geräteinfo", icon(0xc66717));
        options.append("Statistik", icon(0x883baa));
        try { preference(false); } catch(Exception ignored) {}
        options.append(startLabel(),icon(0x146c83));
        options.append("Hauptmenü",icon(0x6145ba));
        options.append("Menüvorschau",icon(0x326280));
        options.append("App-Menü laden",icon(0x167d70));
        options.append("Download-Center",icon(0x167653));
        restoreMenu();
        parent=launcher();
        options.addCommand(back);
        options.setCommandListener(this);
        menu.addCommand(exit);
        menu.setCommandListener(this);
        show(parent);
        loadPodcast(base);
        if(autoStart && !base.equals("https://retrohub.example.org")) {
            planner=new PhonePlanner(Display.getDisplay(this));
            final DeviceLink saved=planner.startup(base);
            if(saved!=null) startRefresh(saved,base);
        }
    }

    private String startLabel() {
        return "Startabruf: "+(autoStart?"Ein":"Aus");
    }

    private void preference(boolean write) throws Exception {
        RecordStore db=RecordStore.openRecordStore("rh-start",true);
        try {
            if(write) {
                byte[] b={(byte)(autoStart?1:0),(byte)home.style,(byte)home.preview};
                if(db.getNumRecords()==0) db.addRecord(b,0,b.length);
                else db.setRecord(1,b,0,b.length);
            } else if(db.getNumRecords()>0) {
                byte[] b=db.getRecord(1);
                autoStart=b[0]!=0;
                if(b.length>1 && b[1]>=0 && b[1]<HomeScreen.STYLES.length) home.select(b[1],0);
                if(b.length>2 && b[2]>=0 && b[2]<HomeScreen.PREVIEWS.length) home.preview=b[2];
            }
        } finally { db.closeRecordStore(); }
    }

    private void loadPodcast(final String host) {
        if(home.preview==0) return;
        new Thread(new Runnable() {
            public void run() {
                try {
                    PodcastFiles files=new PodcastFiles(host);
                    files.load();
                    final PodcastFiles.Track t=files.recent();
                    if(t==null) return;
                    byte[] data=PodcastFiles.cover(t,null);
                    if(data!=null) t.image=Image.createImage(data,0,data.length);
                    Display.getDisplay(RetroHub.this).callSerially(new Runnable() {
                        public void run() {
                            if(!stopped && base.equals(host) && home.preview!=0 && plannerUntouched) home.podcast(t);
                        }
                    });
                } catch(Exception ignored) {}
            }
        }).start();
    }

    private boolean plannerUntouched=true;

    private void loadSummaries(DeviceLink saved) {
        String[] commands={"quick month 0","quick open tasks","bus 2"};
        for(int i=0;i<commands.length;i++) {
            try {
                final String data;
                synchronized(saved) {
                    if(stopped || !previewAllowed) return;
                    data=saved.send(commands[i]);
                }
                Display.getDisplay(RetroHub.this).callSerially(new Runnable() {
                    public void run() { if(previewAllowed && !stopped) home.summary(data); }
                });
            } catch(Exception ignored) {}
        }
    }

    private int menuRequest;

    private void restoreMenu() {
        String value=HomeScreen.DEFAULT;
        try {
            RecordStore db=RecordStore.openRecordStore("rh-menu",false);
            try {
                String saved=new String(db.getRecord(1),"UTF-8");
                if(saved.startsWith(base+"\n")) value=saved.substring(base.length()+1);
            } finally { db.closeRecordStore(); }
        } catch(Exception ignored) {}
        home.arrange(HomeScreen.validOrder(value)?value:HomeScreen.DEFAULT,menu,false);
    }

    private void fetchMenu(DeviceLink link,final String host,final int request,final boolean manual) {
        String value=null;
        try {
            String reply=link.send("menu");
            if(reply.startsWith("MENU ") && HomeScreen.validOrder(reply.substring(5))) value=reply.substring(5);
        } catch(Exception ignored) {}
        final String result=value;
        Display.getDisplay(this).callSerially(new Runnable() {
            public void run() {
                if(stopped || request!=menuRequest || !host.equals(base)) return;
                String message="Abruf fehlgeschlagen. Server und Kopplung prüfen.";
                if(result!=null) {
                    home.arrange(result,menu,manual || !plannerUntouched);
                    try {
                        RecordStore db=RecordStore.openRecordStore("rh-menu",true);
                        try {
                            String config=host+"\n"+result;
                            byte[] data=config.getBytes("UTF-8");
                            if(db.getNumRecords()==0) db.addRecord(data,0,data.length);
                            else if(!config.equals(new String(db.getRecord(1),"UTF-8"))) db.setRecord(1,data,0,data.length);
                        } finally { db.closeRecordStore(); }
                        message="App-Menü aktualisiert.";
                    } catch(Exception e) { message="Nur für diese Sitzung übernommen."; }
                }
                if(manual) {
                    busy=false;
                    if(Display.getDisplay(RetroHub.this).getCurrent()!=options) info("Hauptmenü",message);
                }
            }
        });
    }

    private void reloadMenu() {
        if(planner==null) planner=new PhonePlanner(Display.getDisplay(this));
        final DeviceLink link=planner.weather(base);
        if(link==null) { info("Hauptmenü","Zuerst W995 koppeln."); return; }
        final int request=++menuRequest;
        final String host=base;
        busy=true;
        info("Hauptmenü","App-Menü wird geladen …");
        new Thread(new Runnable() {
            public void run() { fetchMenu(link,host,request,true); }
        }).start();
    }

    private void startRefresh(final DeviceLink saved,final String host) {
        final int request=++menuRequest;
        previewAllowed=home.preview!=0 && home.style!=HomeScreen.CLASSIC;
        startupWeather=true;
        new Thread(new Runnable() {
            public void run() {
                final String value;
                final int size;
                try {
                    if(stopped || !saved.warmIfFirst() || stopped || !startupWeather) return;
                    fetchMenu(saved,host,request,false);
                    byte[] data=loadWeather(host,saved);
                    value=data==null?"":checked(data);
                    size=data==null?0:data.length;
                } catch(Exception ignored) { loadSummaries(saved); return; }
                Display.getDisplay(RetroHub.this).callSerially(new Runnable() {
                    public void run() {
                        if(stopped || !startupWeather || !base.equals(host) || !autoStart) return;
                        boolean stored=cache(value)!=null;
                        home.weather(value);
                        bytes+=size;
                        if(weatherScreen!=null && Display.getDisplay(RetroHub.this).getCurrent()==weatherScreen)
                            weatherView(value,size==0?"Ort im Dashboard wählen.":stored?"Stand":"Ungesichert");
                    }
                });
                loadSummaries(saved);
            }
        }).start();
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

    private Displayable launcher() {
        return home.style==HomeScreen.CLASSIC?(Displayable)menu:home;
    }

    void launch() { commandAction(openApp,home); }

    void frame(final boolean lastFrame) {
        Display.getDisplay(this).callSerially(new Runnable() {
            public void run() { if(!stopped) home.frame(lastFrame); }
        });
    }

    public void commandAction(Command c, Displayable d) {
        if(c==exit && downloads.pending()>0) {
            Form warn=new Form("Downloads laufen");
            warn.append("Beim Beenden werden offene Downloads abgebrochen. Zum Weiterladen minimieren.");
            warn.addCommand(quit); warn.addCommand(minimize); warn.addCommand(back);
            warn.setCommandListener(this);
            parent=d;
            show(warn);
            return;
        }
        if(c==minimize) { show(parent); Display.getDisplay(this).setCurrent(null); return; }
        if(c==exit || c==quit) { destroyApp(true); notifyDestroyed(); return; }
        if (c==back) { show(d==options ? launcher() : (d==layouts || d==previews) ? options : parent); return; }
        if (busy) return;
        if (c==refresh) {
            startupWeather=false;
            busy=true;
            gettingWeather=true;
            if(planner==null) planner=new PhonePlanner(Display.getDisplay(this));
            weatherLink=planner.weather(base);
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
            try { storage(true); startupWeather=false; base=s; menuRequest++; restoreMenu(); previewAllowed=false; home.reset(); home.weather(cache(null)); show(options); }
            catch(Exception e) { info("Fehler","Speichern fehlgeschlagen"); }
            return;
        }
        if(d==previews) {
            int old=home.preview;
            home.preview=previews.getSelectedIndex();
            try {
                preference(true);
                previewAllowed=false;
                home.reset();
                home.weather(cache(null));
                show(options);
            } catch(Exception failure) {
                home.preview=old;
                info("Vorschau","Speichern fehlgeschlagen.");
            }
            return;
        }
        if(d==layouts) {
            int old=home.style,selection=old==HomeScreen.CLASSIC?home.appAt(menu.getSelectedIndex()):home.index;
            home.select(layouts.getSelectedIndex(),selection);
            try {
                preference(true);
                menu.setSelectedIndex(home.slot(),true);
                parent=launcher();
                show(parent);
            } catch(Exception failure) {
                home.select(old,selection);
                info("Hauptmenü","Speichern fehlgeschlagen.");
            }
            return;
        }
        if(d==menu || d==home) {
            if(c==openOptions || c==homeOptions) { show(options); return; }
            parent=d;
            int choice=d==home?home.index:home.appAt(menu.getSelectedIndex());
            if(choice==0) weatherView(cache(null), "Gespeichert");
            else openPlanner(choice);
            return;
        }
        if(d!=options) return;
        parent=options;
        switch(options.getSelectedIndex()) {
        case 0:
            openPlanner(PhonePlanner.PAIR);
            break;
        case 1:
            gettingWeather=false;
            busy=true;
            info("Verbindung","Teste " + base);
            new Thread(this).start();
            break;
        case 2:
            if(downloads.pending()>0) { info("Downloads","Vor dem Serverwechsel Downloads beenden."); return; }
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
                launcher().getWidth()+" × "+launcher().getHeight()+" nutzbar\n"+
                Runtime.getRuntime().freeMemory()/1024+" KB frei im Heap");
            break;
        case 4: info("Diese Sitzung",last+"\nGültige Nutzdaten: "+bytes+" B"); break;
        case 9:
            downloads.open(Display.getDisplay(this),options,null,null);
            break;
        case 8:
            reloadMenu();
            break;
        case 7:
            previews.setSelectedIndex(home.preview,true);
            show(previews);
            break;
        case 6:
            layouts.setSelectedIndex(home.style,true);
            show(layouts);
            break;
        case 5:
            autoStart=!autoStart;
            try {
                preference(true);
                options.set(5,startLabel(),options.getImage(5));
                info("Startabruf",autoStart?"Ab dem nächsten Start einmal automatisch laden.":"Ab dem nächsten Start nur bei Bedarf laden.");
            } catch(Exception ex) {
                autoStart=!autoStart;
                info("Startabruf","Speichern fehlgeschlagen.");
            }
        }
    }

    private PhonePlanner planner;

    private void openPlanner(int choice) {
        // Foreground navigation owns the server's current calendar/task view from now on.
        previewAllowed=false;
        plannerUntouched=false;
        if(choice==PhonePlanner.PAIR) { home.reset(); home.weather(cache(null)); }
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

    Image sky(String text) {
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
        if(!s.endsWith("\n")) throw new IOException();
        if(s.startsWith("W2 ") && lines==10) {
            try { WeatherCanvas.trend(s.substring(3)); }
            catch(RuntimeException bad) { throw new IOException(); }
        } else if(!s.startsWith("W1 ") || lines!=9) throw new IOException();
        return s.substring(3);
    }

    /** All places of one answer, without their format marks. The mark of a place without data is W0. */
    static String[] places(String s) throws IOException {
        // Saved by an app before 0.9.0.
        if(!marked(s,0)) return new String[]{s};
        java.util.Vector out=new java.util.Vector();
        int start=0;
        while(start<s.length()) {
            int end=s.indexOf('\n',start)+1;
            if(end==0) throw new IOException();
            while(end<s.length() && !marked(s,end)) {
                end=s.indexOf('\n',end)+1;
                if(end==0) throw new IOException();
            }
            String one=s.substring(start,end);
            if(one.startsWith("W0 ") && one.length()>4 && one.indexOf('\n')==one.length()-1) out.addElement(one.substring(3));
            else out.addElement(decode(one.getBytes("UTF-8")));
            start=end;
        }
        String[] all=new String[out.size()];
        out.copyInto(all);
        return all;
    }

    private static boolean marked(String s,int at) {
        return s.length()>at+3 && s.charAt(at)=='W' && s.charAt(at+1)>='0' && s.charAt(at+1)<='2' && s.charAt(at+2)==' ';
    }

    private static String checked(byte[] data) throws IOException {
        String s=new String(data,"UTF-8");
        if(!marked(s,0)) throw new IOException();
        places(s);
        return s;
    }

    private DeviceLink weatherLink;
    private int place;

    /** Paired devices use the encrypted channel, the LAN test works without pairing. */
    static byte[] loadWeather(String host,DeviceLink link) throws Exception {
        if(link==null) return loadWeather(host);
        String reply=link.send("weather all");
        if(reply.equals("NOPLACE")) return null;
        if(!reply.startsWith("W")) throw new IOException();
        return reply.getBytes("UTF-8");
    }

    private static final int LIMIT=4096;

    static byte[] loadWeather(String host) throws IOException {
        HttpConnection h=(HttpConnection)Connector.open(host+"/v1/weather",Connector.READ_WRITE,true);
        try {
            h.setRequestProperty("X-RetroHub-Weather","3");
            int status=h.getResponseCode();
            if(status==404) return null;
            if(status!=200 || h.getLength()>LIMIT) throw new IOException();
            DataInputStream in=h.openDataInputStream();
            try {
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                int ch;
                while((ch=in.read())!=-1) {
                    if(out.size()>=LIMIT) throw new IOException();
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
        if(weatherScreen instanceof WeatherCanvas) place=((WeatherCanvas)weatherScreen).page();
        if(data!=null && data.length()>0) {
            try { f=new WeatherCanvas(places(data),state,place); }
            catch(Exception ex) { f=new Form("Daten prüfen · Neu laden"); }
        } else {
            Form empty=new Form("Wetter");
            empty.append(state.equals("Gespeichert") ? "Ort im Dashboard wählen, dann Neu laden." : state);
            f=empty;
        }
        f.addCommand(back);
        weatherScreen=f;
        f.addCommand(refresh);
        f.setCommandListener(this);
        show(f);
    }

    private void updateWeather() {
        String data=null, note;
        int size=0;
        try {
            byte[] raw=loadWeather(base,weatherLink);
            if(raw==null) {
                cache("");
                note="Ort im Dashboard wählen oder Server prüfen.";
            } else {
                data=checked(raw);
                size=raw.length;
                note=cache(data)==null ? "Speichern fehlgeschlagen" : "Stand";
            }
        } catch(Exception e) {
            data=cache(null);
            note=data==null || data.length()==0 ? (weatherLink==null ? "Abruf fehlgeschlagen. Für den Server zuerst das W995 koppeln." : "Abruf fehlgeschlagen") : "Alter Stand · Abruf fehlgeschlagen";
        }
        final String result=data, state=note;
        final int received=size;
        Display.getDisplay(this).callSerially(new Runnable() {
            public void run() {
                busy=false;
                bytes+=received;
                home.weather(result);
                last="Wetter: "+received+" B";
                if(Display.getDisplay(RetroHub.this).getCurrent()!=launcher()) weatherView(result,state);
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
                   Display.getDisplay(RetroHub.this).getCurrent()!=launcher()) info("Verbindungstest",last);
            }
        });
    }

    protected void pauseApp() { if(planner!=null) planner.pausePodcast(); }
    protected void destroyApp(boolean unconditional) { stopped=true; downloads.shutdown(); if(planner!=null) planner.clear(); }
}
