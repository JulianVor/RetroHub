import java.util.Timer;
import java.util.TimerTask;
import java.util.Vector;
import javax.microedition.lcdui.*;

/** Connections from the open stop to the home address of the dashboard. Details need no further traffic. */
final class HomeRoute extends Canvas implements CommandListener,Runnable {
    private final Display display;
    private final DeviceLink link;
    private final Displayable board;
    private final String query;
    private final Command back=new Command("Zurück",Command.BACK,1);
    private final Command details=new Command("Details",Command.SCREEN,0);
    private final Command reload=new Command("Neu laden",Command.SCREEN,1);
    private final Font normal=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
    private final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
    /** Per connection its C row, followed by the steps. */
    String[][][] trips=new String[0][][];
    String problem;
    boolean busy,open;
    int selected;
    private String clock="",stop="",source="";
    private long loaded;
    private int first,visible=1,scroll,hidden;
    private Timer timer;

    HomeRoute(Display display,DeviceLink link,Displayable board,String ref) {
        this.display=display; this.link=link; this.board=board;
        query="home "+ref;
        addCommand(back);
        addCommand(reload);
        setCommandListener(this);
    }

    void start() {
        display.setCurrent(this);
        load();
    }

    private void load() {
        if(busy) return;
        busy=true;
        repaint();
        new Thread(this).start();
    }

    public void run() {
        String reply;
        try { reply=link.send(query); }
        catch(Exception ex) { reply="E\tServer nicht erreichbar."; }
        final String text=reply;
        display.callSerially(new Runnable() {
            public void run() {
                busy=false;
                try { parse(text); }
                catch(RuntimeException bad) { problem="Antwort unvollständig. Neu laden."; }
                repaint();
            }
        });
    }

    void parse(String text) {
        String[] lines=PhonePlanner.split(text,'\n');
        String[] head=PhonePlanner.split(lines[0],'\t');
        if(!head[0].equals("R")) {
            problem=head[0].equals("E")?head[1]:"Server aktualisieren.";
            return;
        }
        Vector all=new Vector();
        for(int at=1;at<lines.length;) {
            Vector rows=new Vector();
            do {
                String[] row=PhonePlanner.split(lines[at++],'\t');
                if(row.length!=(row[0].equals("V")?10:row[0].equals("C")?5:3)) throw new IllegalArgumentException();
                if(row[0].equals("C")) Integer.parseInt(row[2]);
                if(row[0].equals("V") && row[4].startsWith("L")) Integer.parseInt(row[4].substring(1));
                rows.addElement(row);
            } while(at<lines.length && !lines[at].startsWith("C\t"));
            String[][] trip=new String[rows.size()][];
            rows.copyInto(trip);
            if(!trip[0][0].equals("C")) throw new IllegalArgumentException();
            all.addElement(trip);
        }
        if(all.size()==0) throw new IllegalArgumentException();
        String[][][] fresh=new String[all.size()][][];
        all.copyInto(fresh);
        trips=fresh;
        clock=head[1]; stop=head[2]; source=head[3];
        loaded=System.currentTimeMillis();
        problem=null;
        selected=0;
        show(false);
    }

    private void show(boolean detail) {
        open=detail;
        scroll=0;
        // The middle key opens a connection. Inside one it must not do anything else.
        if(detail || trips.length==0) removeCommand(details);
        else addCommand(details);
    }

    public void commandAction(Command c,Displayable d) {
        if(c==back) {
            if(open) { show(false); repaint(); }
            else display.setCurrent(board);
        } else if(c==reload) load();
        else if(c==details) enter();
    }

    private void enter() {
        if(open || trips.length==0) return;
        show(true);
        repaint();
    }

    protected void keyPressed(int key) {
        if(key==KEY_NUM0) { load(); return; }
        int action=getGameAction(key);
        if(key==KEY_NUM5 || action==FIRE) enter();
        else if(trips.length==0) return;
        else if(open && (action==LEFT || action==RIGHT)) {
            selected=(selected+(action==RIGHT?1:trips.length-1))%trips.length;
            scroll=0;
        } else if(action==DOWN || action==UP) {
            int by=action==DOWN?1:-1;
            if(open) scroll=Math.max(0,Math.min(hidden,scroll+by*2*normal.getHeight()));
            else selected=Math.max(0,Math.min(trips.length-1,selected+by));
        }
        repaint();
    }

