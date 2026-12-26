import javax.microedition.lcdui.*;
import java.util.Vector;

/** Three compact rows at 240x226. All marks use shapes as well as colours. */
final class PodcastView extends Canvas {
    private final Podcasts owner;
    private final String title;
    private final Vector rows;
    private final int offset,total;
    private final boolean feed;
    private final Font normal=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
    private final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
    private int index,first,visible=3;

    PodcastView(Podcasts owner,String title,Vector rows,int offset,int total,int selected,boolean feed) {
        this.owner=owner; this.title=title; this.rows=rows;
        this.offset=offset; this.total=total; this.feed=feed;
        select(selected);
    }

    int selection() { return index; }
    void select(int selected) {
        index=Math.max(0,Math.min(rows.size()-1,selected));
        first=Math.min(Math.max(0,rows.size()-visible),Math.max(0,index-visible+1));
        repaint();
    }

    protected void keyPressed(int key) {
        if(feed && key==KEY_NUM1) { owner.jump(0); return; }
        if(feed && key==KEY_NUM9) { owner.jump(total-1); return; }
        int a=getGameAction(key);
        if(a==FIRE) { owner.openTrack(); return; }
        int delta=a==UP?-1:a==DOWN?1:a==LEFT?-visible:a==RIGHT?visible:0;
        if(delta==0) return;
        int next=Math.min(total-1,Math.max(0,offset+index+delta));
        if(next<offset || next>=offset+rows.size()) { owner.jump(next); return; }
        index=next-offset;
        first=Math.max(index-visible+1,Math.min(first,index));
        repaint();
        owner.loadArt();
    }

    protected void keyRepeated(int key) {
        if(key!=KEY_NUM1 && key!=KEY_NUM9 && getGameAction(key)!=FIRE) keyPressed(key);
    }

    PodcastFiles.Track visibleTrack(int i) {
        if(i>=visible || first+i>=rows.size()) return null;
        return (PodcastFiles.Track)rows.elementAt(first+i);
    }

    private void label(Graphics g,String s,Font f,int x,int y,int width,int color) {
        if(f.stringWidth(s)>width) {
            int n=s.length();
            while(n>0 && f.substringWidth(s,0,n)+f.stringWidth("...")>width) n--;
            s=s.substring(0,n)+"...";
        }
        g.setFont(f); g.setColor(color);
        g.drawString(s,x,y,Graphics.TOP|Graphics.LEFT);
    }

    private void mark(Graphics g,int x,int y,int seconds,int color) {
        g.setColor(color);
        if(seconds<0) {
            for(int i=0;i<2;i++) {
                g.drawLine(x,y+i,x+3,y+3+i);
                g.drawLine(x+3,y+3+i,x+10,y-4+i);
            }
        } else if(seconds>0) {
            g.fillTriangle(x+2,y-5,x+2,y+5,x+10,y);
        } else {
            g.drawArc(x+1,y-4,8,8,0,360);
        }
    }

    protected void paint(Graphics g) { draw(g,getWidth(),getHeight()); }

    void draw(Graphics g,int w,int h) {
        int line=Math.max(normal.getHeight(),bold.getHeight());
        int top=line+14,foot=feed?line+7:4;
        visible=Math.max(1,Math.min(5,(h-top-foot)/Math.max(50,line*2+9)));
        first=Math.min(Math.max(0,rows.size()-visible),Math.max(index-visible+1,Math.min(index,first)));
        int step=(h-top-foot)/visible;
        g.setColor(0x101324); g.fillRect(0,0,w,h);
        String count=(offset+index+1)+" / "+total;
        int end=w-8-normal.stringWidth(count);
        label(g,title,bold,8,6,end-13,0xffffff);
        label(g,count,normal,end,6,w-end,0xc3b7ff);
        for(int i=0;i<visible;i++) {
            PodcastFiles.Track t=visibleTrack(i);
            if(t==null) break;
            int y=top+i*step,cy=y+(step-3)/2;
            boolean selected=first+i==index;
            g.setColor(selected?0x393466:0x1b2036);
            g.fillRoundRect(3,y,w-9,step-3,10,10);
            if(selected) {
                g.setColor(0xb7a3ff);
                g.drawRoundRect(3,y,w-10,step-4,10,10);
            }
            int x=10;
            Image image=t.image;
            if(image!=null) g.drawImage(image,x,cy,Graphics.LEFT|Graphics.VCENTER);
            else {
                g.setColor(0x504587); g.fillRoundRect(x,cy-22,44,44,8,8);
                g.setColor(0xe4ddff);
                for(int j=0;j<7;j++) {
                    int r=3+((j*7)%11);
                    g.fillRect(x+6+5*j,cy-r,3,r*2);
                }
            }
            x+=51;
            int width=w-x-13;
            int color=t.seconds<0?0x65efbd:t.seconds>0?0xffcc73:0xc2cbff;
            int lines=step>=line*3+7?3:2;
            int ty=cy-lines*line/2;
            String name=t.title;
            if(lines==3 && bold.stringWidth(name)>width) {
                int n=name.length();
                while(n>1 && bold.substringWidth(name,0,n)>width) n--;
                int space=name.lastIndexOf(' ',n);
                if(space>n/2) n=space;
                label(g,name.substring(0,n),bold,x,ty,width,0xffffff);
                ty+=line; name=name.substring(n).trim();
            } else if(lines==3) ty+=line/2;
            label(g,name,bold,x,ty,width,t.seconds<0?0xcad3e6:0xffffff);
            ty+=line+1;
            String state=t.seconds>0?"Weiter "+PodcastFiles.clock(t.seconds):t.status();
            mark(g,x,ty+line/2,t.seconds,color);
            label(g,state,normal,x+14,ty,width-14,color);
            int right=x+16+normal.stringWidth(state);
            String extra=feed?(t.url.length()>0?"Offline":t.date):t.show;
            int room=x+width-right-3;
            if(room>24) {
                int size=Math.min(normal.stringWidth(extra),room);
                label(g,extra,normal,x+width-size,ty,size,0xc3cbe1);
            }
        }
        if(total>visible) {
            int size=h-top-foot-3;
            g.setColor(0x373c55); g.fillRect(w-3,top,2,size);
            g.setColor(0xb7a3ff); g.fillRect(w-3,top+(offset+index)*(size-8)/Math.max(1,total-1),2,8);
        }
        if(feed) {
            String hint="1 Neueste    9 Älteste";
            label(g,hint,normal,Math.max(5,(w-normal.stringWidth(hint))/2),h-foot+2,w-8,0xc2cbff);
        }
    }
}
