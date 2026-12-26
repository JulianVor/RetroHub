import java.io.IOException;
import java.util.Vector;
import javax.microedition.lcdui.*;

/** Offline maps: list, download and the screens around the map. */
final class Maps implements CommandListener,Runnable {
    private final Display display;
    private final Displayable home;
    private final DeviceLink link;
    final MapStore store=new MapStore();
    private final Command back=new Command("Zurück",Command.BACK,1);
    private final Command open=new Command("Öffnen",Command.ITEM,1);
    private final Command update=new Command("Aktualisieren",Command.SCREEN,2);
    private final Command all=new Command("Alle laden",Command.SCREEN,3);
    private final Command one=new Command("Diese laden",Command.SCREEN,4);
    private final Command drop=new Command("Vom Handy löschen",Command.SCREEN,5);
    private final Command yes=new Command("Löschen",Command.OK,1);
    private final Command cancel=new Command("Abbrechen",Command.STOP,1);
    private final Command locate=new Command("Standort",Command.SCREEN,1);
    private final Command more=new Command("Optionen",Command.OK,1);
    private final Command find=new Command("Suchen",Command.OK,1);
    private List list,options,results;
    private MapView view;
    private Form working;
    private Gauge gauge;
    private StringItem state;
    private TextBox input;
    private MapStore.Area area;
    private Vector found;
    private String action;
    private boolean busy,closed;
    volatile boolean cancelled;
    private int percent;

    Maps(Display display,Displayable home,DeviceLink link) {
        this.display=display; this.home=home; this.link=link;
    }

    static Image icon() {
        Image im=Image.createImage(24,24);
        Graphics g=im.getGraphics();
        g.setColor(0xbfe0a8); g.fillRect(0,0,24,24);
        g.setColor(0x96c8eb); g.fillTriangle(0,24,0,12,12,24); g.fillRect(0,20,9,4);
        g.setColor(0xfdd66e); g.fillTriangle(0,6,0,10,24,20); g.fillTriangle(0,6,24,16,24,20);
        g.setColor(0xffffff); g.fillRect(17,0,3,24);
        g.setColor(0xd8232a); g.fillArc(6,1,12,12,0,360); g.fillTriangle(7,10,17,10,12,18);
        g.setColor(0xffffff); g.fillArc(10,5,4,4,0,360);
        return im;
    }

    private static Image mark(int kind) {
        Image im=Image.createImage(24,24);
        Graphics g=im.getGraphics();
        g.setColor(kind==0?0x2e8b57:kind==1?0xe07b00:kind==2?0x2f6fe0:0x8a8f99);
        g.fillRect(0,0,24,24);
        g.setColor(0xffffff);
        if(kind==0) for(int i=0;i<3;i++) { g.drawLine(5,12+i,10,17+i-1); g.drawLine(10,16+i,19,6+i); }
        else if(kind==3) for(int i=0;i<3;i++) g.fillRect(5+5*i,11,3,3);
        else { g.fillRect(10,4,4,9); g.fillTriangle(5,12,19,12,12,19); }
        return im;
    }

    void later(Runnable r) { display.callSerially(r); }

    private void show(Displayable d) { d.setCommandListener(this); display.setCurrent(d); }

    private void alert(String text,Displayable dest) {
        Alert a=new Alert("Karten",text,null,AlertType.INFO);
        a.setTimeout(Alert.FOREVER);
        display.setCurrent(a,dest);
    }

    void begin() {
        try { store.load(); }
        catch(Exception ex) { alert("Kartenliste nicht lesbar.",home); return; }
        // Ask the server only when there is nothing to show yet. Offline use never opens a connection.
        if(store.areas.size()==0 && link!=null) task("list");
        else { list(0); show(list); }
    }

    void shutdown() { closed=cancelled=true; leave(); }

    private void leave() {
        if(view==null) return;
        MapView old=view;
        view=null;
        old.close();
        old.area.viewX=old.cx; old.area.viewY=old.cy; old.area.viewZoom=old.zoom;
        try { store.save(old.area); } catch(Exception ignored) {}
    }

