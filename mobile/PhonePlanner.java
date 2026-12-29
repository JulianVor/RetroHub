import javax.microedition.lcdui.*;

public final class PhonePlanner implements CommandListener,Runnable {
    private final Display display;
    private Displayable home;
    private final Command back=new Command("Zurück",Command.BACK,1);
    private final Command pair=new Command("Koppeln",Command.OK,1);
    private final Command finish=new Command("Abhaken",Command.OK,1);
    private final Command close=new Command("Trennen",Command.STOP,2);
    private DeviceLink link;
    private String base,service,command,mode,title;
    private boolean busy, quickCalendar, quickTasks;

    public DeviceLink startup(String host) {
        try {
            link=DeviceLink.restore(host);
            if(link!=null) {
                base=host;
                expiry=Long.MAX_VALUE;
                quickCalendar=quickTasks=true;
            }
        } catch(Exception ignored) {}
        return link;
    }

    /** Shares the one link: a second instance would invalidate its counter. */
    public DeviceLink weather(String host) {
        if(link!=null && host.equals(base) && System.currentTimeMillis()<expiry) return link;
        if(busy) return null;
        clear();
        return startup(host);
    }

    private int selected,target;
    private final Command openList=new Command("Öffnen",Command.OK,1);
    private final Command details=new Command("Details",Command.OK,1);
    private final Command reload=new Command("Neu laden",Command.SCREEN,2);
    private TextBox code;
    private StringBuffer digits;
    private final Command next=new Command("Weiter",Command.OK,1);
    private Agenda list;
    private MonthView grid;
    private Departures board;
    private boolean favoritesDirty;
    private final Command favorite=new Command("Favorit",Command.SCREEN,2);
    private int boardPage;
    private String rideFilter="";
    private int focus;
    private final Command calendarMonth=new Command("Monat",Command.SCREEN,1);
    private final Command appointments=new Command("Termine",Command.OK,1);
    private final Command agenda=new Command("Agenda",Command.SCREEN,1);
    private String[][] rows;
    private long expiry;

    public PhonePlanner(Display display) {
        this.display=display;
    }

    private void show(Displayable d) {
        d.addCommand(back);
        d.setCommandListener(this);
        display.setCurrent(d);
    }

    private void message(String text) {
        Form f=new Form("bus".equals(service)?"Abfahrten":"contacts".equals(service)?"Kontakte":"chat".equals(service)?"ChatGPT":"Privater Planer");
        f.append(text);
        if(link!=null && service==null) f.addCommand(close);
        if(("near".equals(service) || "chat".equals(service) || "bus".equals(service)) && link!=null) f.addCommand(reload);
        if("bus".equals(service) && link!=null) f.addCommand(nearby);
        show(f);
    }

    public void clear() {
        if(podcasts!=null) { podcasts.shutdown(); podcasts=null; }
        if(maps!=null) { maps.shutdown(); maps=null; }
        abort();
        kept=null;
        chat=null;
        draft="";
        quickCalendar=quickTasks=false;
        grid=null;
        board=null;
        proof=null;
        if(scan!=null) { scan.stop(); scan=null; }
        if(link!=null) { RetroHub.downloads.stop(link); link.clear(); }
        link=null;
        rows=null;
        list=null;
        title=null;
        code=null;
        digits=null;
    }

    static final int BUS=3, CONTACTS=4, CHAT=5, PHOTOS=6, PODCASTS=7, MAPS=8, PAIR=9;
    private final Command store=new Command("Im Telefon speichern",Command.SCREEN,1);
    private final java.util.Vector stored=new java.util.Vector();
    private String person;
    private boolean storing;
    private Position position;
    private StringItem state;
    private Departures kept;
    private final Command nearby=new Command("In der Nähe",Command.SCREEN,1);

    private static boolean board(String cmd) { return cmd.equals("bus") || cmd.startsWith("stop "); }

    /** Back from a board: nearby stops return to their list, saved ones to the menu. */
    private void leave() {
        board=null;
        display.setCurrent("near".equals(service) && list!=null?(Displayable)list:home);
    }

    void favoriteChanged() {
        if("near".equals(service)) {
            favoritesDirty=true;
            display.setCurrent(board);
            board.note("Favoriten aktualisiert");
        } else {
            boardPage=board.page();
            board=null;
            fetch("bus");
        }
    }

