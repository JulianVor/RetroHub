import java.util.*;
import javax.microedition.lcdui.*;

/** Draws one offline map. All positions are world pixels at zoom 16. */
final class MapView extends Canvas implements Runnable {
    private static final int LAND=0xf6f3ec, NONE=0xd4d4d4, TILE=256;
    private final Maps owner;
    final MapStore.Area area;
    int cx,cy,zoom;
    private final Font small=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
    private final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
    private final Hashtable tiles=new Hashtable();
    private final Vector order=new Vector();
    private int room=14,wide,high;
    private boolean closed;
    private Object track;
    boolean follow,fixed;
    private boolean arrived;
    int gx,gy;
    private int accuracy;
    private float speed,course=-1;
    String note;
    private long noteUntil;
    String pin;
    int px,py;

    MapView(Maps owner,MapStore.Area area) {
        this.owner=owner; this.area=area;
        wide=getWidth(); high=getHeight();
        if(area.viewZoom>=10 && area.viewZoom<=area.max) { cx=area.viewX; cy=area.viewY; zoom=area.viewZoom; }
        else whole(240);
        if(!"".equals(area.version)) return;
        say("Karte ist noch unvollständig");
    }

    void begin() { new Thread(this).start(); }

    synchronized void close() {
        closed=true;
        gps(false);
        tiles.clear();
        order.removeAllElements();
        notifyAll();
    }

    void say(String text) { note=text; noteUntil=System.currentTimeMillis()+5000; repaint(); }

    private void whole(int width) {
        cx=area.x; cy=area.y;
        zoom=area.max;
        while(zoom>10 && 2*area.reach()>>16-zoom>width) zoom--;
    }

    void whole() { follow=false; whole(getWidth()); wake(); }

    void show(String name,int x,int y) {
        follow=false;
        pin=name; px=x; py=y; cx=x; cy=y;
        zoom=Math.min(area.max,Math.max(zoom,15));
        wake();
    }

    private void wake() {
        int reach=area.reach()*5/4;
        cx=Math.max(area.x-reach,Math.min(area.x+reach,cx));
        cy=Math.max(area.y-reach,Math.min(area.y+reach,cy));
        synchronized(this) { notifyAll(); }
        repaint();
    }

    // ---- keys

    protected void keyPressed(int key) {
        if(key==KEY_NUM1 || key==KEY_STAR || key==-37) { closer(-1); return; }
        if(key==KEY_NUM3 || key==KEY_POUND || key==-36) { closer(1); return; }
        if(key==KEY_NUM0) { whole(); return; }
        if(key==KEY_NUM5) { locate(); return; }
        int dx=key==KEY_NUM4?-1:key==KEY_NUM6?1:0,dy=key==KEY_NUM2?-1:key==KEY_NUM8?1:0;
        if(dx==0 && dy==0) {
            if(key>=KEY_NUM0 && key<=KEY_NUM9) return;
            int a=getGameAction(key);
            if(a==FIRE) { locate(); return; }
            dx=a==LEFT?-1:a==RIGHT?1:0;
            dy=a==UP?-1:a==DOWN?1:0;
        }
        if(dx==0 && dy==0) return;
        follow=false;
        cx+=dx*56<<16-zoom;
        cy+=dy*56<<16-zoom;
        wake();
    }

    protected void keyRepeated(int key) {
        int a=key>=KEY_NUM0 && key<=KEY_NUM9 || key==KEY_STAR || key==KEY_POUND?0:getGameAction(key);
        if(a!=FIRE) { if(a!=0 || key==KEY_NUM2 || key==KEY_NUM4 || key==KEY_NUM6 || key==KEY_NUM8) keyPressed(key); }
    }

    private void closer(int step) {
        int next=zoom+step;
        if(next<10 || next>area.max) { say(step>0?"Näher geht es nicht":"Weiter weg geht es nicht"); return; }
        zoom=next;
        wake();
    }

    // ---- GPS

    /** Middle key: switch GPS on, or return to the own position. */
    void locate() {
        if(track==null) { gps(true); return; }
        if(!fixed) return;
        if(outside()) { say("Du bist außerhalb dieser Karte"); return; }
        follow=true; cx=gx; cy=gy;
        wake();
    }

    /** Own position known and on this map. */
    boolean here() { return fixed && !outside(); }

    boolean tracking() { return track!=null; }

    void gps(boolean on) {
        if(on==(track!=null)) return;
        fixed=follow=arrived=false;
        if(!on) { Object old=track; track=null; note=null; MapTrack.stop(old); repaint(); return; }
        if(System.getProperty("microedition.location.version")==null) { say("Dieses Gerät bietet Apps kein GPS an."); return; }
        follow=true;
        track=MapTrack.start(this);
        note="GPS sucht Satelliten …"; noteUntil=Long.MAX_VALUE;
        repaint();
    }

