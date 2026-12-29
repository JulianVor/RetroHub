import java.util.Hashtable;
import java.util.Vector;
import javax.microedition.lcdui.*;

/** Uploaded photos from the cloud. The server shrinks them to the screen, so mobile data is enough. */
final class Gallery extends Canvas implements CommandListener,Runnable {
    private static final int COLUMNS=3, ROWS=3, KEEP=200000;
    private static final int BACK=0x0d1528, SOFT=0xb6c4df, EMPTY=0x1b253e;
    private final Display display;
    private final Displayable home;
    private final DeviceLink link;
    private final Command back=new Command("Zurück",Command.BACK,1);
    private final Command look=new Command("Ansehen",Command.SCREEN,0);
    private final Command larger=new Command("Zoom",Command.SCREEN,0);
    private final Command rotate=new Command("Drehen",Command.SCREEN,1);
    private final Command reload=new Command("Neu laden",Command.SCREEN,2);
    private final Font normal=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
    private final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
    int total=-1,index;
    boolean full,loading;
    String problem;
    /** Request whose picture is on the screen. */
    String shown="";
    private String token,failed="";
    private boolean closed,renew,again;
    private Image picture;
    private String[] days=new String[0];
    private int[][] sizes=new int[0][];
    private int turn,zoom=1,stepX,stepY,ahead=1;
    private long pressed;
    /** Encoded pictures by request, oldest first. */
    private final Hashtable cache=new Hashtable();
    private final Vector order=new Vector();
    private int cached;

    Gallery(Display display,Displayable home,DeviceLink link) {
        this.display=display; this.home=home; this.link=link;
        addCommand(back);
        addCommand(reload);
        setCommandListener(this);
    }

    /** "Fotos" offers both directions. */
    static void menu(final Display display,final Displayable home,final DeviceLink link) {
        final List list=new List("Fotos",Choice.IMPLICIT);
        list.append("Hochgeladene ansehen",null);
        list.append("Neue hochladen (WLAN)",null);
        final Command back=new Command("Zurück",Command.BACK,1);
        list.addCommand(back);
        list.setCommandListener(new CommandListener() {
            public void commandAction(Command c,Displayable d) {
                if(c==back) display.setCurrent(home);
                else if(c==List.SELECT_COMMAND) {
                    if(list.getSelectedIndex()==0) new Gallery(display,list,link).begin();
                    else new PhotoSync(display,home,list,link).begin();
                }
            }
        });
        display.setCurrent(list);
    }

    void begin() {
        display.setCurrent(this);
        new Thread(this).start();
    }

    private int line() { return Math.max(normal.getHeight(),bold.getHeight()); }
    private int tile(int w,int h) { return Math.max(40,Math.min(160,Math.min(w/COLUMNS,(h-2*line()-10)/ROWS))); }
    private int offset(int i) { return i/(COLUMNS*ROWS)*(COLUMNS*ROWS); }

    private String sheet(int offset) { return "gallery sheet "+token+" "+offset+" "+tile(getWidth(),getHeight())+" "+ROWS; }

    private String photo(int i,boolean plain) {
        int z=plain?1:zoom, x=0, y=0;
        if(z>1) {
            x=over(0)*stepX/Math.max(1,steps(0));
            y=over(1)*stepY/Math.max(1,steps(1));
        }
        return "gallery view "+token+" "+i+" "+screen(0)+" "+screen(1)+" "+turn+" "+z+" "+x+" "+y;
    }

    private int screen(int axis) { return Math.max(100,Math.min(480,axis==0?getWidth():getHeight())); }

    /** Pixels of the enlarged photo outside the screen. */
    private int over(int axis) {
        int[] size=index<sizes.length?sizes[index]:null;
        long w=size==null || size[0]<1?4:size[turn], h=size==null || size[1]<1?3:size[1-turn];
        long sw=screen(0)*zoom, sh=screen(1)*zoom;
        // The photo touches the box on its tighter side.
        long part=axis==0?Math.min(sw,sh*w/h):Math.min(sh,sw*h/w);
        return (int)Math.max(0,part-screen(axis));
    }

    /** Moves of half a screen from one edge to the other. */
    private int steps(int axis) { return (over(axis)*2+screen(axis)-1)/screen(axis); }

    private String need() { return full?photo(index,false):sheet(offset(index)); }

    private String next() {
        if(full) {
            int i=index+ahead;
            return zoom>1 || i<0 || i>=total?null:photo(i,true);
        }
        int at=offset(index)+COLUMNS*ROWS;
        return at<total?sheet(at):null;
    }