    protected void keyRepeated(int key) {
        int action=getGameAction(key);
        if(action==UP || action==DOWN) keyPressed(key);
    }

    protected void showNotify() {
        if(timer!=null) return;
        timer=new Timer();
        timer.schedule(new TimerTask() {
            public void run() { repaint(); }
        },15000L,15000L);
    }

    protected void hideNotify() {
        if(timer!=null) timer.cancel();
        timer=null;
    }

    protected void paint(Graphics g) { draw(g,getWidth(),getHeight()); }

    void draw(Graphics g,int w,int h) {
        int line=Math.max(normal.getHeight(),bold.getHeight());
        int top=Math.max(line+12,34), bottom=h-line-7;
        g.setColor(0x101c30);
        g.fillRect(0,0,w,h);
        house(g,6,top/2-12);
        String count=open?"< "+(selected+1)+"/"+trips.length+" >":"";
        int right=w-7-normal.stringWidth(count);
        Departures.label(g,bold,"Nach Hause",36,(top-line)/2,right-42,0xffffff);
        Departures.label(g,normal,count,right,(top-line)/2,w-right,0xaedaff);
        g.setColor(0x224466);
        g.fillRect(0,top,w,line+5);
        String[] trip=open?trips[selected][0]:null;
        Departures.label(g,normal,open?trip[1]+" - "+trip[3]+"  ·  "+span(trip[4]):stop.length()>0?"ab "+stop:"",7,top+3,w-14,0xffffff);
        top+=line+6;
        int gone=(int)Math.max(0,(System.currentTimeMillis()-loaded)/60000);
        if(trips.length==0) wrap(g,normal,problem!=null && !busy?problem:"Suche Verbindungen …",10,top+18,w-20,line);
        else if(open) legs(g,w,top,bottom,line);
        else overview(g,w,top,bottom,line,gone);
        g.setColor(0x101c30);
        g.fillRect(0,bottom,w,h-bottom);
        boolean warn=trips.length>0 && (problem!=null || gone>2);
        String hint=busy?"Suche Verbindungen …":trips.length==0?"0  Neu laden":problem!=null?problem:
                    "Stand "+clock+(gone>2?" · 0 Neu laden":"  "+source+"  0 Neu");
        Departures.label(g,normal,hint,8,bottom+3,w-16,warn && !busy?0xffb345:0xaedaff);
    }

    private void overview(Graphics g,int w,int top,int bottom,int line,int gone) {
        int height=2*line+12;
        visible=Math.max(1,(bottom-top)/height);
        height=(bottom-top)/visible;
        if(selected<first) first=selected;
        if(selected>=first+visible) first=selected-visible+1;
        for(int i=first;i<trips.length && i<first+visible;i++) {
            String[] head=trips[i][0];
            int y=top+(i-first)*height, ty=y+(height-2*line-6)/2;
            g.setColor(i==selected?0x2b5583:i%2==0?0x1b2c45:0x15243b);
            g.fillRect(0,y,w,height-1);
            if(i==selected) { g.setColor(0xffc650); g.fillRect(0,y,3,height-1); }
            boolean walk=true;
            String[] ride=null;
            for(int k=trips[i].length-1;k>0;k--) if(trips[i][k][0].equals("V")) { walk=false; ride=trips[i][k]; }
            int left=Integer.parseInt(head[2])-gone;
            String wait=walk?"":left<0?"weg":left==0?"jetzt":left<60?"in "+left+" min":"";
            int ww=bold.stringWidth(wait);
            String times=walk?"Zu Fuß":head[1]+" - "+head[3];
            Departures.label(g,bold,times,9,ty,w-ww-20,left<0 && !walk?0x9aa9bd:0xffffff);
            if(ride!=null) state(g,ride[4],16+bold.stringWidth(times),ty,w-ww-7);
            Departures.label(g,bold,wait,w-ww-7,ty,ww,0xffffff);
            String time=span(head[4]);
            int tw=normal.stringWidth(time), x=9, by=ty+line+2, end=w-tw-14;
            Departures.label(g,normal,time,w-tw-7,by+2,tw,0xaedaff);
            for(int k=1;k<trips[i].length;k++) {
                String[] leg=trips[i][k];
                if(!leg[0].equals("V")) continue;
                int bw=Departures.width(bold,leg[1],leg[2]);
                if(x+bw>end) { Departures.label(g,normal,"…",x,by+2,20,0xaedaff); break; }
                Departures.badge(g,bold,leg[1],leg[2],false,x,by,bw,line+4);
                x+=bw+6;
            }
            if(walk) Departures.label(g,normal,"ohne Bus und Bahn",9,by+2,end-9,0xaedaff);
        }
    }

