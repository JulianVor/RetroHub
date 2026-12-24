import javax.microedition.lcdui.*;

public final class PhonePlanner implements CommandListener,Runnable {
    private final Display display;
    private final Displayable home;
    private final Command back=new Command("Zurück",Command.BACK,1);
    private final Command pair=new Command("Koppeln",Command.OK,1);
    private final Command finish=new Command("Abhaken",Command.OK,1);
    private final Command close=new Command("Trennen",Command.STOP,2);
    private DeviceLink link;
    private String base,service,command,mode,title;
    private boolean busy;
    private int page,selected;
    private TextBox code;
    private StringBuffer digits;
    private final Command next=new Command("Weiter",Command.OK,1);
    private List list;
    private String[][] rows;
    private long expiry;

    public PhonePlanner(Display display,Displayable home) {
        this.display=display;
        this.home=home;
    }

    private void show(Displayable d) {
        d.addCommand(back);
        d.setCommandListener(this);
        display.setCurrent(d);
    }

    private void message(String text) {
        Form f=new Form("Privater Planer");
        f.append(text);
        if(link!=null) f.addCommand(close);
        show(f);
    }

    public void clear() {
        proof=null;
        if(scan!=null) { scan.stop(); scan=null; }
        if(link!=null) link.clear();
        link=null;
        rows=null;
        list=null;
        title=null;
        code=null;
        digits=null;
    }

    public boolean open(String host,int choice) {
        if(busy) return false;
        if(!host.equals(base) || System.currentTimeMillis()>=expiry) clear();
        base=host;
        list=null;
        rows=null;
        if(link==null) {
            try {
                link=DeviceLink.restore(base);
                if(link!=null) expiry=Long.MAX_VALUE;
            } catch(Exception ex) { message("Speicherfehler."); return true; }
        }
        if(link==null) options(false);
        else if(proof!=null) showProof();
        else if(choice==3) {
            message(expiry==Long.MAX_VALUE ? "Automatische Kopplung gespeichert. Trennen löscht die Freigabe." : "Temporär verbunden.");
        } else {
            service=choice==1 ? "calendar" : "tasks";
            fetch(service);
        }
        return true;
    }

    private final Command check=new Command("Prüfen",Command.OK,1);
    private List methods;
    private Scan scan;
    private String proof;

    private void options(boolean failed) {
        methods=new List(failed?"Scan fehlgeschlagen":"W995 koppeln",List.IMPLICIT);
        methods.append("QR scannen",null);
        methods.append("Ziffern eingeben",null);
        show(methods);
    }

    void scanned(final String value,final boolean tried) {
        display.callSerially(new Runnable() {
            public void run() {
                if(scan==null) return;
                scan=null;
                if(value==null) options(tried);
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
        } catch(Exception ex) { clear(); options(true); }
    }

    private void showProof() {
        Form f=new Form("Gerät freigeben");
        f.append("Prüfzahl: "+proof+"\nAm PC eingeben und freigeben. Dann hier Prüfen drücken.");
        f.addCommand(check);
        f.addCommand(close);
        show(f);
    }

    private void method() {
        if(methods.getSelectedIndex()==0) {
            try {
                scan=new Scan(this);
                display.setCurrent(scan);
                new Thread(scan).start();
            } catch(Throwable ex) { scan=null; options(true); }
        } else {
            digits=new StringBuffer(40);
            code=new TextBox("Block 1/8 · 5 Ziffern","",5,TextField.NUMERIC|TextField.PASSWORD);
            code.addCommand(next);
            show(code);
        }
    }

    private void fetch(String cmd) {
        busy=true;
        command=cmd;
        Form f=new Form("RetroHub");
        f.append("Verschlüsselte Anfrage …");
        f.setCommandListener(this);
        display.setCurrent(f);
        new Thread(this).start();
    }

    public void commandAction(Command c,Displayable d) {
        if(busy) return;
        if(c==back) {
            if(d==code) { code.setString(""); code=null; digits=null; }
            if(d!=list && list!=null) display.setCurrent(list);
            else { list=null; rows=null; display.setCurrent(home); }
            return;
        }
        if(d==methods) { method(); return; }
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
        else if(c==finish) fetch("done "+rows[selected][0]);
        else if(d==list) {
            int i=list.getSelectedIndex();
            if(i<0) return;
            if(i>=rows.length) {
                fetch("page "+(list.getString(i).startsWith("+") ? page+1 : page-1));
            } else if(mode.equals("S")) fetch("list "+rows[i][0]);
            else {
                selected=i;
                Form card=new Form(mode.equals("T") ? "Aufgabe" : "Termin");
                card.append(title+"\n"+rows[i][1]+"\n\n"+rows[i][2]);
                if(mode.equals("T")) {
                    card.append("\n\nBei Google als erledigt markieren?");
                    card.addCommand(finish);
                }
                show(card);
            }
        }
    }

    private static String[] split(String text,char delimiter) {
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

    private void result(String text) {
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
        else if(text.equals("OK")) message("Aufgabe bei Google abgehakt.");
        else {
            String[] lines=split(text,'\n');
            String[] header=split(lines[0],'\t');
            mode=header[0];
            page=Integer.parseInt(header[1]);
            title=header[3];
            if(lines.length==1) { message("Keine Einträge · "+title); return; }
            rows=new String[lines.length-1][];
            list=new List(title,List.IMPLICIT);
            list.setFitPolicy(Choice.TEXT_WRAP_ON);
            for(int i=0;i<rows.length;i++) {
                String[] row=split(lines[i+1],'\t');
                rows[i]=row;
                list.append(row.length==2 ? row[1] : row[1]+" · "+row[2],null);
            }
            if(header[2].equals("1")) list.append("+ Weitere",null);
            if(page>0) list.append("- Vorige",null);
            list.addCommand(close);
            show(list);
        }
    }

    public void run() {
        String reply;
        try { reply=link.send(command); }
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
