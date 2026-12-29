import javax.microedition.lcdui.*;

/** Edit one stop without changing the filters of the map or nearby board. */
final class StopFavorite implements CommandListener {
    private final Display display;
    private final DeviceLink link;
    private final Departures board;
    private final PhonePlanner owner;
    private final Command save=new Command("Speichern",Command.OK,1);
    private final Command remove=new Command("Entfernen",Command.SCREEN,2);
    private final Command confirm=new Command("Ja, entfernen",Command.OK,1);
    private final Command back=new Command("Zurück",Command.BACK,1);
    private List lines;
    private String token,name;

    StopFavorite(Display display,DeviceLink link,Departures board,PhonePlanner owner) {
        this.display=display; this.link=link; this.board=board; this.owner=owner;
    }

    void open(String request) { send(request,true); }

    public void commandAction(Command c,Displayable d) {
        if(c==back) display.setCurrent(d==lines?(Displayable)board:lines);
        else if(c==remove && d==lines) {
            Form ask=new Form("Favorit entfernen");
            ask.append(name+" auch im Dashboard aus den Favoriten entfernen?");
            ask.addCommand(confirm); ask.addCommand(back);
            ask.setCommandListener(this);
            display.setCurrent(ask);
        } else if(c==confirm && d!=lines) send("fav del "+token,false);
        else if(c==save && d==lines) {
            StringBuffer mask=new StringBuffer();
            int count=0;
            for(int i=(lines.size()-1)/4;i>=0;i--) {
                int bits=0;
                for(int j=0;j<4 && 4*i+j<lines.size();j++) {
                    if(lines.isSelected(4*i+j)) { bits|=1<<j; count++; }
                }
                mask.append("0123456789abcdef".charAt(bits));
            }
            if(count<1 || count>40) warn("Bitte 1 bis 40 Richtungen wählen.",lines);
            else send("fav save "+token+" "+mask.toString(),false);
        }
    }

    private void warn(String text,Displayable next) {
        display.setCurrent(new Alert("Favorit",text,null,AlertType.WARNING),next);
    }

    private String load(String request) throws Exception {
        int total=0;
        do {
            String answer=link.send(request);
            if(answer.startsWith("E\t")) return answer.substring(2);
            String[] rows=PhonePlanner.split(answer,'\n');
            String[] h=PhonePlanner.split(rows[0],'\t');
            if(!"F".equals(h[0]) || rows.length<2) return "Server aktualisieren.";
            if(lines==null) {
                token=h[1]; name=h[3]; total=Integer.parseInt(h[4]);
                if(total<1 || total>256) return "Auswahl ungültig.";
                lines=new List(name,Choice.MULTIPLE);
                lines.setFitPolicy(Choice.TEXT_WRAP_ON);
                lines.addCommand(save); lines.addCommand(back);
                if("1".equals(h[2])) lines.addCommand(remove);
                if(h.length>5 && h[5].length()>0) lines.setTicker(new Ticker(h[5]));
                lines.setCommandListener(this);
            }
            if(!token.equals(h[1]) || lines.size()+rows.length-1>total) return "Bitte neu laden.";
            for(int i=1;i<rows.length;i++) {
                int at=lines.append(rows[i].substring(2),null);
                lines.setSelectedIndex(at,rows[i].charAt(0)=='1');
            }
            request="fav page "+token+" "+lines.size();
        } while(lines.size()<total);
        return null;
    }

    private void send(final String request,final boolean reading) {
        final Form waitView=new Form("Favorit");
        waitView.append(reading?"Lade Linien und Richtungen …":"Aktualisiere Favoriten …");
        display.setCurrent(waitView);
        new Thread(new Runnable() {
            public void run() {
                String error=null;
                try {
                    if(reading) error=load(request);
                    else {
                        String reply=link.send(request);
                        if(!"OK".equals(reply)) error=reply.startsWith("E\t")?reply.substring(2):"Bitte neu laden.";
                    }
                } catch(Exception e) { error="Keine Bestätigung. Bitte neu laden und prüfen."; }
                final String problem=error;
                display.callSerially(new Runnable() {
                    public void run() {
                        if(display.getCurrent()!=waitView) return;
                        if(problem!=null) warn(problem,board);
                        else if(reading) display.setCurrent(lines);
                        else if(owner!=null) owner.favoriteChanged();
                        else { display.setCurrent(board); board.note("Favoriten aktualisiert"); }
                    }
                });
            }
        }).start();
    }
}
