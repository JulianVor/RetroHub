import java.util.Timer;
import java.util.TimerTask;
import java.util.Vector;
import javax.microedition.lcdui.*;

/** Departure board. One page per stop, minutes count down without network traffic. */
public final class Departures extends Canvas {
    private final PhonePlanner owner;
    Maps map;
    int batch,batches;
    private final String clock;
    final String reference;
    static final Command direction=new Command("Richtung",Command.SCREEN,0);
    static final Command homeward=new Command("Nach Hause",Command.SCREEN,1);
    String filter="";
    private final String[] targets;
    private final String[] names;
    private final boolean[] failed;
    private final String[] source;
    private final String[][][] rows;
    private final long loaded=System.currentTimeMillis();
    private final Font normal=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
    private final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
    private int page,first,visible=1;
    private String note;
    private Timer timer;

    public Departures(PhonePlanner owner,String text,int page) {
        this.owner=owner;
        String[] lines=PhonePlanner.split(text,'\n');
        String[] header=PhonePlanner.split(lines[0],'\t');
        clock=header[1];
        reference=header.length>2?header[2]:null;
        int stops=0;
        for(int i=1;i<lines.length;i++) if(lines[i].startsWith("H\t")) stops++;
        if(stops==0) throw new IllegalArgumentException();
        addCommand(direction);
        addCommand(homeward);
        targets=new String[stops];
        names=new String[stops];
        failed=new boolean[stops];
        source=new String[stops];
        rows=new String[stops][][];
        int at=1;
        for(int n=0;n<stops;n++) {
            String[] head=PhonePlanner.split(lines[at++],'\t');
            targets[n]=head.length>4?head[4]:null;
            names[n]=head[1];
            failed[n]=!head[2].equals("ok");
            source[n]=head.length>3?"  "+head[3]:"";
            Vector found=new Vector();
            while(at<lines.length && !lines[at].startsWith("H\t")) {
                String[] row=PhonePlanner.split(lines[at++],'\t');
                if(row.length!=5 && row.length!=6) throw new IllegalArgumentException();
                Integer.parseInt(row[2]);
                if(row[3].startsWith("L")) Integer.parseInt(row[3].substring(1));
                if(row.length==6 && row[5].length()>0) {
                    if(row[5].length()!=15) throw new IllegalArgumentException();
                    colour(row,0);
                    colour(row,7);
                }
                found.addElement(row);
            }
            rows[n]=new String[found.size()][];
            found.copyInto(rows[n]);
        }
        this.page=page<stops?page:0;
    }

    int page() { return page; }
    String target() { return targets[page]; }

    void choose(String prefix) {
        if(map!=null) map.filterRides(prefix);
        else owner.filterBoard(prefix);
    }

    void note(String text) { note=text; repaint(); }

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

    private int elapsed() {
        return (int)Math.max(0,(System.currentTimeMillis()-loaded)/60000);
    }

    private static int colour(String[] row,int at) { return colour(row[5],at); }

    private static int colour(String style,int at) {
        return Integer.parseInt(style.substring(at,at+6),16);
    }

    /** Width of a line sign. Slanted signs need more room. */
    static int width(Font f,String line,String style) {
        boolean slanted=style.length()>0 && "hf".indexOf(style.charAt(14))>=0;
        return Math.max(34,Math.min(72,f.stringWidth(line)+(slanted?f.getHeight():8)));
    }

    /** Line number on its official sign, yellow without a known style. */
    static void badge(Graphics g,Font f,String line,String style,boolean off,int x,int y,int w,int h) {
        boolean styled=style.length()>0;
        char shape=styled?style.charAt(14):'o';
        int back=styled?colour(style,0):0xffc650, ink=styled?colour(style,7):0x101c30;
        if(off) { back=0x5c6b80; ink=0x101c30; }
        // Dark signs such as black night buses need an edge on the dark board.
        if(3*(back>>16&255)+6*(back>>8&255)+(back&255)<700) {
            g.setColor(0x9fb4d0);
            sign(g,shape,x-1,y-1,w+2,h+2);
        }
        g.setColor(back);
        sign(g,shape,x,y,w,h);
        int lw=Math.min(w-4,f.stringWidth(line));
        label(g,f,line,x+(w-lw)/2,y+(h-f.getHeight())/2,w-4,ink);
    }

    private static boolean styled(String[] row) {
        return row.length==6 && row[5].length()>0;
    }

    /** Official sign: hexagon for buses, rectangle, pill or ferry. */
    private static void sign(Graphics g,char shape,int x,int y,int w,int h) {
        int m=h/2;
        if(shape=='h') {
            g.fillRect(x+m,y,w-2*m,h);
            g.fillTriangle(x,y+m,x+m,y,x+m,y+h-1);
            g.fillTriangle(x+w-1,y+m,x+w-m-1,y,x+w-m-1,y+h-1);
        } else if(shape=='f') {
            g.fillRect(x+5,y,w-10,h);
            g.fillTriangle(x,y,x+5,y,x+5,y+h-1);
            g.fillTriangle(x+w-1,y,x+w-6,y,x+w-6,y+h-1);
        } else if(shape=='r') g.fillRect(x,y,w,h);
        else {
            int arc=shape=='p'?h:8;
            g.fillRoundRect(x,y,w,h,arc,arc);
        }
    }