    public void run() {
        while(true) {
            String want;
            boolean early=false;
            synchronized(this) {
                while(true) {
                    if(closed) return;
                    if(renew) { renew=false; total=-1; failed=""; cache.clear(); order.removeAllElements(); cached=0; picture=null; shown=""; want=null; break; }
                    if(total<0 && problem==null) { want=null; break; }
                    if(total>0) {
                        want=need();
                        if(!want.equals(shown) && !want.equals(failed)) break;
                        if(want.equals(shown)) {
                            want=next();
                            if(want!=null && !cache.containsKey(want) && !want.equals(failed)) { early=true; break; }
                        }
                    }
                    try { wait(); } catch(InterruptedException ex) { return; }
                }
                loading=!early;
            }
            repaint();
            String error=null;
            try {
                if(want==null) error=list();
                else {
                    byte[] data=get(want);
                    int cut=0;
                    while(data[cut]!='\n') cut++;
                    if(!early) {
                        Image image=Image.createImage(data,cut+1,data.length-cut-1);
                        if(data[0]=='S') label(want,new String(data,0,cut,"UTF-8"));
                        synchronized(this) { picture=image; shown=want; problem=null; again=false; }
                    }
                }
            } catch(Refusal ex) { error=ex.getMessage(); }
            catch(OutOfMemoryError ex) { synchronized(this) { cache.clear(); order.removeAllElements(); cached=0; } error="Zu wenig Speicher."; }
            catch(Exception ex) { error="Keine Verbindung zum Server."; }
            synchronized(this) {
                loading=false;
                if(error!=null) {
                    if(want!=null) failed=want;
                    // The server forgets its list after a restart. Ask once more on our own.
                    if(want!=null && !again && error.equals("Bitte Fotos neu laden.")) again=renew=true;
                    else if(!early) problem=error;
                }
            }
            repaint();
        }
    }

    private static final class Refusal extends Exception {
        Refusal(String text) { super(text); }
    }

    private String list() throws Exception {
        String ask=token==null?"gallery":"gallery new";
        for(int n=0;n<60 && !closed;n++) {
            String reply=link.send(ask);
            if(reply.startsWith("E\t")) return reply.substring(2);
            if(!reply.equals("WAIT")) {
                String[] head=PhonePlanner.split(reply,'\t');
                if(!head[0].equals("G") || head.length!=3) return "Server aktualisieren.";
                synchronized(this) {
                    int count=Integer.parseInt(head[2]);
                    token=head[1];
                    days=new String[count];
                    sizes=new int[count][];
                    index=Math.max(0,Math.min(index,count-1));
                    problem=null;
                    total=count;
                }
                display.callSerially(new Runnable() {
                    public void run() { commands(); }
                });
                return null;
            }
            ask="gallery";
            Thread.sleep(n<3?700:1500);
        }
        return "Google Fotos antwortet nicht.";
    }

    private byte[] get(String want) throws Exception {
        synchronized(this) {
            byte[] old=(byte[])cache.get(want);
            if(old!=null) return old;
        }
        byte[] data=link.fetch(want);
        if(data.length>1 && data[0]=='E' && data[1]=='\t') throw new Refusal(new String(data,2,data.length-2,"UTF-8"));
        if(data.length<4 || data[0]!='S' && data[0]!='I') throw new Refusal("Server aktualisieren.");
        synchronized(this) {
            cache.put(want,data);
            order.addElement(want);
            cached+=data.length;
            while(cached>KEEP && order.size()>1) {
                byte[] gone=(byte[])cache.remove(order.elementAt(0));
                order.removeElementAt(0);
                if(gone!=null) cached-=gone.length;
            }
        }
        return data;
    }

    private void label(String want,String text) {
        String[] rows=PhonePlanner.split(text,'\t'), part=PhonePlanner.split(want,' ');
        int at=Integer.parseInt(part[3]);
        for(int i=1;i<rows.length && at+i-1<days.length;i++) {
            String[] item=PhonePlanner.split(rows[i],',');
            days[at+i-1]=item[0];
            sizes[at+i-1]=new int[]{Integer.parseInt(item[1]),Integer.parseInt(item[2])};
        }
    }

    private void commands() {
        removeCommand(look); removeCommand(larger); removeCommand(rotate);
        if(total>0) {
            addCommand(full?larger:look);
            if(full) addCommand(rotate);
        }
    }

    /** The picture of another view must not stay as if it were the new one. */
    private void change() {
        failed="";
        problem=null;
        notifyAll();
        repaint();
    }

    private void full(boolean on) {
        full=on;
        zoom=1;
        picture=null;
        shown="";
        commands();
        setFullScreenMode(on);
        synchronized(this) { change(); }
    }

    public void commandAction(Command c,Displayable d) {
        if(c==back) {
            if(full && zoom>1) synchronized(this) { zoom=1; change(); }
            else if(full) full(false);
            else {
                synchronized(this) { closed=true; notifyAll(); }
                display.setCurrent(home);
            }
        } else if(c==reload) again();
        else if(c==look) { if(!full && total>0) full(true); }
        else if(c==larger) zoom();
        else if(c==rotate) rotate();
    }