    private void list(int at) {
        int waiting=0;
        for(int i=0;i<store.areas.size();i++) if(((MapStore.Area)store.areas.elementAt(i)).fresh()) waiting++;
        list=new List(waiting==0?"Karten":"Karten: "+waiting+" zu laden",List.IMPLICIT);
        for(int i=0;i<store.areas.size();i++) {
            MapStore.Area a=(MapStore.Area)store.areas.elementAt(i);
            String text;
            int kind=0;
            if(!a.usable()) {
                kind=a.fresh()?2:3;
                text=a.fresh()?"neu, "+MapStore.size(a.serverBytes):"error".equals(a.serverState)?"Fehler, siehe Dashboard":"wird erstellt";
            } else if(a.fresh()) { kind=1; text=a.version.length()==0?"unvollständig":"Update da"; }
            else if(a.version.length()==0) { kind=1; text="unvollständig"; }
            else text=MapStore.size(a.bytes);
            list.append(a.name+" ("+text+")",mark(kind));
        }
        if(list.size()==0) list.append(link==null?"Zuerst W995 koppeln":"Noch keine Karte. Im Dashboard unter Karten anlegen.",null);
        else {
            list.setSelectedIndex(Math.max(0,Math.min(at,list.size()-1)),true);
            list.addCommand(open);
            list.setSelectCommand(open);
            list.addCommand(drop);
            if(link!=null) list.addCommand(one);
        }
        if(link!=null) list.addCommand(update);
        if(waiting>1) list.addCommand(all);
        list.addCommand(back);
    }

    private MapStore.Area chosen() {
        int i=list.getSelectedIndex();
        return i<0 || i>=store.areas.size()?null:(MapStore.Area)store.areas.elementAt(i);
    }

    private void map(MapStore.Area a) {
        area=a;
        view=new MapView(this,a);
        view.addCommand(locate);
        view.addCommand(more);
        view.addCommand(back);
        view.begin();
        show(view);
    }

    public void commandAction(Command c,Displayable d) {
        if(c==cancel) { cancelled=true; if(state!=null) state.setText("Wird abgebrochen …"); return; }
        if(busy) return;
        if(d==list) {
            if(c==back) { closed=true; display.setCurrent(home); return; }
            if(c==update) { task("list"); return; }
            if(c==all) { task("all"); return; }
            area=chosen();
            if(area==null) return;
            if(c==drop) {
                if(!area.usable()) { alert("Diese Karte ist nicht auf dem Handy.",list); return; }
                Form ask=new Form("Karte löschen");
                ask.append(area.name+" ("+MapStore.size(area.bytes)+") vom Handy löschen? Im Dashboard bleibt sie und kann neu geladen werden.");
                ask.addCommand(yes); ask.addCommand(back);
                show(ask);
            } else if(c==one || !area.usable()) {
                if(link==null) alert("Zuerst W995 koppeln.",list);
                else if(area.serverState!=null && !"ready".equals(area.serverState)) alert("Diese Karte ist auf dem Server noch nicht fertig.",list);
                else task("one");
            } else map(area);
        } else if(d==view) {
            if(c==back) { int at=store.areas.indexOf(area); leave(); list(at); show(list); }
            else if(c==locate) view.locate();
            else if(c==more) {
                options=new List("Karte "+area.name,List.IMPLICIT);
                options.append("Straße oder Ort suchen",null);
                options.append(view.tracking()?"GPS ausschalten":"GPS einschalten",null);
                options.append("Ganze Karte zeigen",null);
                options.append("Hilfe und Quelle",null);
                if(view.pin!=null) options.append("Markierung entfernen",null);
                options.addCommand(back);
                show(options);
            }
        } else if(d==options) {
            if(c==back) { show(view); return; }
            int i=options.getSelectedIndex();
            if(i==0) {
                if(input==null) {
                    input=new TextBox("Straße oder Ort","",40,TextField.ANY);
                    input.addCommand(find); input.addCommand(back);
                }
                show(input);
            } else if(i==3) {
                Form f=new Form("Karten");
                f.append("Pfeile oder 2 4 6 8: verschieben\n1 oder *: weiter weg\n3 oder #: näher heran\nMitte oder 5: eigener Standort\n0: ganze Karte\n\n"
                    +"Kartendaten: OpenFreeMap © OpenMapTiles, Data from OpenStreetMap (openstreetmap.org/copyright)");
                f.addCommand(back);
                show(f);
            } else {
                if(i==1) view.gps(!view.tracking());
                else if(i==2) view.whole();
                else view.pin=null;
                show(view);
            }
        } else if(d==input) {
            if(c==back) show(view);
            else if(MapStore.fold(input.getString().trim()).length()<2) alert("Bitte mindestens zwei Buchstaben eingeben.",input);
            else task("find");
        } else if(d==results) {
            if(c==back) { show(input); return; }
            String[] r=(String[])found.elementAt(results.getSelectedIndex());
            view.show(r[0],Integer.parseInt(r[1]),Integer.parseInt(r[2]));
            show(view);
        } else if(c==yes) task("drop");
        else if(c==back) show(view!=null?(Displayable)view:list);
    }