    /** Departed rows leave the board. */
    private Vector current() {
        Vector out=new Vector();
        int gone=elapsed();
        for(int i=0;i<rows[page].length;i++)
            if(Integer.parseInt(rows[page][i][2])>=gone) out.addElement(rows[page][i]);
        return out;
    }

    protected void keyPressed(int key) {
        if(key==KEY_NUM0) {
            if(map!=null) map.rides(0); else owner.reload();
            return;
        }
        int action=getGameAction(key);
        if(key==KEY_NUM5 || action==FIRE) {
            if(map!=null) map.commandAction(direction,this);
            else if(owner!=null) owner.commandAction(direction,this);
            return;
        }
        if(action==LEFT || action==RIGHT) {
            if(map!=null) {
                int next=batch+(action==RIGHT?1:-1);
                if(next>=0 && next<batches) map.rides(next,false);
                return;
            }
            page=(page+(action==RIGHT?1:names.length-1))%names.length;
            first=0;
        } else if(action==DOWN) {
            if(first+visible<current().size()) first++;
        } else if(action==UP) {
            if(first>0) first--;
        } else return;
        repaint();
    }

    protected void keyRepeated(int key) {
        int action=getGameAction(key);
        if(action==UP || action==DOWN) keyPressed(key);
    }

    static void label(Graphics g,Font f,String text,int x,int y,int width,int color) {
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
        g.drawImage(icon(),6,top/2,Graphics.LEFT|Graphics.VCENTER);
        String count=map!=null && batches>1?"< "+(batch+1)+"/"+batches+" >":names.length==1?"":(page+1)+"/"+names.length;
        int right=w-7-normal.stringWidth(count);
        label(g,bold,names[page],36,(top-line)/2,right-42,0xffffff);
        label(g,normal,count,right,(top-line)/2,w-right,0xaedaff);
        int band=line+6;
        g.setColor(target()==null?0x224466:0x09655f);
        g.fillRect(0,top,w,band-1);
        String prompt=target()==null?"5  Richtung wählen":"5  Richtung";
        int split=normal.stringWidth(prompt)+15;
        label(g,normal,prompt,7,top+3,w-14,0xc3ebff);
        label(g,bold,target()==null?"Alle":target(),split,top+3,w-split-5,0xffffff);
        top+=band;
        Vector now=current();
        int height=2*line+8;
        visible=Math.max(1,(bottom-top)/height);
        height=(bottom-top)/visible;
        first=Math.max(0,Math.min(first,now.size()-visible));
        if(now.isEmpty()) {
            label(g,normal,failed[page]?"Fahrplandaten nicht erreichbar":"Keine Abfahrten gefunden",10,top+18,w-20,0xd1e8ff);
            label(g,normal,"0  Neu laden",10,top+20+line,w-20,0xaedaff);
        }
        int gone=elapsed(), badge=34;
        for(int i=0;i<now.size();i++)
        {
            String[] row=(String[])now.elementAt(i);
            badge=Math.max(badge,width(bold,row[0],styled(row)?row[5]:""));
        }
        for(int i=first;i<now.size() && i<first+visible;i++) {
            String[] row=(String[])now.elementAt(i);
            int y=top+(i-first)*height, ty=y+(height-2*line)/2;
            boolean off=row[3].equals("X");
            g.setColor(i%2==0?0x1b2c45:0x15243b);
            g.fillRect(0,y,w,height-1);
            badge(g,bold,row[0],styled(row)?row[5]:"",off,6,y+(height-line-6)/2,badge,line+6);
            int minutes=Integer.parseInt(row[2])-gone;
            String wait=off?"":minutes==0?"jetzt":minutes<60?minutes+" min":row[1];
            int ww=bold.stringWidth(wait), x=badge+13;
            label(g,bold,row[4],x,ty,w-x-14,off?0x9aa9bd:0xffffff);
            label(g,bold,wait,w-ww-7,ty+line,ww,0xffffff);
            String state="Plan";
            int color=0xaedaff;
            if(off) { state="fällt aus"; color=0xff8f7a; }
            else if(row[3].startsWith("L")) {
                int late=Integer.parseInt(row[3].substring(1));
                state=late==0?"pünktlich":(late>0?"+":"")+late+" min";
                color=late>2?0xffb345:0x7affbb;
            }
            label(g,normal,row[1]+"  "+state,x,ty+line,w-x-ww-12,color);
        }
        String hint="Stand "+clock+(gone>2?" · 0 Neu laden":source[page]+(names.length>1?"  < >":"  0 Neu"));
        label(g,normal,note==null?hint:note,8,bottom+3,w-16,note!=null || gone>2?0xffb345:0xaedaff);
    }

    static Image icon() {
        Image im=Image.createImage(26,26);
        Graphics g=im.getGraphics();
        g.setColor(0x146c83);
        g.fillRect(0,0,26,26);
        g.setColor(0xffc650);
        g.fillRoundRect(4,4,18,16,5,5);
        g.fillRect(6,19,4,4);
        g.fillRect(16,19,4,4);
        g.setColor(0x143048);
        g.fillRect(6,7,14,6);
        g.fillRect(6,16,3,2);
        g.fillRect(17,16,3,2);
        return im;
    }
}
