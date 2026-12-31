import javax.microedition.lcdui.*;

/** Shared drawing primitives. No full-screen bitmaps or custom fonts on the phone. */
abstract class PodcastCanvas extends Canvas {
    static final int BG=0x101324, CARD=0x1c2138, TEXT=0xf6f6ff, SOFT=0xbac4df;
    static final int LILAC=0xc0adff, MINT=0x6cebc7, GOLD=0xffcc79, RED=0xff9999;
    final Font normal=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
    final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
    final int line=Math.max(normal.getHeight(),bold.getHeight());

    void label(Graphics g,String s,Font f,int x,int y,int width,int color) {
        if(width<=0) return;
        if(f.stringWidth(s)>width) {
            int n=s.length();
            while(n>0 && f.substringWidth(s,0,n)+f.stringWidth("...")>width) n--;
            s=s.substring(0,n)+"...";
        }
        g.setFont(f); g.setColor(color);
        g.drawString(s,x,y,Graphics.TOP|Graphics.LEFT);
    }

    void wave(Graphics g,int x,int y,int color) {
        g.setColor(color);
        for(int i=0;i<5;i++) {
            int r=i==1?7:i==3?5:i==2?4:2;
            g.fillRect(x+3*i,y-r,2,r*2+1);
        }
    }

    void header(Graphics g,int w,int h,String title,String right) {
        g.setColor(BG); g.fillRect(0,0,w,h);
        wave(g,8,6+line/2,LILAC);
        int end=w-8-normal.stringWidth(right);
        label(g,title,bold,28,6,end-33,TEXT);
        label(g,right,normal,end,6,w-end,LILAC);
    }

    void tile(Graphics g,int w,int y,int height,boolean active) {
        g.setColor(active?0x383261:CARD);
        g.fillRoundRect(4,y,w-10,height,12,12);
        if(active) {
            g.setColor(LILAC);
            g.drawRoundRect(4,y,w-11,height-1,12,12);
        }
    }

    void cover(Graphics g,PodcastFiles.Track t,int x,int cy) {
        Image image=t.image;
        if(image!=null) g.drawImage(image,x,cy,Graphics.LEFT|Graphics.VCENTER);
        else {
            g.setColor(0x504587); g.fillRoundRect(x,cy-22,44,44,9,9);
            g.setColor(0xe4ddff);
            for(int j=0;j<7;j++) {
                int r=3+((j*7)%11);
                g.fillRect(x+6+5*j,cy-r,3,r*2);
            }
        }
    }

    int stateColor(int seconds) { return seconds<0?MINT:seconds>0?GOLD:0xc2cbff; }

    void bar(Graphics g,int w,int y,int now,int total,int color) {
        int length=w-24;
        g.setColor(0x3e4263); g.fillRoundRect(12,y,length,5,5,5);
        if(total<=0) return;
        int n=(int)((long)length*Math.min(total,Math.max(0,now))/total);
        g.setColor(color);
        if(n>0) g.fillRoundRect(12,y,n,5,5,5);
        g.fillArc(8+n,y-2,9,9,0,360);
    }
}

final class PodcastPanel extends PodcastCanvas {
    static final int LIBRARY=0, SHOWS=1, DETAIL=2, PLAYER=3, DOWNLOAD=4, WAIT=5, DELETE=6;
    private final Podcasts owner;
    private final int mode;
    private final PodcastFiles.Track track;
    private final String[][] items;
    PodcastFiles.Track[] covers;
    private int index,first,visible=3,scroll,overflow;
    private int now,total;
    boolean active,failed;
    String note="";
    Command primary;

    PodcastPanel(Podcasts owner,int mode,PodcastFiles.Track track,String[][] items,int index) {
        this.owner=owner; this.mode=mode; this.track=track; this.items=items; this.index=index;
        if(mode==SHOWS) {
            covers=new PodcastFiles.Track[items.length];
            for(int i=0;i<items.length;i++) {
                PodcastFiles.Track art=new PodcastFiles.Track();
                art.id=items[i][0]; art.slot=i;
                art.showTag=items[i].length>3?items[i][3]:"-";
                art.tried=art.showTag.equals("-");
                covers[i]=art;
            }
        }
        if(track!=null) now=Math.max(0,track.seconds);
    }