    private void again() {
        synchronized(this) { problem=null; renew=token!=null; change(); }
    }

    private void zoom() {
        // The middle key may arrive as key and as command.
        long now=System.currentTimeMillis();
        if(!full || total<1 || now-pressed<250) return;
        pressed=now;
        synchronized(this) {
            zoom=zoom==4?1:zoom*2;
            stepX=steps(0)/2;
            stepY=steps(1)/2;
            change();
        }
    }

    private void rotate() {
        if(!full) return;
        synchronized(this) { turn=1-turn; zoom=1; change(); }
    }

    protected void keyPressed(int key) {
        if(key==KEY_NUM0) { if(full) rotate(); else again(); return; }
        if(total<1) return;
        int a=getGameAction(key);
        if(key==KEY_NUM5 || a==FIRE) {
            if(full) zoom();
            else { pressed=System.currentTimeMillis(); full(true); }
            return;
        }
        int x=a==LEFT?-1:a==RIGHT?1:0, y=a==UP?-1:a==DOWN?1:0;
        if(x==0 && y==0) return;
        synchronized(this) {
            if(full && zoom>1) {
                stepX=Math.max(0,Math.min(steps(0),stepX+x));
                stepY=Math.max(0,Math.min(steps(1),stepY+y));
            } else {
                int to=index+x+(full?0:COLUMNS*y);
                if(!full && y>0 && to>=total && offset(total-1)>offset(index)) to=total-1;
                if(to<0 || to>=total) return;
                if(full && x!=0) ahead=x;
                index=to;
            }
            change();
        }
    }

    protected void keyRepeated(int key) {
        int a=getGameAction(key);
        if(key!=KEY_NUM5 && key!=KEY_NUM0 && a!=FIRE) keyPressed(key);
    }

    protected void sizeChanged(int w,int h) { synchronized(this) { notifyAll(); } repaint(); }

    protected void paint(Graphics g) { draw(g,getWidth(),getHeight()); }

    void draw(Graphics g,int w,int h) {
        Image image;
        boolean current;
        synchronized(this) {
            image=picture;
            current=total>0 && shown.equals(need());
        }
        int line=line();
        String day=index<days.length && days[index]!=null?days[index]:"";
        if(full) {
            g.setColor(0);
            g.fillRect(0,0,w,h);
            if(image!=null) g.drawImage(image,w/2,h/2,Graphics.HCENTER|Graphics.VCENTER);
            boolean room=image!=null && (h-image.getHeight())/2>line+4;
            if(current && !room) return;
            g.setColor(0x101c30);
            g.fillRect(0,h-line-5,w,line+5);
            String text=problem!=null?problem:total<1?"Lade Fotoliste …":!current?"Lade "+(index+1)+"/"+total+" …":(index+1)+"/"+total+"  "+day;
            String keys=problem!=null?"":zoom>1?"5 Zoom":"5 Zoom  0 Drehen";
            int kw=normal.stringWidth(keys);
            Departures.label(g,normal,text,5,h-line-2,w-kw-15,problem!=null?0xffb345:0xffffff);
            Departures.label(g,normal,keys,w-kw-5,h-line-2,kw,SOFT);
            return;
        }
        g.setColor(BACK);
        g.fillRect(0,0,w,h);
        Departures.label(g,bold,"Meine W995-Fotos",6,3,w-70,0xffffff);
        if(total>0) {
            String count=(index+1)+"/"+total;
            int cw=normal.stringWidth(count);
            Departures.label(g,normal,count,w-cw-6,3,cw,SOFT);
        }
        int tile=tile(w,h), left=(w-COLUMNS*tile)/2, top=line+5;
        if(total>0) {
            int first=offset(index), here=Math.min(COLUMNS*ROWS,total-first);
            if(current && image!=null) g.drawImage(image,left,top,Graphics.LEFT|Graphics.TOP);
            else {
                g.setColor(EMPTY);
                for(int i=0;i<here;i++) g.fillRect(left+i%COLUMNS*tile+1,top+i/COLUMNS*tile+1,tile-2,tile-2);
            }
            int at=index-first, x=left+at%COLUMNS*tile, y=top+at/COLUMNS*tile;
            g.setColor(0xffc650);
            for(int i=0;i<3;i++) g.drawRect(x+i,y+i,tile-1-2*i,tile-1-2*i);
        } else {
            String text=problem!=null?problem:total==0?"Noch keine Fotos hochgeladen. Zurück und „Neue hochladen“ wählen.":"Lade Fotoliste …";
            HomeRoute.wrap(g,normal,text,10,top+15,w-20,line);
        }
        String foot=total<1?(problem==null?"":"0  Neu laden"):problem!=null?problem:!current?"Lade Vorschau …":day;
        Departures.label(g,normal,foot,6,h-line-3,w-12,problem!=null && total>0?0xffb345:SOFT);
    }
}
