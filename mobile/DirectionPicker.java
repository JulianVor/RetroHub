import javax.microedition.lcdui.*;

/** Temporary destination filter. No changes to the saved line selection. */
final class DirectionPicker implements CommandListener,Runnable {
    private final Display display;
    private final DeviceLink link;
    private final Departures board;
    private final List choices=new List("Richtung wählen",Choice.IMPLICIT);
    private final Command back=new Command("Zurück",Command.BACK,1);
    private final Form waiting=new Form("Richtungen");
    private String query,token;

    DirectionPicker(Display display,DeviceLink link,Departures board) {
        this.display=display; this.link=link; this.board=board;
        choices.append("Alle",null);
        choices.setFitPolicy(Choice.TEXT_WRAP_ON);
        choices.addCommand(back);
        choices.setCommandListener(this);
    }

    void open(String ref) {
        query="dest "+ref;
        waiting.append("Lade Ziele …");
        waiting.addCommand(back);
        waiting.setCommandListener(this);
        display.setCurrent(waiting);
        new Thread(this).start();
    }

    public void commandAction(Command c,Displayable d) {
        display.setCurrent(board);
        if(c==List.SELECT_COMMAND && d==choices) {
            int i=choices.getSelectedIndex();
            board.choose(i==0?"":"to "+token+" "+(i-1)+" ");
        }
    }

    private String load() throws Exception {
        int total;
        do {
            String reply=link.send(query);
            if(reply.startsWith("E\t")) return reply.substring(2);
            String[] rows=PhonePlanner.split(reply,'\n');
            String[] head=PhonePlanner.split(rows[0],'\t');
            if(!"D".equals(head[0])) return "Server aktualisieren.";
            token=head[1];
            total=Integer.parseInt(head[2]);
            if(total==0) return "Keine Ziele verfügbar.";
            if(rows.length<2 || total>9999) return "Bitte neu laden.";
            for(int i=1;i<rows.length;i++) {
                String[] item=PhonePlanner.split(rows[i],'\t');
                int at=choices.append(item[0]+"  ·  "+item[1],null);
                if(item[0].equals(board.target())) choices.setSelectedIndex(at,true);
            }
            query="dest page "+token+" "+(choices.size()-1);
        } while(choices.size()-1<total && display.getCurrent()==waiting);
        return null;
    }

    public void run() {
        String error;
        try { error=load(); }
        catch(Exception ex) { error="Ziele nicht erreichbar."; }
        final String problem=error;
        display.callSerially(new Runnable() {
            public void run() {
                if(display.getCurrent()!=waiting) return;
                if(problem!=null) {
                    choices.deleteAll();
                    choices.append("Alle",null);
                    choices.setTicker(new Ticker(problem));
                }
                display.setCurrent(choices);
            }
        });
    }
}