    void loadShows() {
        first=Math.max(index-visible+1,Math.min(first,index));
        int size=Math.min(visible,covers.length-first);
        PodcastFiles.Track[] view=new PodcastFiles.Track[size];
        System.arraycopy(covers,first,view,0,size);
        owner.loadPictures(view);
    }

    int selection() { return index; }
    void action(Command next) {
        if(primary!=null) removeCommand(primary);
        primary=next;
        addCommand(next);
        repaint();
    }

    void update(int position,int duration) {
        now=Math.max(0,position); total=duration;
        repaint();
    }

    protected void keyPressed(int key) {
        if((mode==PLAYER || mode==DETAIL) && owner.key(this,mode==PLAYER,key)) return;
        int a=getGameAction(key);
        if(mode==PLAYER && (a==LEFT || a==RIGHT)) {
            owner.skip(this,a==LEFT?-10:10);
            return;
        }
        if(a==FIRE || (a==RIGHT && items!=null)) {
            if(primary!=null) owner.commandAction(primary,this);
            return;
        }
        if(a!=UP && a!=DOWN) return;
        int d=a==UP?-1:1;
        if(items!=null) {
            index=(index+d+items.length)%items.length;
            if(mode==SHOWS) loadShows();
        }
        else scroll=Math.max(0,Math.min(overflow,scroll+d));
        repaint();
    }

    protected void keyRepeated(int key) {
        int a=getGameAction(key);
        if(a==UP || a==DOWN) keyPressed(key);
    }

    protected void paint(Graphics g) { draw(g,getWidth(),getHeight()); }

    private void symbol(Graphics g,int x,int y,int kind) {
        int color=kind==0?GOLD:kind==1?MINT:LILAC;
        g.setColor(kind==0?0x533c30:kind==1?0x17464b:0x493979);
        g.fillRoundRect(x-19,y-19,38,38,14,14);
        g.setColor(color);
        if(kind==0) {
            g.drawArc(x-12,y-12,24,24,125,285);
            g.fillTriangle(x-3,y-6,x-3,y+6,x+6,y);
        } else if(kind==1) {
            g.fillRect(x-1,y-11,3,13);
            g.fillTriangle(x-7,y-1,x+7,y-1,x,y+6);
            g.fillRect(x-10,y+9,21,2);
        } else {
            g.drawArc(x-12,y-12,24,24,-40,260);
            g.drawArc(x-8,y-8,16,16,-38,256);
            g.fillArc(x-3,y-3,7,7,0,360);
            g.fillRoundRect(x-2,y+5,5,8,4,4);
        }
    }

    private void menu(Graphics g,int w,int h) {
        boolean root=mode==LIBRARY;
        header(g,w,h,root?"Podcasts":"Abos",root?"":(index+1)+" / "+items.length);
        int top=line+16;
        visible=Math.max(1,Math.min(3,(h-top)/Math.max(49,2*line+8)));
        int step=(h-top)/visible;
        first=Math.max(index-visible+1,Math.min(first,index));
        int end=Math.min(items.length,first+visible);
        for(int i=first;i<end;i++) {
            int y=top+(i-first)*step,cy=y+(step-5)/2;
            tile(g,w,y,step-5,index==i);
            if(root) symbol(g,33,cy,i);
            else if(covers[i].image!=null) cover(g,covers[i],11,cy);
            else symbol(g,33,cy,2);
            label(g,items[i][1],bold,62,cy-line-1,w-87,TEXT);
            label(g,items[i][2]+(root?"":" offen"),normal,62,cy+1,w-86,SOFT);
            g.setColor(index==i?TEXT:0x797e9f);
            g.drawLine(w-21,cy-4,w-17,cy);
            g.drawLine(w-17,cy,w-21,cy+4);
        }
    }

    private void title(Graphics g,int w,int y,int room) {
        int lines=Math.max(1,room/line),i=0;
        String s=track.title;
        while(s.length()>0) {
            int n=s.length();
            while(n>1 && bold.substringWidth(s,0,n)>w-30) n--;
            if(n<s.length()) {
                int space=s.lastIndexOf(' ',n);
                if(space>n/2) n=space;
            }
            if(i>=scroll && i<scroll+lines)
                label(g,s.substring(0,n),bold,12,y+(i-scroll)*line,w-30,TEXT);
            i++; s=s.substring(n).trim();
        }
        overflow=Math.max(0,i-lines);
        if(overflow>0) {
            g.setColor(0x444969); g.fillRect(w-9,y,3,room);
            g.setColor(LILAC); g.fillRect(w-9,y+(room-7)*scroll/overflow,3,7);
        }
    }