    /** Return to the saved stops, refreshing after changes in the nearby list. */
    private void saved() {
        service="bus";
        list=null;
        rows=null;
        if(favoritesDirty) {
            favoritesDirty=false;
            board=kept=null;
            boardPage=0;
            fetch("bus");
            return;
        }
        board=kept;
        kept=null;
        boardPage=0;
        display.setCurrent(board!=null?(Displayable)board:home);
    }

    void progress(final Position from,final String text) {
        display.callSerially(new Runnable() {
            public void run() { if(position==from && state!=null) state.setText(text); }
        });
    }

    private Podcasts podcasts;
    private Maps maps;
    void pausePodcast() { if(podcasts!=null) podcasts.pause(); }
    private Chat chat;
    private TextBox input;
    private String draft="";
    private String[] outgoing;
    private boolean pageEnd;
    private final Command send=new Command("Senden",Command.OK,1);
    private final Command ask=new Command("Fragen",Command.OK,1);
    private final Command fresh=new Command("Neuer Chat",Command.SCREEN,3);

    void question() {
        if(busy || chat==null || chat.busy()) return;
        input=new TextBox("Frage an ChatGPT",draft,400,TextField.ANY);
        input.addCommand(send);
        show(input);
    }

    void turn(int page,boolean end) {
        if(busy) return;
        pageEnd=end;
        fetch("chat "+page);
    }

    /** One packet holds 100 bytes, so a question travels in parts. */
    static String[] parts(String text) {
        java.util.Vector out=new java.util.Vector();
        StringBuffer part=new StringBuffer();
        int size=0;
        for(int i=0;i<text.length();i++) {
            char c=text.charAt(i);
            boolean pair=c>=0xd800 && c<0xdc00 && i+1<text.length();
            int bytes=pair?4:c<0x80?1:c<0x800?2:3;
            if(size+bytes>88) { out.addElement(part.toString()); part.setLength(0); size=0; }
            part.append(c);
            if(pair) part.append(text.charAt(++i));
            size+=bytes;
        }
        if(size>0) out.addElement(part.toString());
        String[] all=new String[out.size()];
        out.copyInto(all);
        return all;
    }

    private void submit() {
        String text=input.getString().replace('\n',' ').replace('\r',' ').trim();
        if(text.length()==0) return;
        draft=input.getString();
        outgoing=parts(text);
        fetch("ask "+outgoing.length);
    }

    private void chatted(String text) {
        if(!text.startsWith("G\t")) {
            chat=null;
            message(text.startsWith("E\t")?text.substring(2):"Server aktualisieren.");
            return;
        }
        if(command.startsWith("ask ")) draft="";
        try { chat=new Chat(this,text,pageEnd); }
        catch(RuntimeException bad) { message("Antwort unvollständig. Neu laden."); return; }
        finally { pageEnd=false; }
        input=null;
        chat.addCommand(ask);
        chat.addCommand(reload);
        chat.addCommand(fresh);
        show(chat);
        if(chat.busy()) watch(chat,link);
    }

    /** Collects a growing answer without locking the keys. Ends when the page is left. */
    private void watch(final Chat view,final DeviceLink line) {
        new Thread(new Runnable() {
            public void run() {
                int failed=0;
                while(chat==view && view.busy()) {
                    String text=null;
                    try {
                        Thread.sleep(1500);
                        if(chat!=view) return;
                        text=line.send("chat "+view.page());
                        failed=0;
                    } catch(Exception ex) { if(++failed<3) continue; }
                    final String reply=text;
                    display.callSerially(new Runnable() {
                        public void run() {
                            if(chat!=view) return;
                            try {
                                if(reply!=null && reply.startsWith("G\t")) { view.update(reply); return; }
                            } catch(RuntimeException ignored) {}
                            view.note("Unterbrochen    0  Neu laden");
                        }
                    });
                    if(reply==null || !reply.startsWith("G\t")) return;
                }
            }
        }).start();
    }

    private void locate() {
        list=null;
        rows=null;
        board=null;
        position=new Position(this);
        Form f=new Form("In der Nähe");
        state=new StringItem(null,"GPS startet …");
        f.append(state);
        f.append("\n\nUnter freiem Himmel dauert es meist unter einer Minute, in Gebäuden klappt es oft nicht. Zurück bricht ab.");
        show(f);
        new Thread(position).start();
    }

