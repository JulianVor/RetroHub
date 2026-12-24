import javax.microedition.lcdui.*;

/** W1 snapshot. Uses the system command bar and the actual available canvas height. */
public final class WeatherCanvas extends Canvas {
    private static final int WHITE=0xffffff, ICE=0x9fe5ff, GOLD=0xffd37a;
    private final Font normal=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
    private final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
    private final Font large=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_LARGE);
    private final String city, stamp, temp, sky, wind, rain, status;
    private final String[][] days=new String[5][5];
    private int selected=-1, scroll;

    private static String part(String line, int start, int end) {
        if(start<0 || end<=start || end>line.length()) throw new IllegalArgumentException();
        return line.substring(start,end);
    }

    public WeatherCanvas(String data,String state) {
        String[] lines=new String[9];
        int pos=0;
        for(int i=0;i<9;i++) {
            int end=data.indexOf('\n',pos);
            lines[i]=part(data,pos,end);
            pos=end+1;
        }
        city=lines[0];
        stamp=lines[1];
        status=state.equals("Alter Stand · Abruf fehlgeschlagen") ? "Offline" :
               state.equals("Speichern fehlgeschlagen") ? "Ungesichert" : state;
        int split=lines[2].indexOf(" · ");
        temp=part(lines[2],0,split);
        sky=part(lines[2],split+3,lines[2].length());
        split=lines[3].indexOf(" · ");
        wind=part(lines[3],0,split);
        rain=part(lines[3],split+3,lines[3].length());
        for(int i=0;i<5;i++) {
            String s=lines[i+4];
            int a=s.indexOf(' '), b=s.indexOf('/'), c=s.indexOf('°'), d=s.lastIndexOf(' ');
            days[i][0]=part(s,0,a);
            days[i][1]=part(s,a+1,b)+"°";
            days[i][2]=part(s,b+1,c)+"°";
            days[i][3]=part(s,c+2,d);
            days[i][4]=part(s,d+1,s.length());
        }
    }

    private static void box(Graphics g,int color,int x,int y,int w,int h) {
        g.setColor(color);
        g.fillRect(x,y,w,h);
    }

    private static void label(Graphics g,Font f,String s,int color,int x,int y,int width,int anchor) {
        if(f.stringWidth(s)>width) {
            int n=s.length();
            while(n>0 && f.substringWidth(s,0,n)+f.stringWidth("..")>width) n--;
            s=s.substring(0,n)+"..";
        }
        g.setColor(color);
        g.setFont(f);
        g.drawString(s,x,y-f.getHeight()/2,Graphics.TOP|anchor);
    }

    private static void disk(Graphics g,int color,int x,int y,int r) {
        g.setColor(color);
        g.fillArc(x-r,y-r,2*r,2*r,0,360);
    }

    // One scalable symbol set, rendered directly into the display buffer.
    private static void symbol(Graphics g,String kind,int x,int y,int u) {
        boolean clear=kind.equals("Klar");
        if(clear || kind.equals("Heiter")) {
            int sx=clear ? x : x+3*u, sy=clear ? y : y-4*u;
            disk(g,0xffac2a,sx,sy,5*u);
            disk(g,0xffdf58,sx,sy-u,4*u);
            disk(g,0xfff3a5,sx-u,sy-2*u,2*u);
            if(clear) return;
        }
        boolean snow=kind.equals("Schnee");
        boolean wet=snow || kind.equals("Regen") || kind.equals("Eisregen");
        boolean storm=kind.equals("Gewitter");
        boolean fog=kind.equals("Nebel");
        if(wet || storm || fog) y-=2*u;
        for(int i=1;i>=0;i--) {
            int cy=y+i*u;
            int color=i==1 ? 0x86b9dd : storm ? 0xc3d2e7 : WHITE;
            disk(g,color,x-5*u,cy,3*u);
            disk(g,color,x,cy-2*u,5*u);
            disk(g,color,x+5*u,cy,3*u);
            box(g,color,x-5*u,cy,10*u,3*u);
        }
        if(wet) {
            for(int j=-4;j<=4;j+=4) {
                int px=x+j*u;
                if(snow) disk(g,WHITE,px,y+7*u,u);
                else for(int k=0;k<u;k++) {
                    g.setColor(0x54dfff);
                    g.drawLine(px+k,y+6*u,px+k-u,y+9*u);
                }
            }
        } else if(storm) {
            g.setColor(0xffc42b);
            g.fillTriangle(x,y+u,x+4*u,y+u,x-2*u,y+9*u);
        } else if(fog) {
            box(g,ICE,x-6*u,y+6*u,10*u,u);
            box(g,ICE,x-3*u,y+8*u,9*u,u);
        } else if(kind.equals("Unbekannt")) {
            box(g,0x53789a,x-u,y-4*u,2*u,3*u);
            box(g,0x53789a,x-u,y,2*u,u);
        }
    }

    private int line() { return Math.max(17,Math.max(normal.getHeight(),bold.getHeight())+1); }

    protected void keyPressed(int code) {
        int action=getGameAction(code);
        if(action==DOWN) selected=selected==4 ? -1 : selected+1;
        else if(action==UP) selected=selected<0 ? 4 : selected-1;
        else if(action==FIRE) selected=-1;
        else return;
        repaint();
    }

    protected void paint(Graphics g) { draw(g,getWidth(),getHeight()); }

    public void draw(Graphics g,int w,int h) {
        int l=line(), title=l+4, foot=l+2;
        int big=Math.max(large.getHeight()+2,Math.min(54,h-10*l-12));
        boolean compact=big+10*l+12>h;
        int meta=compact ? 0 : l;
        int head=title+meta+big+l+4;
        int table=head+l+2;
        int available=h-table-foot;
        int rows=Math.min(5,Math.max(1,available/l));
        if(selected<0) scroll=0;
        else scroll=Math.max(0,Math.min(5-rows,Math.max(selected-rows+1,Math.min(scroll,selected))));
        int left=Graphics.LEFT, right=Graphics.RIGHT, mid=Graphics.HCENTER;
        box(g,0x0c2036,0,0,w,h);
        for(int i=0;i<head;i++) {
            g.setColor(13+18*i/head,57+78*i/head,112+73*i/head);
            g.drawLine(0,i,w-1,i);
        }
        // Layered horizon behind the current conditions.
        int ridge=head-l-2;
        g.setColor(0x236e99);
        g.fillTriangle(w/3,ridge,w-40,title+meta+10,w,ridge);
        g.setColor(0x145981);
        g.fillTriangle(w/2,ridge,w,ridge-22,w,ridge);
        String time=stamp.length()==16 ? stamp.substring(0,6)+" "+stamp.substring(11) : stamp;
        label(g,bold,city,WHITE,9,title/2,w-18-(compact ? normal.stringWidth(time)+6 : 0),left);
        if(!compact) label(g,normal,status,status.equals("Stand") ? ICE : GOLD,9,title+l/2,w/2-9,left);
        label(g,normal,time,WHITE,w-9,compact ? title/2 : title+l/2,w/2-10,right);
        int center=title+meta+big/2;
        int tw=Math.min(large.stringWidth(temp),w/3);
        label(g,large,temp,WHITE,9,center,tw,left);
        label(g,bold,sky,WHITE,tw+17,center,w-tw-85,left);
        symbol(g,sky,w-35,center, big>=50 ? 3 : 2);
        box(g,0x0a4269,0,ridge,w,l+2);
        label(g,normal,"Wind "+wind,WHITE,9,ridge+1+l/2,w/2-9,left);
        label(g,normal,"Nied. "+rain,WHITE,w-9,ridge+1+l/2,w/2-9,right);
        int lo=w*43/100, hi=w*63/100, chance=w-10;
        int y=head+1+l/2;
        label(g,normal,"Tag",ICE,9,y,40,left);
        label(g,normal,"Min",ICE,lo,y,w/5,right);
        label(g,normal,"Max",GOLD,hi,y,w/5,right);
        label(g,normal,"Nied.",ICE,chance,y,w/4,right);
        for(int j=0;j<rows;j++) {
            int i=scroll+j;
            String[] day=days[i];
            int top=table+j*available/rows;
            int bottom=table+(j+1)*available/rows;
            y=(top+bottom)/2;
            box(g,i==selected ? 0x186095 : i%2==0 ? 0x193955 : 0x13304b,0,top,w,bottom-top);
            if(i==selected) box(g,GOLD,0,top,3,bottom-top);
            label(g,bold,day[0],WHITE,9,y,30,left);
            symbol(g,day[3],w/5,y,1);
            label(g,normal,day[1],ICE,lo,y,w/5-3,right);
            label(g,bold,day[2],GOLD,hi,y,w/5-3,right);
            int bx=hi+8, bw=chance-normal.stringWidth("100%")-bx-5;
            if(bw>6 && day[4].endsWith("%")) {
                int percent=0;
                for(int k=0;k<day[4].length()-1;k++)
                    percent=Math.min(100,percent*10+Math.max(0,day[4].charAt(k)-'0'));
                box(g,0x305775,bx,y-2,bw,4);
                box(g,0x42caff,bx,y-2,bw*percent/100,4);
            }
            label(g,normal,day[4],WHITE,chance,y,chance-bx,right);
        }
        String text=selected<0 ? (compact ? status+" · Open-Meteo" : "Open-Meteo · CC BY 4.0") :
            days[selected][0]+" · "+days[selected][3]+" · "+days[selected][4];
        label(g,normal,text,selected<0 ? 0xb5cddd : WHITE,w/2,h-foot/2,w-8,mid);
    }
}
