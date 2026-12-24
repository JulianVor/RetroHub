import java.util.Vector;
import javax.microedition.lcdui.*;

/** One page of the conversation. A running answer grows in place. */
public final class Chat extends Canvas {
    private final PhonePlanner owner;
    private final Image icon=RetroHub.product("chatgpt");
    private final Font normal=Font.getFont(0,Font.STYLE_PLAIN,Font.SIZE_SMALL);
    private final Font bold=Font.getFont(0,Font.STYLE_BOLD,Font.SIZE_SMALL);
    private boolean busy;
    private int page,pages,top,visible=1;
    private String body="",note;
    private Vector lines;
    private int wrapped;

    public Chat(PhonePlanner owner,String text,boolean end) {
        this.owner=owner;
        load(text);
        if(end) top=Integer.MAX_VALUE;
    }

    /** Header G, busy, page, pages. Then lines led by Q, A or E. */
    private void load(String text) {
        int cut=text.indexOf('\n');
        String[] head=PhonePlanner.split(cut<0?text:text.substring(0,cut),'\t');
        boolean running=head[1].equals("1");
        int now=Integer.parseInt(head[2]), all=Integer.parseInt(head[3]);
        busy=running;
        page=now;
        pages=all;
        body=cut<0?"":text.substring(cut+1);
        lines=null;
        note=null;
    }

    void update(String text) { load(text); repaint(); }

    void note(String text) { note=text; busy=false; repaint(); }

    boolean busy() { return busy; }

    int page() { return page; }

    String body() { return body; }

    private void wrap(int width) {
        Vector out=new Vector();
        String[] parts=pages==0?new String[0]:PhonePlanner.split(body,'\n');
        for(int i=0;i<parts.length;i++) {
            if(parts[i].length()==0) continue;
            String kind=parts[i].substring(0,1), text=parts[i].substring(1);
            Font f=kind.equals("A")?normal:bold;
            int from=0;
            do {
                int end=from, space=-1, used=0;
                while(end<text.length() && (used+=f.charWidth(text.charAt(end)))<=width) {
                    if(text.charAt(end)==' ') space=end;
                    end++;
                }
                if(end<text.length() && text.charAt(end)==' ') space=end;
                if(end<text.length() && space>from) end=space;
                else if(end==from && end<text.length()) end++;
                out.addElement(kind+text.substring(from,end));
                from=end;
                while(from>0 && from<text.length() && text.charAt(from)==' ') from++;
            } while(from<text.length());
        }
        lines=out;
        wrapped=width;
    }

    protected void keyPressed(int key) {
        if(key==KEY_NUM0) { owner.reload(); return; }
        int action=getGameAction(key);
        if(action==FIRE) { owner.question(); return; }
        if(action==LEFT) turn(-1,false);
        else if(action==RIGHT) turn(1,false);
        else if(action==UP) {
            if(top>0) { top=Math.max(0,top-step()); repaint(); }
            else turn(-1,true);
        } else if(action==DOWN) {
            if(lines!=null && top+visible<lines.size()) { top+=step(); repaint(); }
            else turn(1,false);
        }
    }

    protected void keyRepeated(int key) {
        int action=getGameAction(key);
        // Holding a key stops at the page border.
        if(action==UP && top>0 || action==DOWN && lines!=null && top+visible<lines.size()) keyPressed(key);
    }

    private int step() { return Math.max(1,visible-2); }

    private void turn(int by,boolean end) {
        if(page+by>=0 && page+by<pages) owner.turn(page+by,end);
    }

    protected void paint(Graphics g) { draw(g,getWidth(),getHeight()); }

    public void draw(Graphics g,int w,int h) {
        int line=Math.max(normal.getHeight(),bold.getHeight())+1;
        int head=Math.max(line+12,34), bottom=h-line-6;
        if(lines==null || wrapped!=w-18) wrap(w-18);
        visible=Math.max(1,(bottom-head-4)/line);
        top=Math.max(0,Math.min(top,lines.size()-visible));
        g.setColor(0x101c30);
        g.fillRect(0,0,w,h);
        if(icon!=null) g.drawImage(icon,6,head/2,Graphics.LEFT|Graphics.VCENTER);
        g.setColor(0xffffff);
        g.setFont(bold);
        g.drawString("ChatGPT",36,(head-line)/2,Graphics.LEFT|Graphics.TOP);
        g.setFont(normal);
        g.setColor(0xaedaff);
        if(pages>1) g.drawString((page+1)+"/"+pages,w-7,(head-line)/2,Graphics.RIGHT|Graphics.TOP);
        g.setColor(0x15243b);
        g.fillRect(0,head,w,bottom-head);
        int y=head+2;
        for(int i=top;i<lines.size() && i<top+visible;i++,y+=line) {
            String text=(String)lines.elementAt(i);
            char kind=text.charAt(0);
            if(kind=='Q') { g.setColor(0x1854a2); g.fillRect(0,y,w,line); }
            g.setColor(kind=='E'?0xffb345:0xffffff);
            g.setFont(kind=='A'?normal:bold);
            g.drawString(text.substring(1),8,y,Graphics.LEFT|Graphics.TOP);
        }
        if(lines.size()>visible) {
            int size=Math.max(12,(bottom-head)*visible/lines.size());
            g.setColor(0x6f9bd0);
            g.fillRect(w-4,head+(bottom-head-size)*top/(lines.size()-visible),3,size);
        }
        g.setFont(normal);
        if(pages==0) {
            g.setColor(0xd1e8ff);
            g.drawString("Was möchtest du wissen?",10,head+18,Graphics.LEFT|Graphics.TOP);
        }
        g.setColor(note!=null?0xffb345:0xaedaff);
        String hint=note!=null?note:busy?"Antwort kommt …":pages>1?"OK  Fragen    <  >  Blättern":"OK  Frage stellen";
        g.drawString(hint,8,bottom+3,Graphics.LEFT|Graphics.TOP);
    }
}