    private void abort() {
        Position old=position;
        position=null;
        if(old!=null) old.stop();
    }

    void located(final Position from,final String place,final String error) {
        display.callSerially(new Runnable() {
            public void run() {
                if(position!=from) return;
                position=null;
                if(error!=null) message(error);
                else if(link==null || System.currentTimeMillis()>=expiry) { clear(); message("Sitzung abgelaufen. Neu koppeln."); }
                else fetch("near "+place);
            }
        });
    }

    public boolean open(String host,int choice,Displayable home) {
        if(busy) return false;
        abort();
        kept=null;
        this.home=home;
        if(!host.equals(base) || System.currentTimeMillis()>=expiry) clear();
        grid=null;
        board=null;
        chat=null;
        base=host;
        service=null;
        list=null;
        rows=null;
        if(link==null) {
            try {
                link=DeviceLink.restore(base);
                if(link!=null) expiry=Long.MAX_VALUE;
            } catch(Exception ex) { message("Speicherfehler."); return true; }
        }
        if(choice==PODCASTS) {
            podcasts=new Podcasts(display,home,link,host);
            podcasts.begin();
        } else if(choice==MAPS) {
            if(maps!=null) maps.shutdown();
            maps=new Maps(display,home,link);
            maps.begin();
        } else if(link==null) options();
        else if(proof!=null) showProof();
        else if(choice==PAIR) {
            message(expiry==Long.MAX_VALUE ? "Automatische Kopplung gespeichert. Trennen löscht die Freigabe." : "Temporär verbunden.");
        } else if(choice==PHOTOS) {
            new Gallery(display,home,link).begin();
        } else {
            service=choice==1 ? "calendar" : choice==BUS ? "bus" : choice==CONTACTS ? "contacts" : choice==CHAT ? "chat" : "tasks";
            if(choice==1 && quickCalendar) {
                quickCalendar=false;
                focus=0;
                fetch("quick month 0");
            } else if(choice==2 && quickTasks) {
                quickTasks=false;
                fetch("quick open tasks");
            } else if(choice==BUS) { boardPage=0; fetch("bus"); }
            else if(choice==CONTACTS) fetch("contacts");
            else if(choice==CHAT) fetch("chat");
            else if(choice==1) month(0,0);
            else reload();
        }
        return true;
    }

    private final Command check=new Command("Prüfen",Command.OK,1);
    private List methods;
    private Scan scan;
    private String proof;

    private void options() {
        methods=new List("W995 koppeln",List.IMPLICIT);
        methods.append("QR scannen",null);
        methods.append("QR im Fotomodus",null);
        methods.append("Ziffern eingeben",null);
        show(methods);
    }

    private void scanError(String detail) {
        Alert a=new Alert("QR-Scan",detail,null,AlertType.WARNING);
        a.setTimeout(Alert.FOREVER);
        display.setCurrent(a,methods);
    }

    void scanned(final String value,final String error) {
        display.callSerially(new Runnable() {
            public void run() {
                if(scan==null) return;
                scan=null;
                if(error!=null) scanError(error);
                else if(value==null) options();
                else connect(value);
            }
        });
    }

    private void connect(String key) {
        try {
            link=new DeviceLink(base,key);
            digits=null;
            code=null;
            expiry=System.currentTimeMillis()+1800000L;
            fetch("pair");
        } catch(Exception ex) { clear(); scanError("K5 · Schlüssel ungültig oder Gerätespeicher nicht verfügbar."); }
    }

    private void showProof() {
        Form f=new Form("Gerät freigeben");
        f.append("Prüfzahl: "+proof+"\nAm PC eingeben und freigeben. Dann hier Prüfen drücken.");
        f.addCommand(check);
        f.addCommand(close);
        show(f);
    }

    private void method() {
        if(methods.getSelectedIndex()<2) {
            try {
                scan=new Scan(this,methods.getSelectedIndex()==1);
                display.setCurrent(scan);
                new Thread(scan).start();
            } catch(Throwable ex) { scan=null; scanError("K1 · Kamera nicht verfügbar."); }
        } else {
            digits=new StringBuffer(40);
            code=new TextBox("Block 1/8 · 5 Ziffern","",5,TextField.NUMERIC|TextField.PASSWORD);
            code.addCommand(next);
            show(code);
        }
    }