    void gpsFailed(final String text) {
        owner.later(new Runnable() { public void run() { if(!closed && track!=null) { gps(false); say(text); } } });
    }

    void searching(final int satellites) {
        owner.later(new Runnable() {
            public void run() {
                if(closed || track==null) return;
                note=fixed?"GPS-Empfang verloren":satellites<0?"GPS sucht Satelliten …":"GPS sucht, Satelliten: "+satellites;
                noteUntil=Long.MAX_VALUE;
                repaint();
            }
        });
    }

    private boolean outside() {
        int reach=area.reach()*5/4;
        return Math.abs(gx-area.x)>reach || Math.abs(gy-area.y)>reach;
    }

    void located(final double lat,final double lon,final int metres,final float moving,final float direction) {
        owner.later(new Runnable() {
            public void run() {
                if(closed || track==null) return;
                gx=worldX(lon); gy=worldY(lat);
                accuracy=metres; speed=moving; course=direction;
                boolean first=!fixed;
                fixed=true;
                if(first || noteUntil==Long.MAX_VALUE) note=null;
                if(outside()) {
                    if(first) say("Du bist "+distance(gx,gy,area.x,area.y)+" von der Kartenmitte entfernt, außerhalb dieser Karte");
                } else if(follow) {
                    cx=gx; cy=gy;
                    if(!arrived && zoom<15) zoom=Math.min(15,area.max);
                    arrived=true;
                }
                wake();
            }
        });
    }

    static int worldX(double lon) { return (int)((lon+180)/360*(1<<24)); }

    static int worldY(double lat) {
        double s=Math.sin(Math.toRadians(lat));
        return (int)((.5-ln((1+s)/(1-s))/(4*Math.PI))*(1<<24));
    }

    /** CLDC has no logarithm. */
    static double ln(double v) {
        int two=0;
        while(v>1.5) { v/=2; two++; }
        while(v<.75) { v*=2; two--; }
        double t=(v-1)/(v+1),square=t*t,sum=0;
        for(int n=1;n<30;n+=2) { sum+=t/n; t*=square; }
        return 2*sum+two*.6931471805599453;
    }

    String distance(int ax,int ay,int bx,int by) {
        double dx=ax-bx,dy=ay-by;
        int metres=(int)(Math.sqrt(dx*dx+dy*dy)*area.micro/1000000);
        if(metres<1000) return metres/10*10+" m";
        return metres<20000?metres/1000+","+metres%1000/100+" km":metres/1000+" km";
    }

    // ---- tiles

    private static Long key(int zoom,int x,int y) { return new Long((long)zoom<<40|(long)x<<20|y); }

    /** The missing visible tile closest to the middle, as {zoom, x, y}. */
    private synchronized int[] next() throws InterruptedException {
        while(!closed) {
            int z=zoom,x=cx>>16-z,y=cy>>16-z,w=wide/2,h=high/2;
            int[] best=null;
            int far=Integer.MAX_VALUE;
            for(int ty=y-h>>8;ty<=y+h>>8;ty++) for(int tx=x-w>>8;tx<=x+w>>8;tx++) {
                if(tiles.containsKey(key(z,tx,ty))) continue;
                int d=Math.abs(tx*TILE+128-x)+Math.abs(ty*TILE+128-y);
                if(d<far) { far=d; best=new int[]{z,tx,ty}; }
            }
            if(best!=null) return best;
            wait();
        }
        return null;
    }

    public void run() {
        try {
            int[] t;
            while((t=next())!=null) {
                Object tile="none";
                try {
                    Image im=MapStore.tile(area,t[0],t[1],t[2]);
                    if(im!=null) tile=im;
                } catch(OutOfMemoryError full) {
                    synchronized(this) { tiles.clear(); order.removeAllElements(); room=6; }
                    System.gc();
                    Thread.sleep(200);
                    continue;
                } catch(SecurityException denied) { failed("Lesen der Speicherkarte wurde nicht erlaubt."); }
                catch(Exception broken) { failed("Kartenteil nicht lesbar. Speicherkarte prüfen oder Karte neu laden."); }
                Long key=key(t[0],t[1],t[2]);
                synchronized(this) {
                    if(closed) return;
                    tiles.put(key,tile);
                    order.addElement(key);
                    while(order.size()>room) { tiles.remove(order.elementAt(0)); order.removeElementAt(0); }
                }
                repaint();
            }
        } catch(InterruptedException ignored) {}
    }

    private void failed(final String text) {
        owner.later(new Runnable() { public void run() { if(!closed) say(text); } });
    }

    // ---- drawing

    protected void paint(Graphics g) { draw(g,getWidth(),getHeight()); }

