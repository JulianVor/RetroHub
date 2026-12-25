import javax.microedition.lcdui.*;

/** W1/W2 snapshots, one per place, left and right switch. Uses the system command bar and the actual available canvas height. */
public final class WeatherCanvas extends Canvas {
    private static final int WHITE=0xffffff, ICE=0x9fe5ff, GOLD=0xffd37a;
    private final Font normal=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
    private final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
    private final Font large=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_LARGE);
    private final String status;
    private String city, stamp, temp, sky, wind, rain;
    private final String[][] days=new String[5][5];
    private int selected=-1, scroll;
    private int[][] hourly;
    private final String[] places;
    private int page;

    static int[][] trend(String data) {
        String[] parts=PhonePlanner.split(data.substring(data.lastIndexOf('\n',data.length()-2)+1,data.length()-1),' ');
        if(parts.length!=24) throw new IllegalArgumentException();
        int[][] values=new int[2][24];
        for(int i=0;i<24;i++) {
            if(parts[i].charAt(2)!=':') throw new IllegalArgumentException();
            int hour=Integer.parseInt(parts[i].substring(0,2));
            int t=Integer.parseInt(parts[i].substring(3));
            if(hour<0 || hour>23 || t< -100 || t>100) throw new IllegalArgumentException();
            values[0][i]=hour;
            values[1][i]=t;
        }
        return values;
    }

    private static String part(String line, int start, int end) {
        if(start<0 || end<=start || end>line.length()) throw new IllegalArgumentException();
        return line.substring(start,end);
    }

    public WeatherCanvas(String data,String state) { this(new String[]{data},state,0); }

    public WeatherCanvas(String[] places,String state,int page) {
        this.places=places;
        status=state.equals("Alter Stand · Abruf fehlgeschlagen") ? "Offline" :
               state.equals("Speichern fehlgeschlagen") ? "Ungesichert" : state;
        // Checks every place before the first one is shown.
        for(int i=0;i<places.length;i++) load(i);
        load(page>=0 && page<places.length ? page : 0);
    }

    int page() { return page; }

    /** A single line is a place without data. */
    private void load(int number) {
        page=number;
        selected=-1;
        String data=places[number];
        if(data.indexOf('\n')==data.length()-1) {
            city=part(data,0,data.length()-1);
            temp=null;
            return;
        }
        String[] lines=new String[9];
        int pos=0;
        for(int i=0;i<9;i++) {
            int end=data.indexOf('\n',pos);
            lines[i]=part(data,pos,end);
            pos=end+1;
        }
        hourly=pos<data.length()?trend(data):null;
        city=lines[0];
        stamp=lines[1];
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
        if(action==LEFT || action==RIGHT) {
            if(places.length<2) return;
            load((page+(action==RIGHT?1:places.length-1))%places.length);
        } else if(temp==null) return;
        else if(action==DOWN) selected=selected==4 ? -1 : selected+1;
        else if(action==UP) selected=selected<0 ? 4 : selected-1;
        else if(action==FIRE) selected=-1;
        else return;
        repaint();
    }

    private void chart(Graphics g,int w,int top,int height) {
        int[] t=hourly[1];
        int low=t[0],high=t[0];
        for(int i=1;i<24;i++) { low=Math.min(low,t[i]); high=Math.max(high,t[i]); }
        int font=normal.getHeight(),bottom=top+height-font-2;
        int pad=normal.stringWidth("00:00")/2+5;
        int range=Math.max(5,high-low);
        int room=Math.max(2,bottom-top-font-6);
        int[] x=new int[24],y=new int[24];
        box(g,0x101f31,0,top,w,height);
        for(int i=0;i<24;i++) {
            x[i]=pad+(w-2*pad)*i/23;
            y[i]=bottom-4-room*(2*t[i]-low-high+range)/(2*range);
            if(i==0) continue;
            int a=x[i-1],b=x[i];
            g.setColor(0x51482b);
            g.fillTriangle(a,y[i-1],a,bottom,b,bottom);
            g.fillTriangle(a,y[i-1],b,y[i],b,bottom);
        }
        for(int i=1;i<24;i++) {
            g.setColor(0xffd433);
            for(int j=0;j<2;j++) g.drawLine(x[i-1],y[i-1]+j,x[i],y[i]+j);
        }
        int count=normal.stringWidth("00:00")*5+30<=w?5:4;
        for(int k=0;k<count;k++) {
            int i=(23*k+(count-1)/2)/(count-1);
            int hour=hourly[0][i];
            String time=(hour<10?"0":"")+hour+":00";
            disk(g,0xffd433,x[i],y[i]+1,2);
            label(g,normal,t[i]+"°",WHITE,x[i],y[i]-font/2-2,w/count,Graphics.HCENTER);
            label(g,normal,time,0xb5cddd,x[i],bottom+font/2+1,w/count,Graphics.HCENTER);
        }
    }

    protected void paint(Graphics g) { draw(g,getWidth(),getHeight()); }

    /** Arrows beside the title and one dot per place. */
    private void pager(Graphics g,int w,int title) {
        if(places.length<2) return;
        int y=title/2;
        g.setColor(GOLD);
        g.fillTriangle(2,y,7,y-5,7,y+5);
        g.fillTriangle(w-3,y,w-8,y-5,w-8,y+5);
        int x=(w-places.length*8+4)/2;
        for(int i=0;i<places.length;i++) box(g,i==page?GOLD:0x5f8fb5,x+i*8,title-3,4,3);
    }

    public void draw(Graphics g,int w,int h) {
        int l=line(), title=l+4, foot=l+2, side=places.length>1?12:9;
        if(temp==null) {
            box(g,0x0c2036,0,0,w,h);
            box(g,0x145981,0,0,w,title);
            label(g,bold,city,WHITE,side,title/2,w-2*side,Graphics.LEFT);
            pager(g,w,title);
            label(g,normal,"Gerade nicht verfügbar.",WHITE,w/2,h/2-l/2,w-8,Graphics.HCENTER);
            label(g,normal,"Später neu laden.",0xb5cddd,w/2,h/2+l/2+2,w-8,Graphics.HCENTER);
            return;
        }
        int big=Math.max(large.getHeight()+2,Math.min(54,h-10*l-12));
        boolean compact=big+10*l+12>h;
        int meta=compact ? 0 : l;
        int graph=0;
        boolean windRow=true;
        if(hourly!=null) {
            compact=true;
            meta=0;
            big=Math.max(large.getHeight()+2,Math.min(44,h-10*l-18));
            graph=h-(title+big+l+4)-(l+2)-3*(l+1)-foot;
            if(graph<2*l+9) {
                foot=0;
                graph+=l+2;
            }
            if(graph<2*l+9) {
                windRow=false;
                graph+=l+2;
            }
        }
        int head=title+meta+big+2+(windRow?l+2:0);
        int table=head+graph+l+2;
        int available=h-table-foot;
        int rows=hourly==null?Math.min(5,Math.max(1,available/l)):3;
        if(selected<0) scroll=0;
        else scroll=Math.max(0,Math.min(5-rows,Math.max(selected-rows+1,Math.min(scroll,selected))));
        int left=Graphics.LEFT, right=Graphics.RIGHT, mid=Graphics.HCENTER;
        box(g,0x0c2036,0,0,w,h);
        for(int i=0;i<head;i++) {
            g.setColor(13+18*i/head,57+78*i/head,112+73*i/head);
            g.drawLine(0,i,w-1,i);
        }
        // Layered horizon behind the current conditions.
        int ridge=head-(windRow?l+2:0);
        g.setColor(0x236e99);
        g.fillTriangle(w/3,ridge,w-40,title+meta+10,w,ridge);
        g.setColor(0x145981);
        g.fillTriangle(w/2,ridge,w,ridge-22,w,ridge);
        String time=stamp.length()==16 ? stamp.substring(0,6)+" "+stamp.substring(11) : stamp;
        label(g,bold,city,WHITE,side,title/2,w-2*side-(compact ? normal.stringWidth(time)+6 : 0),left);
        if(!compact) label(g,normal,status,status.equals("Stand") ? ICE : GOLD,9,title+l/2,w/2-9,left);
        label(g,normal,time,WHITE,compact ? w-side : w-9,compact ? title/2 : title+l/2,w/2-10,right);
        pager(g,w,title);
        int center=title+meta+big/2;
        int tw=Math.min(large.stringWidth(temp),w/3);
        label(g,large,temp,WHITE,9,center,tw,left);
        label(g,bold,sky,WHITE,tw+17,center,w-tw-85,left);
        symbol(g,sky,w-35,center, big>=50 ? 3 : 2);
        if(windRow) {
            box(g,0x0a4269,0,ridge,w,l+2);
            label(g,normal,"Wind "+wind,WHITE,9,ridge+1+l/2,w/2-9,left);
            label(g,normal,"Nied. "+rain,WHITE,w-9,ridge+1+l/2,w/2-9,right);
        }
        if(hourly!=null) {
            chart(g,w,head,graph);
            head+=graph;
        }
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
        if(rows<5) {
            box(g,0x355674,w-4,table,3,available);
            box(g,GOLD,w-4,table+scroll*available/5,3,rows*available/5);
        }
        if(foot==0) return;
        String text=selected<0 ? (compact ? status+" · Open-Meteo" : "Open-Meteo · CC BY 4.0") :
            days[selected][0]+" · "+days[selected][3]+" · "+days[selected][4];
        label(g,normal,text,selected<0 ? 0xb5cddd : WHITE,w/2,h-foot/2,w-8,mid);
    }
}
