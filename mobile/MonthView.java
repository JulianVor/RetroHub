import javax.microedition.lcdui.*;

public final class MonthView extends Canvas {
    private static final String[] MONTHS={"Januar","Februar","März","April","Mai","Juni",
        "Juli","August","September","Oktober","November","Dezember"};
    private static final String[] DAYS={"Mo","Di","Mi","Do","Fr","Sa","So"};
    private final Font normal=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
    private final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
    private final PhonePlanner owner;
    private final int year,month,offset,today;
    private final String[][] days;
    private final int[][] colors;
    private int day;

    public MonthView(PhonePlanner owner,String data,int focus) {
        this.owner=owner;
        String[] lines=PhonePlanner.split(data,'\n');
        String[] head=PhonePlanner.split(lines[0],'\t');
        int value=Integer.parseInt(head[1]);
        year=value/100;
        month=value%100;
        offset=Integer.parseInt(head[2]);
        today=Integer.parseInt(head[3]);
        days=new String[lines.length-1][];
        colors=new int[days.length][];
        for(int i=0;i<days.length;i++) {
            days[i]=PhonePlanner.split(lines[i+1],'\t');
            String[] dots=PhonePlanner.split(days[i][1],',');
            colors[i]=new int[days[i][1].length()==0?0:dots.length];
            for(int j=0;j<colors[i].length;j++) colors[i][j]=Integer.parseInt(dots[j],16);
        }
        day=Math.min(days.length,Math.max(1,focus==0?today:focus<0?days.length+1+focus:focus));
    }

    void openDay() {
        if(colors[day-1].length>0) owner.day(day);
    }

    protected void keyPressed(int key) {
        if(key==KEY_NUM0) { owner.month(0,0); return; }
        if(key==KEY_STAR || key==KEY_POUND) { turn(key==KEY_STAR?-1:1,day); return; }
        int a=getGameAction(key);
        if(a==FIRE) { openDay(); return; }
        int to=day+(a==LEFT?-1:a==RIGHT?1:a==UP?-7:a==DOWN?7:0);
        if(to<1) turn(-1,to-1);
        else if(to>days.length) turn(1,to-days.length);
        else { day=to; repaint(); }
    }

    private void turn(int by,int focus) {
        int n=year*12+month-1+by;
        if(n/12>=1900 && n/12<=2100) owner.month(n/12*100+n%12+1,focus);
    }

    protected void paint(Graphics g) { draw(g,getWidth(),getHeight()); }

    private void center(Graphics g,String s,int x,int y,int color) {
        g.setColor(color);
        g.drawString(s,x,y,Graphics.TOP|Graphics.HCENTER);
    }

    public void draw(Graphics g,int w,int h) {
        int line=Math.max(normal.getHeight(),bold.getHeight());
        int weeks=(offset+days.length+6)/7;
        int top=line*2+5;
        int cell=Math.max(line+5,(h-top-2*line-6)/weeks);
        int start=top+cell*weeks+3;
        g.setColor(0x101c30);
        g.fillRect(0,0,w,h);
        g.setFont(bold);
        center(g,MONTHS[month-1]+" "+year,w/2,1,0xffffff);
        center(g,"* <",18,1,0x9bd5ff);
        center(g,"> #",w-18,1,0x9bd5ff);
        g.setFont(normal);
        for(int i=0;i<7;i++) center(g,DAYS[i],(2*i+1)*w/14,line+3,0x9bd5ff);
        for(int i=0;i<days.length;i++) {
            int col=(i+offset)%7,x=(2*col+1)*w/14,y=top+(i+offset)/7*cell;
            boolean selected=day==i+1,now=today==i+1;
            if(selected || now) {
                g.setColor(selected?0xffffff:0x3665a5);
                g.fillRoundRect(x-14,y,28,cell-1,9,9);
            }
            g.setFont(selected || now?bold:normal);
            center(g,Integer.toString(i+1),x,y+(cell-line-5)/2,
                   selected?0x101c30:col>=5?0xb7d7ff:0xffffff);
            int n=colors[i].length;
            for(int j=0;j<n;j++) {
                g.setColor(colors[i][j]);
                g.fillArc(x-2+6*j-3*(n-1),y+cell-6,4,4,0,360);
            }
        }
        g.setColor(0x304866);
        g.drawLine(4,start-2,w-5,start-2);
        String[] events=days[day-1];
        int total=Integer.parseInt(events[0]);
        g.setFont(normal);
        if(total==0) center(g,"Keine Termine",w/2,start,0xb7d7ff);
        int shown=Math.min(Math.min(2,total),Math.max(1,(h-start)/line));
        for(int i=0;i<shown;i++) {
            int y=start+i*line;
            g.setColor(Integer.parseInt(events[2+i*2],16));
            g.fillRoundRect(5,y+2,4,line-4,3,3);
            String suffix=i==shown-1 && total>shown?" +"+(total-shown):"";
            String text=events[3+i*2];
            int len=text.length(),space=w-18-normal.stringWidth(suffix);
            if(normal.stringWidth(text)>space) {
                while(len>0 && normal.substringWidth(text,0,len)+normal.stringWidth("...")>space) len--;
                text=text.substring(0,len)+"...";
            }
            g.setColor(0xffffff);
            g.drawString(text+suffix,14,y,Graphics.LEFT|Graphics.TOP);
        }
    }
}