    private void task(String what) {
        busy=true;
        cancelled=false;
        action=what;
        percent=-1;
        boolean loading=what.equals("one") || what.equals("all");
        working=new Form("Karten");
        state=new StringItem(null,loading?"WLAN und Karte prüfen …":what.equals("find")?"Suche …":what.equals("drop")?"Lösche …":"Frage den Server …");
        gauge=null;
        if(loading || what.equals("drop")) { gauge=new Gauge(null,false,100,0); working.append(gauge); }
        working.append(state);
        if(loading || what.equals("find")) working.addCommand(cancel);
        show(working);
        new Thread(this).start();
    }

    void progress(final int value,final String text) {
        if(value==percent) return;
        percent=value;
        later(new Runnable() { public void run() { if(busy && !cancelled && gauge!=null) { gauge.setValue(value); state.setText(text); } } });
    }

    public void run() {
        String problem=null;
        try {
            if(action.equals("list")) store.merge(link.send("map"));
            else if(action.equals("drop")) store.remove(area,this);
            else if(action.equals("find")) found=MapStore.search(area,input.getString(),40,this);
            else {
                PhotoSync wifi=new PhotoSync(display,home,link);
                if(action.equals("one")) store.download(area,link,wifi,this);
                else for(int i=0;i<store.areas.size() && !cancelled;i++) {
                    MapStore.Area a=(MapStore.Area)store.areas.elementAt(i);
                    if(a.fresh()) store.download(a,link,wifi,this);
                }
            }
        } catch(SecurityException ex) { problem="Netz- und Dateizugriff erlauben."; }
        catch(OutOfMemoryError ex) { problem="Zu wenig Speicher. App neu starten."; }
        catch(Throwable ex) {
            problem=ex instanceof IOException && ex.getMessage()!=null && ex.getMessage().indexOf(' ')>0?ex.getMessage()
                :"Vorgang fehlgeschlagen ("+ex.getClass().getName()+"). Verbindung und Speicherkarte prüfen.";
        }
        final String error=problem;
        later(new Runnable() { public void run() { finished(error); } });
    }

    private void finished(String error) {
        busy=false;
        if(closed) return;
        if(action.equals("find")) {
            if(error!=null || cancelled || found.size()==0) {
                if(cancelled) show(input);
                else alert(error!=null?error:"Nichts gefunden. Die Suche kennt Straßen, Orte, Bahnhöfe und wichtige Ziele dieser Karte.",input);
                return;
            }
            int x=view.fixed?view.gx:view.cx,y=view.fixed?view.gy:view.cy;
            results=new List(found.size()+(found.size()==40?"+":"")+" Treffer",List.IMPLICIT);
            for(int i=0;i<found.size();i++) {
                String[] r=(String[])found.elementAt(i);
                results.append(r[0]+" · "+view.distance(x,y,Integer.parseInt(r[1]),Integer.parseInt(r[2])),null);
            }
            results.addCommand(back);
            show(results);
            return;
        }
        int at=area==null?0:store.areas.indexOf(area);
        list(at);
        list.setCommandListener(this);
        if(error!=null) alert(error,list);
        else display.setCurrent(list);
    }
}
