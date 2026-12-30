import java.io.IOException;
import java.util.*;
import javax.microedition.lcdui.*;

/** Offline maps: list, download and the screens around the map. */
final class Maps implements CommandListener,Runnable {
    private final Display display;
    private final Displayable home;
    final DeviceLink link;
    final MapStore store;
    private final boolean shared;
    private final Command back=new Command("Zurück",Command.BACK,1);
    private final Command open=new Command("Öffnen",Command.ITEM,1);
    private final Command update=new Command("Aktualisieren",Command.SCREEN,2);
    private final Command all=new Command("Alle laden",Command.SCREEN,3);
    private final Command one=new Command("Diese laden",Command.SCREEN,4);
    private final Command drop=new Command("Vom Handy löschen",Command.SCREEN,5);
    private final Command yes=new Command("Löschen",Command.OK,1);
    private final Command connect=new Command("Einschalten",Command.OK,1);
    private final Command cancel=new Command("Abbrechen",Command.STOP,1);
    private final Command locate=new Command("Standort",Command.SCREEN,1);
    private final Command times=new Command("Abfahrten",Command.SCREEN,1);
    private String stopToken,query,reply;
    private int stopIndex;
    private String rideFilter="";
    private Departures board;
    private final Command favorite=new Command("Favorit",Command.SCREEN,2);
    private int batch;
    private final Command more=new Command("Optionen",Command.OK,1);
    private final Command find=new Command("Suchen",Command.OK,1);
    private final Command details=new Command("Details",Command.SCREEN,1);
    private final Command filter=new Command("Nur offene",Command.OK,1);
    private final Command everything=new Command("Alle zeigen",Command.OK,1);
    private final Command onMap=new Command("Auf der Karte",Command.OK,1);
    private final Command call=new Command("Anrufen",Command.SCREEN,2);
    static final String GROUPS="SRICKBDAPGTOWX";
    private static final String[] NAMES={"Supermarkt","Restaurant","Imbiss","Café und Eis","Kiosk und Tabak","Bäcker","Drogerie","Apotheke",
        "Bar und Kneipe","Geldautomat und Bank","Tankstelle","Post und Pakete","Toilette","Andere Läden"};
    private List list,options,results,groups;
    private TextBox shopName;
    private PlaceList places;
    private Vector near;
    private Form card;
    private char group;
    private boolean onlyOpen,own,remote;
    private int fromX,fromY;
    private String[] holidays={""};
    private MapView view;
    private Object tilt;
    /** The user's choice, and what the sensor says. */
    private static final String[] TURN={"Automatisch","Querformat","Hochformat"};
    private int turn,tilted;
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
        MapStore active=RetroHub.downloads.maps();
        shared=active!=null;
        store=shared?active:new MapStore();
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
        g.setColor(kind==4?0x743ac2:kind==0?0x2e8b57:kind==1?0xe07b00:kind==2?0x2f6fe0:0x8a8f99);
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
        try { if(!shared) store.load(); }
        catch(Exception ex) { alert("Kartenliste nicht lesbar.",home); return; }
        // Ask the server only when there is nothing to show yet. Offline use never opens a connection.
        if(store.areas.size()==0 && link!=null) task("list");
        else { list(0); show(list); }
    }

    void shutdown() { closed=cancelled=true; still(); leave(); }

    // ---- landscape

    private int angle() { return turn==0?tilted:turn==1?tilted==0?90:tilted:0; }

    private void still() {
        if(tilt!=null && tilt!=this) Tilt.stop(tilt);
        tilt=null;
    }

    /** The sensor only matters while the map is on the screen. */
    boolean watching() { return !closed && view!=null && display.getCurrent()==view; }

    void tilted(final int side) {
        later(new Runnable() { public void run() { tilted=side; if(view!=null) view.turn(angle()); } });
    }

    /** No sensor, or not allowed. The options still offer landscape. */
    void untilted() { later(new Runnable() { public void run() { blind=true; } }); }

    private boolean blind;

    private void leave() {
        if(view==null) return;
        MapView old=view;
        view=null;
        places=null;
        board=null; stopToken=null;
        old.close();

        old.area.viewX=old.cx; old.area.viewY=old.cy; old.area.viewZoom=old.zoom;
        if(old.area==store.live) { store.remember(); return; }
        try { store.save(old.area); } catch(Exception ignored) {}
    }

    void afterDownloads() {
        list(area==null?0:place(area));
        show(list);
    }

    private void list(int at) {
        int waiting=0;
        for(int i=0;i<store.areas.size();i++) if(((MapStore.Area)store.areas.elementAt(i)).fresh()) waiting++;
        list=new List(waiting==0?"Karten":"Karten: "+waiting+" zu laden",List.IMPLICIT);
        for(int i=0;i<store.areas.size();i++) {
            MapStore.Area a=(MapStore.Area)store.areas.elementAt(i);
            String text;
            int kind=0;
            if(RetroHub.downloads.contains(a)) { kind=2; text="im Download-Center"; }
            else if(!a.usable()) {
                kind=a.fresh()?2:3;
                text=a.fresh()?"neu, "+MapStore.size(a.serverBytes):"error".equals(a.serverState)?"Fehler, siehe Dashboard":"wird erstellt";
            } else if(a.fresh()) { kind=1; text=a.version.length()==0?"unvollständig":"Update da"; }
            else if(a.version.length()==0) { kind=1; text="unvollständig"; }
            else text=MapStore.size(a.bytes);
            list.append(a.name+((a.usable()?a.hike:a.serverHike)?" · Wandern":"")+" ("+text+")",mark(kind));
        }
        if(link!=null || store.caching())
            list.append("Online-Karte"+(store.cached>0?" ("+MapStore.size(store.cached)+" gemerkt)":" (lädt übers Netz)"),mark(4));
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

    private int place(MapStore.Area a) { return a==store.live?store.areas.size():store.areas.indexOf(a); }

    private MapStore.Area chosen() {
        int i=list.getSelectedIndex();
        if(i==store.areas.size() && (link!=null || store.caching())) return store.live;
        return i<0 || i>=store.areas.size()?null:(MapStore.Area)store.areas.elementAt(i);
    }

    private void map(MapStore.Area a) {
        area=a;
        view=new MapView(this,a);
        view.addCommand(locate);
        view.addCommand(more);
        view.addCommand(back);
        view.turn(angle());
        view.begin();
        show(view);
        if(tilt==null) try { tilt=Tilt.start(this); } catch(Throwable missing) { tilt=this; untilted(); }
        if(a==store.live && link!=null) view.say(COST);
    }

    public void commandAction(Command c,Displayable d) {
        if(c==cancel) { cancelled=true; if(state!=null) state.setText("Wird abgebrochen …"); return; }
        if(busy) return;
        if(d==board) {
            if(c==back) { board=null; show(view); }
            else if(c==Departures.direction) new DirectionPicker(display,link,board).open("map "+stopToken+" "+stopIndex);
            else if(c==Departures.homeward) new HomeRoute(display,link,board,"map "+stopToken+" "+stopIndex).start();
            else if(c==favorite) new StopFavorite(display,link,board,null).open("fav map "+stopToken+" "+stopIndex);
            else rides(0);
        } else if(d==list) {
            if(c==back) { closed=true; still(); display.setCurrent(home); return; }
            if(c==update) {
                if(RetroHub.downloads.maps()!=null) alert("Bitte laufende Karten-Downloads abwarten.",list);
                else task("list");
                return;
            }
            if(c==all) {
                for(int n=0;n<store.areas.size();n++) {
                    MapStore.Area next=(MapStore.Area)store.areas.elementAt(n);
                    if(next.fresh()) RetroHub.downloads.add(display,new Downloads.Job(store,next,link));
                }
                RetroHub.downloads.open(display,null,this,null);
                return;
            }
            area=chosen();
            if(area==null) return;
            if(RetroHub.downloads.contains(area)) {
                RetroHub.downloads.open(display,null,this,null);
                return;
            }
            if(area==store.live) {
                if(c==one) { alert("Die Online-Karte lädt beim Ansehen. Was du angesehen hast, bleibt auf der Speicherkarte.",list); return; }
                if(c==drop) {
                    Form ask=new Form("Zwischenspeicher");
                    ask.append("Gemerkte Online-Kartenteile löschen ("+MapStore.size(store.cached)+")?");
                    ask.addCommand(yes); ask.addCommand(back);
                    show(ask);
                } else if(area.viewZoom==0) task("home");
                else map(area);
                return;
            }
            if(c==drop) {
                if(!area.usable()) { alert("Diese Karte ist nicht auf dem Handy.",list); return; }
                Form ask=new Form("Karte löschen");
                ask.append(area.name+" ("+MapStore.size(area.bytes)+") vom Handy löschen? Im Dashboard bleibt sie und kann neu geladen werden.");
                ask.addCommand(yes); ask.addCommand(back);
                show(ask);
            } else if(c==one || !area.usable()) {
                if(link==null) alert("Zuerst W995 koppeln.",list);
                else if(area.serverState!=null && !"ready".equals(area.serverState)) alert("Diese Karte ist auf dem Server noch nicht fertig.",list);
                else {
                    RetroHub.downloads.add(display,new Downloads.Job(store,area,link));
                    RetroHub.downloads.open(display,null,this,null);
                }
            } else map(area);
        } else if(d==view) {
            if(c==back) { int at=place(area); leave(); list(at); show(list); }
            else if(c==locate || c==times) view.middle();
            else if(c==more) {
                options=new List("Karte "+area.name,List.IMPLICIT);
                options.append("Läden in der Nähe",null);
                options.append(area==store.live?"Ort suchen":"Straße oder Ort suchen",null);
                options.append(view.rough()?"Standort ausschalten":view.tracking()?"GPS ausschalten":"GPS einschalten",null);
                options.append("Ganze Karte zeigen",null);
                options.append("Hilfe und Quelle",null);
                options.append("Drehung: "+(blind && turn==0?"Hochformat (kein Sensor)":TURN[turn]),null);
                if(link!=null && area!=store.live) options.append("Online nachladen: "+(store.online?"Ein":"Aus"),null);
                if(area==store.live) options.append("Kartentyp: "+(area.hike?"Wandern":"Standard"),null);
                options.append(view.hasStops()?"Haltestellen neu laden":"Haltestellen",null);
                if(view.hasStops()) options.append("Haltestellen ausblenden",null);
                if(places!=null) options.append(LAST,null);
                if(view.pin!=null) options.append(UNPIN,null);
                options.addCommand(back);
                show(options);
            }
        } else if(d==options) {
            if(c==back) { show(view); return; }
            String picked=options.getString(options.getSelectedIndex());
            int i=options.getSelectedIndex()-1;
            if(picked.equals("Haltestellen ausblenden")) {
                view.hideStops();
                view.removeCommand(times); view.addCommand(locate);
                show(view);
            } else if(picked.startsWith("Haltestellen")) {
                if(link==null) { alert("Für Haltestellen zuerst W995 koppeln.",options); return; }
                view.enableStops();
                view.removeCommand(locate); view.addCommand(times);
                show(view);
            } else if(i==-1) {
                if(!area.shops() && !view.online()) {
                    alert("Diese Karte enthält noch keine Läden. Im Dashboard „Kartendaten erneuern“ wählen, dann hier in der Kartenliste „Aktualisieren“.",options);
                    return;
                }
                groups=new List("Was suchst du?",List.IMPLICIT);
                groups.append("Nach Name suchen …",null);
                for(int k=0;k<NAMES.length;k++) groups.append(NAMES[k],null);
                groups.addCommand(back);
                show(groups);
            } else if(picked.equals(LAST)) show(places);
            else if(picked.startsWith("Kartentyp")) {
                // A new view, so that no tile of the other type stays or arrives late.
                boolean on=view.tracking(), rough=view.rough();
                leave();
                area.hike=!area.hike;
                store.remember();
                map(area);
                if(on) view.track(!rough);
            }
            else if(picked.startsWith("Drehung")) {
                turn=(turn+1)%3;
                if(blind && turn==2) turn=0;
                view.turn(angle());
                show(view);
                view.say("Drehung: "+(blind && turn==0?"Hochformat":TURN[turn]));
            }
            else if(picked.startsWith("Online nachladen")) {
                store.online=!store.online;
                store.remember();
                view.refresh();
                show(view);
                view.say(store.online?COST:"Nur noch gespeicherte Kartenteile");
            }
            else if(i==0) {
                if(input==null) {
                    input=new TextBox("Straße oder Ort","",40,TextField.ANY);
                    input.addCommand(find); input.addCommand(back);
                }
                show(input);
            } else if(i==3) {
                Form f=new Form("Karten");
                f.append("Pfeile oder 2 4 6 8: verschieben\n1 oder *: weiter weg\n3 oder #: näher heran\nMitte oder 5: ungefährer Standort über Mobilfunk\nGenauer: GPS unter Optionen\n0: ganze Karte\n\nHandy drehen: Querformat. Die Tasten unter dem Bildschirm behalten ihre Aufgabe, auch ohne Beschriftung. Fest einstellen unter Optionen, Drehung.\n\nHaltestellen (online)\nAutomatisch nachladen bei Bewegung. Ausblenden stoppt den Abruf.\n7 / 9: wechseln\nMitte: Abfahrten\nLinks / rechts: blättern\n0: neu laden\n\n"
                    +(link==null?"":"Online geladen seit dem Öffnen: "+view.received()+"\n\n")
                    +(area.hike?"Wanderwege\nRot: Fernweg\nOrange: regional\nViolett: örtlich\nSchild: Nummer oder Wegzeichen\nGestrichelt: Pfad oder Feldweg\n\n"
                        +"Zeichen\nDreieck: Gipfel mit Höhe\nHaus: Hütte oder Campingplatz\nStern: Aussicht\nTropfen: Trinkwasser\nBlaues Viereck: Parkplatz\nPfeil: Wegweiser\n\n":"")
                    +"Kartendaten: OpenFreeMap © OpenMapTiles, Data from OpenStreetMap (openstreetmap.org/copyright)");
                f.addCommand(back);
                show(f);
            } else {
                if(i==1) { if(view.tracking()) view.untrack(); else view.track(true); }
                else if(i==2) view.whole();
                else view.pin=null;
                show(view);
            }
        } else if(d==groups) {
            if(c==back) { show(view); return; }
            int i=groups.getSelectedIndex();
            onlyOpen=false;
            if(i>0) { group=GROUPS.charAt(i-1); task("places"); return; }
            group=0;
            if(shopName==null) {
                shopName=new TextBox("Name oder Küche","",40,TextField.ANY);
                shopName.addCommand(find); shopName.addCommand(back);
            }
            show(shopName);
        } else if(d==shopName) {
            if(c==back) show(groups);
            else if(MapStore.fold(shopName.getString().trim()).length()<2) alert("Bitte mindestens zwei Buchstaben eingeben, zum Beispiel Edeka oder Pizza.",shopName);
            else task("places");
        } else if(d==places) {
            if(c==back) show(groups);
            else if(c==details) details();
            else { onlyOpen=c==filter; task("places"); }
        } else if(d==card) {
            PlaceList.Place p=places.selected();
            if(c==back) show(places);
            else if(c==call) call(p.phone);
            else { view.show(p.name,p.x,p.y); show(view); }
        } else if(d==input) {
            if(c==back) show(view);
            else if(MapStore.fold(input.getString().trim()).length()<2) alert("Bitte mindestens zwei Buchstaben eingeben.",input);
            else task("find");
        } else if(d==results) {
            if(c==back) { show(input); return; }
            String[] r=(String[])found.elementAt(results.getSelectedIndex());
            view.show(r[0],Integer.parseInt(r[1]),Integer.parseInt(r[2]));
            show(view);
        } else if(c==connect) {
            store.online=true;
            store.remember();
            view.refresh();
            show(view);
            view.closer(1);
        } else if(c==yes) task(area==store.live?"clear":"drop");
        else if(c==back) show(view!=null?(Displayable)view:list);
    }

    private static final String COST="Lädt übers Netz, je Bild etwa 50 KB";
    private static final String LAST="Letzte Treffer", UNPIN="Markierung entfernen";

    /** The offline map ends here, the server has more. */
    void offer() {
        Form ask=new Form("Näher heran");
        ask.append("Diese Karte enthält keine genauere Stufe. Online geht es näher, auch über Mobilfunk, mit etwa 50 KB je Bild. Online nachladen einschalten?\n\nAusschalten: Optionen der Karte.");
        ask.addCommand(connect); ask.addCommand(back);
        show(ask);
    }

    private void call(String number) {
        try { RetroHub.app.platformRequest("tel:"+AddressBook.dial(number)); }
        catch(Exception ex) { alert("Anruf nicht möglich: "+number,card); }
    }

    private void details() {
        PlaceList.Place p=places.selected();
        if(p==null) return;
        card=new Form(p.name);
        String text=p.now.text+"\n"+p.far+(own?" ab Standort":" ab Kartenmitte");
        if(p.kind.length()>0) text+="\n"+p.kind;
        if(p.address.length()>0) text+="\n"+p.address;
        card.append(new StringItem(null,text+"\n"));
        card.append(new StringItem("Öffnungszeiten\n",Hours.table(p.hours)+"\n"));
        if(p.phone.length()>0) {
            card.append(new StringItem("Telefon\n",p.phone));
            card.addCommand(call);
        }
        card.addCommand(onMap); card.addCommand(back);
        show(card);
    }

    private void nearby() {
        String title=group==0?"„"+shopName.getString().trim()+"“":NAMES[GROUPS.indexOf(group)];
        Date now=new Date();
        Calendar c=Calendar.getInstance();
        c.setTime(now);
        boolean eve=c.get(Calendar.MONTH)==Calendar.DECEMBER && (c.get(Calendar.DAY_OF_MONTH)==24 || c.get(Calendar.DAY_OF_MONTH)==31);
        String note=near.size()==0?onlyOpen?"Gerade ist nichts sicher geöffnet":"Nichts gefunden"
            :eve?"Heute schließt vieles früher":Hours.holiday(now,0,holidays[0])?"Heute ist Feiertag"
            :(onlyOpen?"Geöffnet, ":"")+(own?view.rough()?"ab ungefährem Standort":"ab Standort":"ab Kartenmitte");
        for(int i=0;i<near.size();i++) {
            PlaceList.Place p=(PlaceList.Place)near.elementAt(i);
            p.far=view.distance(fromX,fromY,p.x,p.y);
        }
        places=new PlaceList(title,note,near,new Runnable() { public void run() { if(display.getCurrent()==places) details(); } });
        // On a Canvas the W995 puts SCREEN on the middle key and OK on the left one.
        if(near.size()>0) places.addCommand(details);
        places.addCommand(onlyOpen?everything:filter);
        places.addCommand(back);
        show(places);
    }

    void rides(int page) { rides(page,true); }

    void rides(int page,boolean fresh) {
        rides(page,fresh,board==null?"":board.filter);
    }

    void filterRides(String prefix) { rides(0,true,prefix); }

    private void rides(int page,boolean fresh,String prefix) {
        if(busy || view==null || closed) return;
        if(board==null) {
            if(view.selected<0) return;
            stopToken=view.stopToken;
            stopIndex=view.selected;
        }
        batch=page;
        rideFilter=prefix;
        query=prefix+(fresh?"rides ":"ridepage ")+stopToken+" "+stopIndex+" "+batch;
        task("rides");
    }

    private void transitResult(String error) {
        Displayable dest=board==null?(Displayable)view:board;
        String data=reply;
        reply=null;
        if(cancelled) { show(dest); return; }
        if(error!=null) { alert(error,dest); return; }
        if(data.startsWith("E\t")) { alert(data.substring(2),dest); return; }
        try {
            String[] lines=PhonePlanner.split(data,'\n');
            String[] head=PhonePlanner.split(lines[0],'\t');
            if(head[0].equals("B")) {
                Departures next=new Departures(null,data,0);
                next.filter=rideFilter;
                next.map=this; next.batch=batch; next.batches=Integer.parseInt(head[2]);
                next.addCommand(update); next.addCommand(back); next.addCommand(favorite);
                board=next;
                show(board);
            } else throw new IllegalArgumentException();
        } catch(RuntimeException bad) { alert("Bitte Server und App aktualisieren.",dest); }
    }

    private void task(String what) {
        if(what.equals("places")) {
            own=view.here();
            fromX=own?view.gx:view.cx; fromY=own?view.gy:view.cy;
            // Inside an offline map its own shops are quicker and free.
            int reach=area.reach();
            remote=view.online() && (!area.shops() || Math.abs(fromX-area.x)>reach || Math.abs(fromY-area.y)>reach);
        }
        busy=true;
        cancelled=false;
        action=what;
        percent=-1;
        working=new Form("Karten");
        state=new StringItem(null,what.equals("find") || what.equals("places")?"Suche …":what.equals("drop") || what.equals("clear")?"Lösche …":"Frage den Server …");
        gauge=null;
        if(what.equals("drop") || what.equals("clear")) { gauge=new Gauge(null,false,100,0); working.append(gauge); }
        working.append(state);
        if(what.equals("rides") || what.equals("find") || what.equals("places")) working.addCommand(cancel);
        show(working);
        new Thread(this).start();
    }

    void note(final String text) {
        later(new Runnable() { public void run() { if(busy && !cancelled && state!=null) state.setText(text); } });
        percent=-1;
    }

    void progress(final int value,final String text) {
        if(value==percent) return;
        percent=value;
        later(new Runnable() { public void run() { if(busy && !cancelled && gauge!=null) { gauge.setValue(value); state.setText(text); } } });
    }

    public void run() {
        String problem=null;
        try {
            if(action.equals("rides")) reply=link.send(query);
            else if(action.equals("list")) store.merge(link.send("map"));
            else if(action.equals("drop")) store.remove(area,this);
            else if(action.equals("clear")) store.clear(this);
            else if(action.equals("home")) {
                String[] at=PhonePlanner.split(link.send("map home"),'\t');
                if(at.length!=2) throw new IOException("Bitte zuerst den Server aktualisieren.");
                store.live.viewX=Integer.parseInt(at[0]); store.live.viewY=Integer.parseInt(at[1]); store.live.viewZoom=13;
            }
            else if(action.equals("places") && remote) near=MapStore.remotePlaces(link,group,group==0?shopName.getString():"",fromX,fromY,onlyOpen,holidays,this);
            else if(action.equals("places")) near=MapStore.places(area,group,group==0?shopName.getString():"",fromX,fromY,onlyOpen,50,holidays,this);
            else if(action.equals("find")) {
                found=area==store.live?new Vector():MapStore.search(area,input.getString(),40,this);
                if(found.size()==0 && !cancelled && view.online()) found=MapStore.remoteSearch(link,input.getString());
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
        if(action.equals("rides")) { transitResult(error); return; }
        if(action.equals("places")) {
            if(error!=null) alert(error,groups);
            else if(cancelled) show(groups);
            else nearby();
            return;
        }
        if(action.equals("find")) {
            if(error!=null || cancelled || found.size()==0) {
                if(cancelled) show(input);
                else alert(error!=null?error:area==store.live?"Nichts gefunden. Online kennt die Suche Orte und Postleitzahlen in Deutschland.":"Nichts gefunden. Die Suche kennt Straßen, Orte, Bahnhöfe und wichtige Ziele dieser Karte.",input);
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
        if(action.equals("home") && error==null) { map(area); return; }
        int at=area==null?0:place(area);
        list(at);
        list.setCommandListener(this);
        if(error!=null) alert(error,list);
        else display.setCurrent(list);
    }
}