    // Decorative scale, coloured by elapsed time. No audio decoding or sampling.
    private void timeline(Graphics g,int w,int y,int radius,int accent) {
        int length=w-24;
        int played=total>0?(int)((long)length*Math.min(now,total)/total):0;
        for(int i=0;i<length;i+=4) {
            int k=i/4;
            int r=2+((k*17+k*k*7)%23)*(radius-2)/23;
            g.setColor(i<played?accent:0x464d73);
            g.fillRoundRect(12+i,y-r,2,r*2,2,2);
        }
        if(total>0) {
            g.setColor(TEXT);
            g.fillRect(12+played,y-radius-1,2,2*radius+2);
        }
    }

    void draw(Graphics g,int w,int h) {
        if(items!=null) { menu(g,w,h); return; }
        boolean play=mode==PLAYER, loading=mode==DOWNLOAD;
        String name=play?(active?"Wiedergabe":"Pausiert"):loading?"Download":
                    mode==DELETE?"MP3 löschen?":mode==WAIT?"Podcasts":"Folgendetails";
        header(g,w,h,name,track==null?"":track.date);
        if(mode==WAIT) {
            wave(g,w/2-7,h/2-16,MINT);
            label(g,note,normal,Math.max(6,(w-normal.stringWidth(note))/2),h/2,w-12,TEXT);
            return;
        }
        int top=line+14,box=Math.max(54,2*line+10),cy=top+box/2;
        tile(g,w,top,box,false);
        cover(g,track,11,cy);
        label(g,track.show,bold,64,cy-line,w-77,TEXT);
        String status=play?(active?"Läuft":"Pause"):loading?(total>0?now+" %":"Vorbereitung"):track.status();
        int accent=play?MINT:loading?LILAC:stateColor(track.seconds);
        if(play) {
            g.setColor(accent);
            int y=cy+line/2;
            if(active) g.fillTriangle(65,y-5,65,y+5,73,y);
            else { g.fillRect(65,y-5,3,10); g.fillRect(70,y-5,3,10); }
            status=active?"Wiedergabe läuft":"Angehalten";
        }
        label(g,status,normal,play?79:64,cy,w-(play?90:77),accent);
        int foot=h-2*line-14;
        int room=foot-top-box-10;
        int radius=play?Math.min(14,(room-2*line)/2):0;
        title(g,w,top+box+7,room-(radius>=6?radius*2:0));
        if(mode==DELETE) {
            label(g,"Auch aus dem Walkman.",normal,12,foot,w-20,RED);
            label(g,"Hörstand bleibt erhalten.",normal,12,foot+line,w-20,SOFT);
        } else if(play || loading) {
            if(radius>=6) timeline(g,w,foot+3-radius,radius,accent);
            else bar(g,w,foot+3,now,total,accent);
            String left=loading?note:PodcastFiles.clock(now);
            String right=play && total>0?PodcastFiles.clock(total):"";
            int x=w-12-normal.stringWidth(right);
            label(g,left,normal,12,foot+12,x-14,SOFT);
            label(g,right,normal,x,foot+12,w-x,SOFT);
            if(play) {
                String hint="< 10 s >";
                int pos=(w-normal.stringWidth(hint))/2;
                if(pos>=16+normal.stringWidth(left) && w-pos<=x-4)
                    label(g,hint,bold,(w-bold.stringWidth(hint))/2,foot+12,w,MINT);
            }
        } else {
            g.setColor(0x373c55); g.drawLine(12,foot,w-12,foot);
            boolean offline=track.url.length()>0;
            symbol(g,31,foot+line+6,offline?0:1);
            label(g,offline?"Offline verfügbar":"MP3 laden",bold,58,foot+6,w-66,offline?GOLD:MINT);
            label(g,offline?"Im Musikordner":"WLAN / Mobilfunk",normal,58,foot+6+line,w-66,SOFT);
        }
        if(failed) {
            g.setColor(0x522441); g.fillRect(0,h-line-5,w,line+5);
            label(g,"Hörstand nicht gespeichert",normal,7,h-line-3,w-12,RED);
        }
    }
}