    void draw(Graphics g,int w,int h) {
        if(w!=wide || h!=high) synchronized(this) { wide=w; high=h; notifyAll(); }
        int x=(cx>>16-zoom)-w/2,y=(cy>>16-zoom)-h/2;
        for(int ty=y>>8;ty<=y+h-1>>8;ty++) for(int tx=x>>8;tx<=x+w-1>>8;tx++) {
            Object tile;
            synchronized(this) {
                Long key=key(zoom,tx,ty);
                tile=tiles.get(key);
                // Recently shown tiles stay longest.
                if(tile!=null && order.removeElement(key)) order.addElement(key);
            }
            int left=tx*TILE-x,top=ty*TILE-y;
            if(tile instanceof Image) g.drawImage((Image)tile,left,top,Graphics.TOP|Graphics.LEFT);
            else { g.setColor(tile==null?LAND:NONE); g.fillRect(left,top,TILE,TILE); }
        }
        if(pin!=null) marker(g,(px>>16-zoom)-x,(py>>16-zoom)-y);
        if(fixed) me(g,(gx>>16-zoom)-x,(gy>>16-zoom)-y);
        scale(g,w,h);
        String top=note!=null && System.currentTimeMillis()<noteUntil?note:fixed && follow?"± "+accuracy+" m · "+(int)(speed*3.6f+.5f)+" km/h":pin;
        if(top!=null) banner(g,top,w);
    }

    private void marker(Graphics g,int x,int y) {
        g.setColor(0xffffff); g.fillArc(x-9,y-25,18,18,0,360); g.fillTriangle(x-8,y-13,x+8,y-13,x,y+2);
        g.setColor(0xd8232a); g.fillArc(x-7,y-23,14,14,0,360); g.fillTriangle(x-6,y-13,x+6,y-13,x,y);
        g.setColor(0xffffff); g.fillArc(x-3,y-19,6,6,0,360);
    }

    private void me(Graphics g,int x,int y) {
        int r=(int)(accuracy*1000000L/Math.max(1,area.micro))>>16-zoom;
        g.setColor(0x2f6fe0);
        if(r>9 && r<400) g.drawArc(x-r,y-r,2*r,2*r,0,360);
        if(course>=0 && speed>.8f) {
            double a=Math.toRadians(course),s=Math.sin(a),c=Math.cos(a);
            g.fillTriangle((int)(x+20*s),(int)(y-20*c),(int)(x+8*c),(int)(y+8*s),(int)(x-8*c),(int)(y-8*s));
        }
        g.setColor(0xffffff); g.fillArc(x-8,y-8,16,16,0,360);
        g.setColor(0x2f6fe0); g.fillArc(x-6,y-6,12,12,0,360);
    }

    private void scale(Graphics g,int w,int h) {
        String source="© OpenMapTiles © OpenStreetMap";
        g.setFont(small);
        int line=small.getHeight(),width=small.stringWidth(source)+4;
        g.setColor(0xffffff); g.fillRect(w-width,h-line,width,line);
        g.setColor(0x505050); g.drawString(source,w-2,h-line,Graphics.TOP|Graphics.RIGHT);
        // The longest round distance that fits into 70 pixels.
        long most=70L*area.micro*(1<<16-zoom)/1000000;
        int step=1;
        while(step*10<=most) step*=10;
        int metres=most>=5*step?5*step:most>=2*step?2*step:step;
        int size=(int)(metres*1000000L/Math.max(1,area.micro)>>16-zoom);
        String text=metres<1000?metres+" m":metres/1000+" km";
        int y=h-line-6;
        g.setColor(0xffffff); g.fillRect(4,y-line-2,Math.max(size,small.stringWidth(text))+6,line+7);
        g.setColor(0x303030);
        g.drawString(text,7,y-line-1,Graphics.TOP|Graphics.LEFT);
        g.fillRect(7,y,size,2); g.fillRect(7,y-3,1,5); g.fillRect(6+size,y-3,1,5);
    }

    private void banner(Graphics g,String text,int w) {
        g.setFont(bold);
        int line=bold.getHeight();
        Vector rows=new Vector();
        while(text.length()>0) {
            int n=text.length();
            if(bold.stringWidth(text)>w-12) {
                while(n>1 && bold.substringWidth(text,0,n)>w-12) n--;
                int space=text.lastIndexOf(' ',n);
                if(space>0) n=space;
            }
            rows.addElement(text.substring(0,n).trim());
            text=text.substring(n).trim();
        }
        g.setColor(0x0d1528); g.fillRect(0,0,w,rows.size()*line+6);
        g.setColor(0xf5f8ff);
        for(int i=0;i<rows.size();i++) g.drawString((String)rows.elementAt(i),w/2,3+i*line,Graphics.TOP|Graphics.HCENTER);
    }
}
