import java.util.*;
import javax.microedition.lcdui.*;

/** Shops near one point, sorted by distance, with their present opening state. */
final class PlaceList extends Canvas {
    static final class Place {
        String name,hours,address,phone,kind,far;
        char group;
        int x,y;
        double distance;
        Hours now;
    }

    private static final int BACK=0x0d1528, PANEL=0x1b253e, ON=0x324469, WHITE=0xf5f8ff, SOFT=0xb6c4df;
    private static final int[] STATE={0xff9189,0x76ebc3,0xffcf68};
    private final Vector rows;
    private final String title,note;
    private final Runnable open;
    private final Font normal=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
    private final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
    private int index,first,visible=1;

    PlaceList(String title,String note,Vector rows,Runnable open) {
        this.title=title; this.note=note; this.rows=rows; this.open=open;
    }

    Place selected() { return rows.size()==0?null:(Place)rows.elementAt(index); }

    protected void keyPressed(int key) {
        int a=key>=KEY_NUM0 && key<=KEY_NUM9 || key==KEY_STAR || key==KEY_POUND?0:getGameAction(key);
        if(a==FIRE) { open.run(); return; }
        int step=a==DOWN?1:a==UP?-1:a==RIGHT?visible:a==LEFT?-visible:0;
        if(step==0 || rows.size()==0) return;
        int next=index+step;
        if(next<0) next=index==0 && step==-1?rows.size()-1:0;
        if(next>=rows.size()) next=index==rows.size()-1 && step==1?0:rows.size()-1;
        index=next;
        repaint();
    }

    protected void keyRepeated(int key) { if(getGameAction(key)!=FIRE) keyPressed(key); }

    private static String cut(String s,Font f,int width) {
        if(f.stringWidth(s)<=width) return s;
        int n=s.length();
        while(n>0 && f.substringWidth(s,0,n)+f.stringWidth("...")>width) n--;
        return s.substring(0,n)+"...";
    }

    protected void paint(Graphics g) { draw(g,getWidth(),getHeight()); }

    void draw(Graphics g,int w,int h) {
        int line=Math.max(normal.getHeight(),bold.getHeight()),top=2*line+8,row=2*line+8;
        g.setColor(BACK); g.fillRect(0,0,w,h);
        g.setFont(bold); g.setColor(WHITE);
        g.drawString(cut(title,bold,w-10),6,3,Graphics.TOP|Graphics.LEFT);
        g.setFont(normal); g.setColor(SOFT);
        g.drawString(cut(note,normal,w-10),6,3+line,Graphics.TOP|Graphics.LEFT);
        visible=Math.max(1,(h-top)/row);
        first=Math.max(index-visible+1,Math.min(first,index));
        for(int i=first;i<rows.size() && i<first+visible;i++) {
            Place p=(Place)rows.elementAt(i);
            int y=top+(i-first)*row;
            g.setColor(i==index?ON:PANEL); g.fillRoundRect(3,y,w-10,row-3,10,10);
            int color=p.now.state<0?SOFT:STATE[p.now.state];
            g.setColor(color); g.fillRoundRect(3,y,5,row-3,4,4);
            int far=normal.stringWidth(p.far);
            g.setFont(normal); g.setColor(SOFT);
            g.drawString(p.far,w-12,y+2,Graphics.TOP|Graphics.RIGHT);
            g.setFont(bold); g.setColor(WHITE);
            g.drawString(cut(p.name,bold,w-34-far),13,y+2,Graphics.TOP|Graphics.LEFT);
            g.setFont(normal); g.setColor(color);
            g.drawString(cut(p.now.text+(p.kind.length()>0?" · "+p.kind:""),normal,w-28),13,y+2+line,Graphics.TOP|Graphics.LEFT);
        }
        if(rows.size()>visible) {
            int all=h-top-4,bar=Math.max(8,all*visible/rows.size());
            g.setColor(0x5a6b8f); g.fillRect(w-4,top+(all-bar)*index/Math.max(1,rows.size()-1),3,bar);
        }
    }
}
