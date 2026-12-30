import javax.microedition.lcdui.*;
import java.util.Calendar;

/** Four presentations of the same launcher. Each index is a RetroHub service. */
final class HomeScreen extends Canvas {
    static final String[] STYLES={"Icon-Raster","Dashboard","Kacheln","Walkman-Karussell","Klassische Liste"};
    static final int CLASSIC=4;
    static final String DEFAULT="012345678";
    private String order=DEFAULT;
    private static final int[] ACCENT={0xffcf68,0x93bdff,0x76ebc3,0xff9189,0x77d6ff,0x97e5d7,0xfab27f,0xc3a3ff,0xbfe0a8};
    private static final String[] HINT={"Vorhersage","Monatsansicht","Meine Listen","Fahrplan","Adressbuch","Chat öffnen","Fotos sichern","Mediathek","Offline und online"};
    private static final int WHITE=0xf5f8ff, SOFT=0xb6c4df, PANEL=0x1b253e;
    private final RetroHub owner;
    private final List apps;
    private final Font normal=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
    private final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
    private final Font big=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_MEDIUM);
    private final int line=Math.max(normal.getHeight(),bold.getHeight());
    private final Image[] icons=new Image[9];
    private final Image[] gridIcons=new Image[9];
    private Image large;
    private int largeIndex=-1;
    private int first,visible=5,day;
    int style,index;
    private final String[] info=new String[9];
    private final String[] shortInfo=new String[9];
    private long busUntil;
    int preview=2;
    static final String[] PREVIEWS={"Aus","Ohne Termintitel","Mit Termintiteln"};
    private int shift;
    private boolean animating;

    HomeScreen(RetroHub owner,List apps) {
        this.owner=owner; this.apps=apps;
        for(int i=0;i<9;i++) icons[i]=apps.getImage(i);
        date();
    }

    private void date() {
        int today=Calendar.getInstance().get(Calendar.DAY_OF_MONTH);
        if(today==day) return;
        day=today;
        info[1]=shortInfo[1]=null;
        Image icon=Image.createImage(30,30);
        Graphics g=icon.getGraphics();
        g.setColor(0x4185ef); g.fillRect(0,0,30,30);
        g.setColor(0xfbbc04); g.fillRect(26,5,4,20);
        g.setColor(0x35a85a); g.fillRect(4,26,22,4);
        g.setColor(0xea4435); g.fillRect(25,25,5,5);
        g.setColor(0xffffff); g.fillRect(4,5,22,21);
        Font f=bold.stringWidth("28")<=22 && bold.getHeight()<=21?bold:normal;
        g.setFont(f); g.setColor(0x2559b4);
        g.drawString(""+day,15,5+(21-f.getHeight())/2,Graphics.TOP|Graphics.HCENTER);
        icons[1]=icon;
        gridIcons[1]=null;
        if(largeIndex==1) largeIndex=-1;
    }

    void select(int layout,int app) {
        synchronized(this) {
            style=layout; index=app; first=0; shift=0;
        }
        repaint();
    }

    void update(int app,String value,String compact) {
        info[app]=value; shortInfo[app]=compact;
        repaint();
    }

    void weather(String data) {
        String value=null,compact=null,sky="Heiter";
        try {
            if(data!=null && data.length()>0) {
                String[] lines=PhonePlanner.split(RetroHub.places(data)[0],'\n');
                if(lines.length>2) {
                    int split=lines[2].indexOf(" · ");
                    if(split>0) {
                        compact=lines[2].substring(0,split);
                        sky=lines[2].substring(split+3);
                        value=compact+" · "+lines[0];
                    }
                }
            }
        } catch(Exception ignored) {}
        icons[0]=owner.sky(sky);
        gridIcons[0]=null;
        if(largeIndex==0) largeIndex=-1;
        update(0,value,compact);
    }

    void reset() {
        for(int i=0;i<9;i++) info[i]=shortInfo[i]=null;
        icons[7]=apps.getImage(7);
        gridIcons[7]=null;
        largeIndex=-1;
        repaint();
    }

    void podcast(PodcastFiles.Track track) {
        if(track==null || track.url.length()==0 || track.seconds<=0) {
            icons[7]=apps.getImage(7);
            update(7,null,null);
        } else {
            String time=PodcastFiles.clock(track.seconds);
            if(track.image!=null) icons[7]=scale(track.image,26);
            else icons[7]=apps.getImage(7);
            update(7,track.show+" · "+time,time);
        }
        gridIcons[7]=null;
        largeIndex=-1;
    }

    // Only keep short summaries in RAM. Invalid or unavailable data leaves the normal app label.
    void summary(String data) {
        if(preview==0 || data==null) return;
        try {
            String[] lines=PhonePlanner.split(data,'\n');
            String[] head=PhonePlanner.split(lines[0],'\t');
            if(head[0].equals("M")) {
                int today=Integer.parseInt(head[3]);
                if(today==0) return;
                String[] row=PhonePlanner.split(lines[today],'\t');
                int count=Integer.parseInt(row[0]);
                String s=count==0?"Heute frei":count==1?"1 Termin":count+" Termine";
                String compact=s;
                if(preview==2 && row.length>3) {
                    Calendar clock=Calendar.getInstance();
                    int now=clock.get(Calendar.HOUR_OF_DAY)*60+clock.get(Calendar.MINUTE);
                    for(int i=3;i<row.length;i+=2) {
                        String event=row[i];
                        if(event.length()>5 && event.charAt(2)==':') {
                            int minutes=Integer.parseInt(event.substring(0,2))*60+Integer.parseInt(event.substring(3,5));
                            if(minutes<now) continue;
                            compact=event.substring(0,5);
                            s=event;
                            break;
                        }
                        if(i==3) s=event;
                    }
                }
                update(1,s,compact);
            } else if(head[0].equals("T")) {
                String s=head[2]+" offen";
                update(2,s+" · "+head[3],s);
            } else if(head[0].equals("S")) {
                if(info[2]!=null && info[2].indexOf(" offen")>=0) return;
                String s=head[2]+(head[2].equals("1")?" Liste":" Listen");
                update(2,s,s);
            } else if(head[0].equals("B")) {
                int best=1440;
                String[] next=null;
                // The server names the stop closest to home. Without an address all of them count.
                int only=head.length>3?Integer.parseInt(head[3]):-1, stop=-1;
                for(int i=1;i<lines.length;i++) {
                    String[] r=PhonePlanner.split(lines[i],'\t');
                    if(r[0].equals("H")) { stop++; continue; }
                    if(only>=0 && stop!=only || r.length<5 || r[3].equals("X")) continue;
                    int minutes=Integer.parseInt(r[2]);
                    if(minutes>=0 && minutes<best) { best=minutes; next=r; }
                }
                if(next==null) { update(3,null,null); return; }
                busUntil=System.currentTimeMillis()+(best+1)*60000L;
                String s=next[0]+"  "+next[1];
                update(3,s+"  "+next[4],s);
            }
        } catch(RuntimeException ignored) {}
    }

    private String hint(int app,boolean compact) {
        String value=compact?shortInfo[app]:info[app];
        if(value==null || (app==3 && System.currentTimeMillis()>busUntil)) return HINT[app];
        return value;
    }

    private static Image scale(Image src,int size) {
        if(src==null || src.getWidth()==size) return src;
        int w=src.getWidth(),h=src.getHeight();
        int[] pixels=new int[w*h],out=new int[size*size];
        src.getRGB(pixels,0,w,0,0,w,h);
        for(int y=0;y<size;y++) for(int x=0;x<size;x++)
            out[y*size+x]=pixels[(y*h/size)*w+x*w/size];
        return Image.createRGBImage(out,size,size,true);
    }

    private void icon(Graphics g,int app,int x,int y,int size) {
        Image im=icons[app];
        if(size<0) {
            if(gridIcons[app]==null) gridIcons[app]=scale(im,32);
            im=gridIcons[app];
        } else if(size>0) {
            if(largeIndex!=app || large==null || large.getWidth()!=size) {
                large=scale(im,size); largeIndex=app;
            }
            im=large;
        }
        if(im!=null) g.drawImage(im,x,y,Graphics.HCENTER|Graphics.VCENTER);
    }

    private void text(Graphics g,String s,Font f,int x,int y,int width,int color,boolean center) {
        if(f.stringWidth(s)>width) {
            int n=s.length();
            while(n>0 && f.substringWidth(s,0,n)+f.stringWidth("...")>width) n--;
            s=s.substring(0,n)+"...";
        }
        g.setColor(color); g.setFont(f);
        g.drawString(s,x,y,Graphics.TOP|(center?Graphics.HCENTER:Graphics.LEFT));
    }

    private void card(Graphics g,int app,int x,int y,int w,int h) {
        boolean on=app==index;
        g.setColor(on?0x324469:PANEL);
        g.fillRoundRect(x,y,w,h,12,12);
        if(on) {
            g.setColor(ACCENT[app]);
            g.drawRoundRect(x,y,w-1,h-1,12,12);
        }
    }

    static boolean validOrder(String value) {
        if(value==null || value.length()==0 || value.length()>9) return false;
        for(int i=0;i<value.length();i++) {
            char c=value.charAt(i);
            if(c<'0' || c>'8' || value.indexOf(c)!=i) return false;
        }
        return true;
    }

    int appAt(int pos) { return order.charAt(pos)-'0'; }
    int slot() { return order.indexOf('0'+index); }

    void arrange(String value,List classic,boolean keep) {
        if(!validOrder(value)) return;
        int previous=style==CLASSIC?appAt(classic.getSelectedIndex()):index;
        synchronized(this) {
            order=value;
            first=0;
            index=keep && value.indexOf('0'+previous)>=0?previous:appAt(0);
        }
        classic.deleteAll();
        for(int i=0;i<value.length();i++) {
            int id=appAt(i);
            classic.append(apps.getString(id),apps.getImage(id));
        }
        classic.setSelectedIndex(slot(),true);
        repaint();
    }

    protected void keyPressed(int key) {
        if(key>=KEY_NUM1 && key<=KEY_NUM9) {
            int number=key-KEY_NUM1;
            if(number<order.length()) { index=appAt(number); repaint(); owner.launch(); }
            return;
        }
        int a=getGameAction(key);
        if(a==FIRE) { owner.launch(); return; }
        if(a!=LEFT && a!=RIGHT && a!=UP && a!=DOWN) return;
        int d=a==LEFT || a==UP?-1:1;
        boolean vertical=a==UP || a==DOWN;
        int pos=slot(),count=order.length();
        if(count==1) return;
        if(vertical && (style==0 || style==2)) {
            int columns=style==0?3:2;
            int cells=((count+columns-1)/columns)*columns;
            do { pos=(pos+columns*d+cells)%cells; } while(pos>=count);
        } else pos=(pos+d+count)%count;
        index=appAt(pos);
        if(style==3) slide(d);
        repaint();
    }

    protected void keyRepeated(int key) {
        if(key>=KEY_NUM0 && key<=KEY_NUM9) return;
        int a=getGameAction(key);
        if(a==LEFT || a==RIGHT || a==UP || a==DOWN) keyPressed(key);
    }

    private void slide(int d) {
        shift=36*d;
        if(animating) return;
        animating=true;
        new Thread(new Runnable() {
            public void run() {
                for(int n=0;n<5;n++) {
                    try { Thread.sleep(32); } catch(InterruptedException ignored) {}
                    owner.frame(n==4);
                }
            }
        }).start();
    }

    void frame(boolean last) {
        shift=last?0:shift/2;
        if(last) animating=false;
        if(isShown()) repaint();
    }

    protected void showNotify() { date(); }
    protected void paint(Graphics g) { draw(g,getWidth(),getHeight()); }

    synchronized void draw(Graphics g,int w,int h) {
        int top=line+10,accent=ACCENT[index];
        g.setColor(0x0d1528); g.fillRect(0,0,w,h);
        text(g,style==1?"Heute":"RetroHub",bold,9,4,w-80,WHITE,false);
        int count=order.length(),pos=slot();
        String counter=style==1 || style==2?(pos+1)+" / "+count:RetroHub.VERSION;
        text(g,counter,normal,w-9-normal.stringWidth(counter),4,74,SOFT,false);
        if(style==0) {
            int step=(h-top-2*line-7)/3;
            for(int j=0;j<count;j++) {
                int i=appAt(j);
                int x=w*(2*(j%3)+1)/6,y=top+(j/3)*step;
                card(g,i,x-w/6+4,y,w/3-8,step-3);
                icon(g,i,x,y+step/2-1,i==index?Math.max(20,Math.min(42,step-8)):step>=39?-1:0);
                text(g,""+(j+1),normal,x-w/6+7,y+1,18,i==index?accent:0x9caecc,false);
            }
            int y=top+3*step+2;
            g.setColor(0x32405b); g.drawLine(8,y,w-8,y);
            text(g,apps.getString(index),bold,w/2,y+3,w-12,accent,true);
            text(g,hint(index,false),normal,w/2,y+3+line,w-12,WHITE,true);
        } else if(style==1) {
            visible=Math.max(1,Math.min(5,(h-top)/Math.max(34,2*line+4)));
            int step=(h-top)/visible;
            first=Math.max(pos-visible+1,Math.min(first,pos));
            for(int j=0;j<visible && first+j<count;j++) {
                int i=appAt(first+j),y=top+j*step;
                card(g,i,5,y,w-10,step-2);
                icon(g,i,25,y+step/2,0);
                text(g,apps.getString(i),bold,46,y+step/2-line-1,w-58,ACCENT[i],false);
                text(g,hint(i,false),normal,46,y+step/2-1,w-58,WHITE,false);
            }
        } else if(style==2) {
            int rows=Math.max(1,Math.min(3,(h-top)/Math.max(55,2*line+15)));
            first=Math.max(pos/2-rows+1,Math.min(first,pos/2));
            int step=(h-top)/rows;
            for(int j=0;j<rows*2 && 2*first+j<count;j++) {
                int i=appAt(2*first+j),x=4+j%2*(w/2),y=top+j/2*step;
                card(g,i,x,y,w/2-8,step-4);
                icon(g,i,x+20,y+18,0);
                text(g,apps.getString(i),bold,x+36,y+18-line/2,w/2-46,WHITE,false);
                text(g,hint(i,true),normal,x+9,y+step-line-12,w/2-24,ACCENT[i],false);
            }
        } else {
            int cy=top+(h-top-2*line-38)/2;
            int radius=Math.min(54,cy-top-2);
            for(int r=radius;r>0;r-=3) {
                int k=(radius-r)*75/Math.max(1,radius);
                g.setColor(((accent>>16)*k/100+13),((accent>>8&255)*k/100+21),((accent&255)*k/100+40));
                g.fillArc(w/2-r+shift,cy-r,2*r,2*r,0,360);
            }
            if(count>2) icon(g,appAt((pos+count-1)%count),w/7+shift,cy,0);
            if(count>1) icon(g,appAt((pos+1)%count),w-w/7+shift,cy,0);
            icon(g,index,w/2+shift,cy,Math.max(24,Math.min(58,radius+4)));
            text(g,apps.getString(index),big,w/2,h-2*line-36,w-14,WHITE,true);
            text(g,hint(index,false),normal,w/2,h-line-28,w-14,accent,true);
            for(int i=0;i<count;i++) {
                g.setColor(i==pos?accent:0x495674);
                g.fillRoundRect((w-count*15)/2+15*i,h-14,i==pos?12:5,5,5,5);
            }
        }
    }
}