    private void legs(Graphics g,int w,int top,int bottom,int line) {
        String[][] trip=trips[selected];
        int y=top+4-scroll, clipX=g.getClipX(), clipY=g.getClipY(), clipW=g.getClipWidth(), clipH=g.getClipHeight();
        g.clipRect(0,top,w,bottom-top);
        int times=bold.stringWidth("00:00")+14;
        for(int i=1;i<trip.length;i++) {
            String[] leg=trip[i];
            if(leg[0].equals("W")) {
                g.setColor(0x15243b);
                g.fillRect(0,y,w,line+8);
                Departures.label(g,normal,leg[1]+" min",7,y+4,times-7,0xaedaff);
                Departures.label(g,normal,leg[2],times,y+4,w-times-5,0xaedaff);
                y+=line+10;
                continue;
            }
            g.setColor(0x1b2c45);
            g.fillRect(0,y,w,3*line+14);
            Departures.label(g,bold,leg[3],7,y+3,times,0xffffff);
            String track=leg[6].length()>0?"  Steig "+leg[6]:"";
            int tw=normal.stringWidth(track);
            Departures.label(g,bold,leg[5],times,y+3,w-times-tw-5,0xffffff);
            Departures.label(g,normal,track,w-tw-5,y+3,tw,0xaedaff);
            int bw=Departures.width(bold,leg[1],leg[2]), my=y+line+5;
            Departures.badge(g,bold,leg[1],leg[2],false,times,my,bw,line+4);
            state(g,leg[4],7,my+2,times-3);
            Departures.label(g,normal,leg[7],times+bw+6,my+2,w-times-bw-11,0xd1e8ff);
            Departures.label(g,bold,leg[8],7,y+2*line+11,times,0xffffff);
            Departures.label(g,bold,leg[9],times,y+2*line+11,w-times-5,0xffffff);
            y+=3*line+16;
        }
        hidden=Math.max(0,y+scroll-bottom);
        g.setClip(clipX,clipY,clipW,clipH);
        if(hidden>0) {
            int area=bottom-top, bar=Math.max(12,area*area/(area+hidden));
            g.setColor(0xffc650);
            g.fillRect(w-3,top+(area-bar)*Math.min(scroll,hidden)/hidden,3,bar);
        }
    }

    /** Delay next to a time. Without real-time data nothing is claimed. */
    private void state(Graphics g,String state,int x,int y,int end) {
        if(!state.startsWith("L")) return;
        int late=Integer.parseInt(state.substring(1));
        Departures.label(g,normal,late<0?""+late:"+"+late,x,y,end-x,late>2?0xffb345:0x7affbb);
    }

    private static String span(String minutes) {
        int n=Integer.parseInt(minutes);
        return n<60?n+" min":n/60+" h "+(n%60<10?"0":"")+n%60;
    }

    static void wrap(Graphics g,Font normal,String text,int x,int y,int width,int line) {
        String[] words=PhonePlanner.split(text,' ');
        String row="";
        for(int i=0;i<words.length;i++) {
            String next=row.length()==0?words[i]:row+" "+words[i];
            if(row.length()>0 && normal.stringWidth(next)>width) {
                Departures.label(g,normal,row,x,y,width,0xd1e8ff);
                y+=line+2;
                next=words[i];
            }
            row=next;
        }
        Departures.label(g,normal,row,x,y,width,0xd1e8ff);
    }

    private static void house(Graphics g,int x,int y) {
        g.setColor(0x146c83);
        g.fillRect(x,y,26,26);
        g.setColor(0xffc650);
        g.fillTriangle(x+13,y+3,x+3,y+13,x+23,y+13);
        g.fillRect(x+6,y+13,14,9);
        g.setColor(0x143048);
        g.fillRect(x+11,y+15,4,7);
    }
}
