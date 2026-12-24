import javax.microedition.lcdui.*;

public final class Agenda extends Canvas {
    private final PhonePlanner owner;
    private final String[][] rows;
    private final String title;
    private final boolean sources,tasks,daily,near;
    private final Image icon;
    private final Font normal=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
    private final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
    private final int start,total;
    private int index,first;
    private String note;

    public Agenda(PhonePlanner owner,String service,String mode,String title,String[][] rows,
                  int start,int total,int selected,String note) {
        this.owner=owner;
        this.title=title;
        this.rows=rows;
        this.start=start;
        this.total=total;
        this.note=note;
        this.index=Math.max(0,Math.min(rows.length-1,selected));
        daily=mode.equals("D");
        sources=mode.equals("S");
        tasks=service.equals("tasks");
        near=mode.equals("N");
        icon=RetroHub.product(service);
    }

    int selection() { return index; }

    protected void keyPressed(int key) {
        int action=getGameAction(key);
        if(key==KEY_POUND && !tasks && !daily && !near) { owner.month(0,0); return; }
        if(key==KEY_NUM0) { if(!daily) owner.reload(); return; }
        if(action==LEFT && !sources && !near) { owner.sources(); return; }
        if(rows.length==0) return;
        if(action==FIRE || action==RIGHT) { owner.choose(index); return; }
        if(action!=DOWN && action!=UP) return;
        int next=index+(action==UP?-1:1);
        if(start+next<0 || start+next>=total) return;
        note=null;
        if(next<0 || next>=rows.length) owner.move(start+next);
        else { index=next; repaint(); }
    }

    protected void keyRepeated(int key) {
        int action=getGameAction(key);
        if(action==UP || action==DOWN) keyPressed(key);
    }

    private void label(Graphics g,Font f,String text,int x,int y,int width,int color) {
        if(f.stringWidth(text)>width) {
            int n=text.length();
            while(n>0 && f.substringWidth(text,0,n)+f.stringWidth("...")>width) n--;
            text=text.substring(0,n)+"...";
        }
        g.setColor(color);
        g.setFont(f);
        g.drawString(text,x,y,Graphics.LEFT|Graphics.TOP);
    }

    protected void paint(Graphics g) { draw(g,getWidth(),getHeight()); }

    public void draw(Graphics g,int w,int h) {
        int line=Math.max(normal.getHeight(),bold.getHeight());
        int top=Math.max(line+12,34), bottom=h-line-7;
        g.setColor(0x101c30);
        g.fillRect(0,0,w,h);
        if(icon!=null) g.drawImage(icon,6,top/2,Graphics.LEFT|Graphics.VCENTER);
        String count=total==0?"0":(start+index+1)+"/"+total;
        int right=w-7-normal.stringWidth(count);
        label(g,bold,title,36,(top-line)/2,right-42,0xffffff);
        label(g,normal,count,right,(top-line)/2,w-right,0xaedaff);
        int height=(sources?line:2*line)+8;
        int visible=Math.max(1,(bottom-top)/height);
        height=(bottom-top)/visible;
        first=Math.min(first,index);
        first=Math.max(first,index-visible+1);
        if(rows.length==0)
            label(g,normal,sources?"Keine Listen verfügbar":tasks?"Alles erledigt":"Keine Termine in 7 Tagen",10,top+18,w-20,0xd1e8ff);
        for(int i=first;i<rows.length && i<first+visible;i++) {
            int y=top+(i-first)*height;
            boolean focus=i==index;
            g.setColor(focus?0x1854a2:((start+i)%2==0?0x1b2c45:0x15243b));
            g.fillRect(0,y,w,height-1);
            if(focus) { g.setColor(0xffb345); g.fillRect(0,y,3,height-1); }
            String[] row=rows[i];
            int x=9;
            if(daily) {
                g.setColor(Integer.parseInt(row[3],16));
                g.fillRoundRect(7,y+6,4,height-12,3,3);
                x=16;
            }
            if(tasks && !sources) {
                g.setColor(focus?0xffffff:0x88b6df);
                g.drawArc(9,y+height/2-5,10,10,0,360);
                x=26;
            }
            String sub=sources?"":row[1];
            int ty=y+(height-(sub.length()==0?line:line*2))/2;
            label(g,bold,row[sources?1:2],x,ty,w-x-9,0xffffff);
            if(sub.length()>0)
                label(g,normal,tasks?"Fällig "+sub:sub,x,ty+line,w-x-9,0xbce6ff);
        }
        String hint=rows.length==0?"0  Neu laden":sources?"OK  Auswählen":tasks?"OK  Aufgabe öffnen":"OK  Termin öffnen";
        if(tasks && rows.length>0) hint=sources?"Liste auswählen":"Aufgabe auswählen";
        if(!tasks && !daily) hint=sources?"OK  Öffnen    #  Monat":"0  Neu laden";
        if(near) hint="OK  Abfahrten    0  Neu suchen";
        label(g,normal,note==null?hint:note,8,bottom+3,w-16,note==null?0xaedaff:0x7affbb);
    }
}