    private void fetch(String cmd) {
        fetch(cmd,board(cmd) && board!=null?board.filter:"");
    }

    private void fetch(String cmd,String prefix) {
        rideFilter=prefix;
        busy=true;
        command=cmd;
        Form f=new Form("RetroHub");
        if((cmd.startsWith("window ") || cmd.startsWith("people ")) && list!=null) {
            new Thread(this).start();
            return;
        }
        if(board(cmd) && board!=null) {
            board.note("Aktualisiere …");
            new Thread(this).start();
            return;
        }
        f.append(cmd.startsWith("done ")?"Aufgabe wird abgehakt …":service==null?"Verbindung …":
                 cmd.startsWith("person ")?"Lade Kontakt …":cmd.startsWith("ask ")?"Sende Frage …":"chat".equals(service)?"Lade Chat …":service!=null && service.equals("contacts")?"Lade Kontakte …":cmd.startsWith("near ")?"Suche Haltestellen …":board(cmd)?"Lade Abfahrten …":service.equals("tasks")?"Lade Aufgaben …":"Lade Kalender …");
        f.setCommandListener(this);
        display.setCurrent(f);
        new Thread(this).start();
    }

    public void commandAction(Command c,Displayable d) {
        if(busy) {
            // A background refresh must not lock the board.
            if(c==back && d==board && board!=null) { boardPage=-1; leave(); }
            return;
        }
        if(c==back) {
            abort();
            if(d==input && input!=null && chat!=null) { draft=input.getString(); input=null; display.setCurrent(chat); return; }
            if(d==chat) chat=null;
            if(d==board) { leave(); return; }
            if(d==code) { code.setString(""); code=null; digits=null; }
            if(d==grid) { grid=null; display.setCurrent(home); return; }
            if(grid!=null && (d==list || list==null)) { list=null; rows=null; show(grid); return; }
            if(d==list && !mode.equals("S") && !mode.equals("N") && !mode.equals("K")) { sources(); return; }
            if(d==list && mode.equals("N")) { saved(); return; }
            if(d!=list && list!=null) display.setCurrent(list);
            else if("near".equals(service)) saved();
            else { list=null; rows=null; display.setCurrent(home); }
            return;
        }
        if(d==methods) { method(); return; }
        if(c==store) {
            if(d!=list) save();
            else if(rows!=null && rows.length>0) { storing=true; choose(list.selection()); }
            return;
        }
        if(c==check) { fetch("status"); return; }
        if(c==next || c==pair) {
            try {
                String s=code.getString();
                if(s.length()!=5 || s.charAt(0)=='-' || Integer.parseInt(s)>65535) {
                    code.setTitle("Block "+(digits.length()/5+1)+" prüfen");
                    code.setString("");
                    return;
                }
                digits.append(s);
                code.setString("");
                if(digits.length()<40) {
                    code.setTitle("Block "+(digits.length()/5+1)+"/8 · 5 Ziffern");
                    if(digits.length()==35) { code.removeCommand(next); code.addCommand(pair); }
                    return;
                }
                connect(digits.toString());
            } catch(Exception ex) {
                clear();
                message("Kopplung fehlgeschlagen. Eingabe und Speicher prüfen.");
            }
            return;
        }
        if(System.currentTimeMillis()>=expiry) {
            clear();
            message("Sitzung abgelaufen. Neu koppeln.");
        } else if(c==close) fetch("close");
        else if(c==send) submit();
        else if(c==ask) question();
        else if(c==fresh) fetch("chat new");
        else if((c==Departures.direction || c==Departures.homeward) && d==board) {
            String ref="near".equals(service)?"near "+command.substring(5):"saved "+board.reference+" "+board.page();
            if(c==Departures.homeward) new HomeRoute(display,link,board,ref).start();
            else new DirectionPicker(display,link,board).open(ref);
        }
        else if(c==favorite && d==board) {
            String request="near".equals(service)?"fav near "+command.substring(5):"fav saved "+board.reference+" "+board.page();
            new StopFavorite(display,link,board,this).open(request);
        }
        else if(c==nearby) { kept=board; service="near"; locate(); }
        else if(c==finish) fetch("done "+rows[selected][0]);
        else if(c==calendarMonth) month(0,0);
        else if(c==appointments && grid!=null && d==grid) grid.openDay();
        else if(c==agenda) { grid=null; reload(); }
        else if(d==list && (c==openList || c==details)) choose(list.selection());
        else if(c==reload) reload();
    }

    void month(int value,int selectedDay) {
        if(busy) return;
        focus=selectedDay;
        fetch("month "+value);
    }

    void day(int day) {
        if(!busy) fetch("day "+day);
    }

    void filterBoard(String prefix) {
        if(busy || board==null) return;
        fetch("bus".equals(service)?"bus":command,prefix);
    }

    void reload() {
        if(busy) return;
        if("bus".equals(service)) fetch("bus");
        else if("contacts".equals(service)) fetch("contacts new");
        else if("chat".equals(service)) fetch("chat");
        else if("near".equals(service)) {
            if(board!=null) fetch(command);
            else locate();
        }
        else if(list!=null && "tasks".equals(service) && "S".equals(mode)) fetch("refreshOverview");
        else fetch("open "+service);
    }

    void sources() {
        if(busy) return;
        if(grid!=null) { list=null; rows=null; show(grid); }
        else fetch("sources");
    }

    void move(int absolute) {
        if(busy) return;
        boolean people="contacts".equals(service);
        int offset=Math.max(0,absolute-(people && list!=null && absolute<list.offset()?20:3));
        target=absolute-offset;
        fetch((people?"people ":"window ")+offset);
    }

    void choose(int i) {
        if(busy || rows==null || i>=rows.length) return;
        if(mode.equals("S")) { fetch("list "+rows[i][0]); return; }
        if(mode.equals("K")) { fetch("person "+rows[i][0]); return; }
        if(mode.equals("N")) { boardPage=0; board=null; fetch("stop "+rows[i][0]); return; }
        selected=i;
        boolean task=mode.equals("T");
        Form card=new Form(task?"Aufgabe":"Termin");
        StringItem name=new StringItem(null,rows[i][2]);
        name.setFont(Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_MEDIUM));
        card.append(name);
        if(rows[i][1].length()>0) card.append("\n"+(task?"Fällig ":"")+rows[i][1]);
        card.append("\n"+title);
        if(task) {
            card.append("\n\nBei Google abhaken?");
            card.addCommand(finish);
        }
        show(card);
    }

    static String[] split(String text,char delimiter) {
        int count=1;
        for(int i=0;i<text.length();i++) if(text.charAt(i)==delimiter) count++;
        String[] parts=new String[count];
        int pos=0;
        for(int i=0;i<count;i++) {
            int end=text.indexOf(delimiter,pos);
            if(end<0) end=text.length();
            parts[i]=text.substring(pos,end);
            pos=end+1;
        }
        return parts;
    }

    private void departures(String text) {
        if(boardPage<0) return;  // Closed during a refresh.
        if(!text.startsWith("B\t")) {
            if(board!=null) board.note("Abruf fehlgeschlagen");
            else message(text.startsWith("E\t") ? text.substring(2) : "Server aktualisieren.");
            return;
        }
        Departures fresh;
        try { fresh=new Departures(this,text,board==null?boardPage:board.page()); }
        catch(RuntimeException bad) { message("Antwort unvollständig. Neu laden."); return; }
        board=fresh;
        board.filter=rideFilter;
        board.addCommand(reload);
        board.addCommand(favorite);
        if("bus".equals(service)) board.addCommand(nearby);
        show(board);
    }

    private void contact(String text) {
        boolean direct=storing;
        storing=false;
        if(!text.startsWith("V\t")) { message(text.startsWith("E\t")?text.substring(2):"Server aktualisieren."); return; }
        person=text;
        if(direct) { save(); return; }
        String[] lines=split(text,'\n');
        Form card=new Form("Kontakt");
        StringItem name=new StringItem(null,split(lines[0],'\t')[1]);
        name.setFont(Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_MEDIUM));
        card.append(name);
        for(int i=1;i<lines.length;i++) {
            String[] part=split(lines[i],'\t');
            StringItem item=new StringItem(part[1],part[2]);
            item.setLayout(Item.LAYOUT_NEWLINE_BEFORE|Item.LAYOUT_NEWLINE_AFTER);
            card.append(item);
        }
        card.addCommand(store);
        show(card);
    }

    private void save() {
        if(stored.contains(person)) { message("Diesen Kontakt hast du gerade schon gespeichert."); return; }
        busy=true;
        message("Speichere im Telefon …");
        new Thread(new AddressBook(this,person)).start();
    }

    void saved(final boolean done,final String text) {
        display.callSerially(new Runnable() {
            public void run() {
                busy=false;
                if(done) stored.addElement(person);
                message(text);
            }
        });
    }

    private void result(String text) {
        if(home instanceof HomeScreen && ("tasks".equals(service) ||
                ("calendar".equals(service) && text.startsWith("M\t")) ||
                // Stops nearby and chosen directions are a passing look, not the usual departures.
                (command.equals("bus") && rideFilter.length()==0)))
            ((HomeScreen)home).summary(text);
        if(command.startsWith("person ")) { contact(text); return; }
        if(board(command)) { departures(text); return; }
        if("chat".equals(service) && !command.equals("close")) { chatted(text); return; }
        list=null;
        rows=null;
        if(command.equals("close")) {
            if(expiry==Long.MAX_VALUE) {
                try { DeviceLink.forget(); }
                catch(Exception ex) { message("Löschen fehlgeschlagen. Am PC widerrufen."); return; }
            }
            clear();
            message(text.equals("OK") ? "Getrennt." : "Lokal getrennt. Am PC widerrufen.");
        } else if(text.startsWith("P\t")) {
            proof=text.substring(2);
            showProof();
        } else if(command.equals("status") && (text.equals("REMEMBER") || text.equals("TEMP"))) {
            if(text.equals("REMEMBER")) {
                try { link.save(); expiry=Long.MAX_VALUE; }
                catch(Exception ex) { message("Speichern fehlgeschlagen. Speicher prüfen und erneut versuchen."); return; }
            }
            proof=null;
            message(expiry==Long.MAX_VALUE ? "Gespeichert. Automatisch verbunden." : "Für 30 Minuten verbunden.");
        } else if(text.startsWith("E\t")) message(text.substring(2));
        else if(text.startsWith("M\t")) {
            grid=new MonthView(this,text,focus);
            grid.addCommand(agenda);
            grid.addCommand(appointments);
            show(grid);
        }
        else if(text.equals("OK")) message("Aufgabe bei Google abgehakt.");
        else {
            String[] lines=split(text,'\n');
            String[] header=split(lines[0],'\t');
            mode=header[0];
            int start=Integer.parseInt(header[1]);
            int total=Integer.parseInt(header[2]);
            title=header[3];
            rows=new String[lines.length-1][];
            for(int i=0;i<rows.length;i++) rows[i]=split(lines[i+1],'\t');
            boolean done=command.startsWith("done ");
            int cursor=done?selected:command.startsWith("window ") || command.startsWith("people ")?target:0;
            list=new Agenda(this,service,mode,title,rows,start,total,cursor,done?"Bei Google abgehakt":null);
            if(mode.equals("K")) {
                list.letters(header[4]);
                if(rows.length>0) { list.addCommand(details); list.addCommand(store); }
                list.addCommand(reload);
            } else if(grid==null) {
                if(service.equals("calendar")) {
                    list.addCommand(calendarMonth);
                    if(mode.equals("S")) list.addCommand(reload);
                    else if(rows.length>0) list.addCommand(details);
                } else {
                    if(rows.length>0) list.addCommand(mode.equals("T")?details:openList);
                    list.addCommand(reload);
                }
            } else list.addCommand(agenda);
            show(list);
        }
    }

    public void run() {
        String reply;
        try {
            if(command.equals("refreshOverview")) {
                // The server can reopen the last list automatically. Stay in the picker.
                reply=link.send("open tasks");
                if(reply.startsWith("T\t")) reply=link.send("sources");
            } else {
                if(command.startsWith("ask ")) for(int i=0;i<outgoing.length;i++)
                    if(!link.send("say "+i+" "+outgoing[i]).equals("OK")) throw new Exception();
                reply=link.send(rideFilter+(command.equals("bus")?"bus 3":command));
            }
        }
        catch(Exception ex) {
            if(command.equals("pair")) clear();
            reply=command.startsWith("done ") ? "E\tÄnderung unbestätigt. Neu laden und prüfen." :
                  "E\tKeine sichere Antwort. Verbindung und Kopplung prüfen.";
        }
        final String text=reply;
        display.callSerially(new Runnable() {
            public void run() {
                busy=false;
                if(link==null && !command.equals("pair")) { display.setCurrent(home); return; }
                result(text);
            }
        });
    }
}
