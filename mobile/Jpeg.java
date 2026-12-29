import java.io.*;

/**
 * Reads camera photos in a quarter of their width and height. The phone's own decoder needs memory for all eight
 * megapixels. Here only four of the 64 frequencies of each block are kept, which gives the average of 4x4 pixels.
 */
final class Jpeg {
    /** Can end the work early. */
    interface Watch { boolean stopped(); }

    private static final int SMALL=1048576;
    /** Size of the stored picture, and EXIF orientation 1 to 8. */
    int width,height,orientation=1;
    /** Preview from the camera, or null. */
    byte[] thumb;
    /** Result of decode(). */
    int[] pixels;
    int pixelWidth,pixelHeight;

    private final InputStream in;
    private final byte[] buffer=new byte[8192];
    private int at,end;
    private boolean simple;
    private int[][] quant=new int[4][];
    /** Per table: symbol and length by the next nine bits, then the long codes. Direct current first. */
    private int[][] quick=new int[8][], most=new int[8][], shift=new int[8][];
    private byte[][] symbols=new byte[8][];
    private int[] ids,across,down,which;
    private int restart;

    Jpeg(InputStream in) { this.in=in; }

    private int read() throws IOException {
        if(at==end) {
            end=in.read(buffer,0,buffer.length);
            at=0;
            if(end<=0) { end=0; throw new EOFException(); }
        }
        return buffer[at++]&255;
    }

    private int two() throws IOException { int a=read(); return a<<8|read(); }

    /** Stops behind the size (brief) or at the start of the picture. */
    void head(boolean brief) throws IOException {
        if(two()!=0xffd8) throw new IOException("JPEG");
        while(true) {
            int mark=read();
            if(mark!=255) continue;
            while(mark==255) mark=read();
            if(mark==0 || mark==1 || mark>=0xd0 && mark<=0xd7) continue;
            if(mark==0xd9) throw new IOException("JPEG");
            byte[] part=new byte[Math.max(0,two()-2)];
            for(int i=0;i<part.length;i++) part[i]=(byte)read();
            try {
                if(mark==0xe1 && thumb==null) try { exif(part); } catch(IndexOutOfBoundsException broken) {}
                else if(mark==0xdb) quant(part);
                else if(mark==0xc4) huffman(part);
                else if(mark==0xdd) restart=pair(part,0,true);
                else if(mark>=0xc0 && mark<=0xcf && mark!=0xc8 && mark!=0xcc) {
                    simple=mark<=0xc1 && part[0]==8;
                    height=pair(part,1,true);
                    width=pair(part,3,true);
                    int n=part[5];
                    ids=new int[n]; across=new int[n]; down=new int[n]; which=new int[n];
                    for(int i=0;i<n;i++) {
                        ids[i]=part[6+3*i];
                        across[i]=part[7+3*i]>>4&15;
                        down[i]=part[7+3*i]&15;
                        which[i]=part[8+3*i]&3;
                    }
                    if(n==1) across[0]=down[0]=1;
                    if(width<1 || height<1) throw new IOException("JPEG");
                    if(brief) return;
                } else if(mark==0xda) { scan(part); return; }
            } catch(IndexOutOfBoundsException broken) { throw new IOException("JPEG"); }
        }
    }

    private static int pair(byte[] b,int i,boolean big) {
        int x=b[i]&255, y=b[i+1]&255;
        return big?x<<8|y:y<<8|x;
    }

    private static int four(byte[] b,int i,boolean big) {
        int x=pair(b,i,big), y=pair(b,i+2,big);
        return big?x<<16|y:y<<16|x;
    }

    private void exif(byte[] b) {
        if(b.length<20 || b[0]!='E' || b[1]!='x' || b[2]!='i' || b[3]!='f') return;
        boolean big=b[6]=='M';
        int dir=6+four(b,10,big), count=pair(b,dir,big);
        for(int i=0;i<count;i++) if(pair(b,dir+2+12*i,big)==0x112) {
            int o=pair(b,dir+10+12*i,big);
            if(o>0 && o<9) orientation=o;
        }
        int next=four(b,dir+2+12*count,big);
        if(next==0) return;
        dir=6+next;
        count=pair(b,dir,big);
        int from=0, size=0;
        for(int i=0;i<count;i++) {
            int tag=pair(b,dir+2+12*i,big);
            if(tag==0x201) from=6+four(b,dir+10+12*i,big);
            if(tag==0x202) size=four(b,dir+10+12*i,big);
        }
        if(from<6 || size<4 || size>b.length-from || b[from]!=-1 || b[from+1]!=-40) return;
        byte[] out=new byte[size];
        System.arraycopy(b,from,out,0,size);
        thumb=out;
    }

    private void quant(byte[] b) {
        for(int i=0;i<b.length;) {
            int head=b[i++], size=(head>>4)+1;
            int[] table=new int[64];
            for(int k=0;k<64;k++,i+=size) table[k]=size==1?b[i]&255:pair(b,i,true);
            quant[head&3]=table;
        }
    }

    private void huffman(byte[] b) {
        for(int i=0;i<b.length;) {
            int t=(b[i]>>4&1)*4+(b[i]&3), code=0, k=0, values=i+17;
            int[] fast=new int[512], top=new int[18], move=new int[18];
            int count=0;
            for(int n=1;n<=16;n++) count+=b[i+n]&255;
            byte[] symbol=new byte[count];
            System.arraycopy(b,values,symbol,0,count);
            for(int n=1;n<=16;n++) {
                move[n]=k-code;
                for(int j=b[i+n]&255;j>0;j--,k++,code++) if(n<=9)
                    for(int f=code<<9-n, stop=code+1<<9-n;f<stop;f++) fast[f]=n<<8|symbol[k]&255;
                // First code of this length and longer that is too big, left aligned to 16 bits.
                top[n]=code<<16-n;
                code<<=1;
            }
            top[17]=Integer.MAX_VALUE;
            quick[t]=fast; most[t]=top; shift[t]=move; symbols[t]=symbol;
            i=values+count;
        }
    }

    private int[] direct,rest;

    private void scan(byte[] b) throws IOException {
        if(ids==null) throw new IOException("JPEG");
        int n=b[0];
        // Several passes need all of the picture in memory.
        if(n!=ids.length) simple=false;
        direct=new int[ids.length];
        rest=new int[ids.length];
        for(int i=0;i<n && simple;i++) {
            if(b[1+2*i]!=(byte)ids[i]) simple=false;
            direct[i]=b[2+2*i]>>4&3;
            rest[i]=4+(b[2+2*i]&3);
        }
    }

    /** Can decode() handle this? */
    boolean fits() { return simple && (ids.length==1 || ids.length==3); }

    static boolean small(int w,int h) { return (long)w*h<=SMALL; }

    private int bits,have;
    private boolean over;

    /** At least 16 bits. Behind the end come zeros. */
    private void fill() throws IOException {
        while(have<=24) {
            int b=0;
            if(!over) {
                b=at<end?buffer[at++]&255:read();
                if(b==255) {
                    int mark=read();
                    while(mark==255) mark=read();
                    if(mark!=0) { over=true; next=mark; b=0; }
                }
            }
            bits|=b<<24-have;
            have+=8;
        }
    }

    private int next;

    private int symbol(int t) throws IOException {
        if(have<16) fill();
        int look=quick[t][bits>>>23];
        if(look!=0) {
            int n=look>>8;
            bits<<=n; have-=n;
            return look&255;
        }
        int code=bits>>>16, n=10;
        int[] top=most[t];
        while(code>=top[n]) n++;
        if(n>16) throw new IOException("JPEG");
        int s=symbols[t][(code>>16-n)+shift[t][n]]&255;
        bits<<=n; have-=n;
        return s;
    }

    private int number(int size) throws IOException {
        if(size==0) return 0;
        if(have<size) fill();
        int v=bits>>>32-size;
        bits<<=size; have-=size;
        return v<1<<size-1?v-(1<<size)+1:v;
    }

    /** False if the watch wanted to stop. */
    boolean decode(Watch watch) throws IOException {
        try { return work(watch); }
        catch(IndexOutOfBoundsException broken) { throw new IOException("JPEG"); }
        catch(NullPointerException missing) { throw new IOException("JPEG"); }
    }

    private boolean work(Watch watch) throws IOException {
        int n=ids.length, wide=1, high=1;
        for(int c=0;c<n;c++) {
            if(across[c]<1 || across[c]>4 || down[c]<1 || down[c]>4) throw new IOException("JPEG");
            wide=Math.max(wide,across[c]); high=Math.max(high,down[c]);
        }
        int columns=(width+8*wide-1)/(8*wide), rows=(height+8*high-1)/(8*high);
        int pw=(width+3)/4, ph=(height+3)/4;
        int[] out=new int[pw*ph];
        int[][] strip=new int[n][];
        int[] last=new int[n], span=new int[n];
        for(int c=0;c<n;c++) { span[c]=columns*across[c]*2; strip[c]=new int[span[c]*down[c]*2]; }
        int left=restart;
        for(int row=0;row<rows;row++) {
            if(watch!=null && watch.stopped()) return false;
            for(int column=0;column<columns;column++) {
                if(restart>0) {
                    if(left==0) {
                        // Skip to the marker, then start afresh.
                        while(!over) {
                            if(read()!=255) continue;
                            int mark=read();
                            if(mark!=0 && mark!=255) { over=true; next=mark; }
                        }
                        if(next>=0xd0 && next<=0xd7) over=false;
                        bits=0; have=0;
                        for(int c=0;c<n;c++) last[c]=0;
                        left=restart;
                    }
                    left--;
                }
                for(int c=0;c<n;c++) {
                    int[] q=quant[which[c]], to=strip[c];
                    int line=span[c], ac=rest[c];
                    for(int v=0;v<down[c];v++) for(int h=0;h<across[c];h++) {
                        last[c]+=number(symbol(direct[c])&15);
                        int x=0, y=0, xy=0;
                        for(int k=1;k<64;k++) {
                            int s=symbol(ac), size=s&15;
                            if(size==0) { if(s!=0xf0) break; k+=15; continue; }
                            k+=s>>4;
                            if(k<5) {
                                int value=number(size);
                                if(k==1) x=value*q[1]*116;
                                else if(k==2) y=value*q[2]*116;
                                else if(k==4) xy=value*q[4]*105;
                            } else {
                                if(have<size) fill();
                                bits<<=size; have-=size;
                            }
                        }
                        // Averages of the four quarters.
                        int middle=last[c]*q[0]*128+131072+512, p=(column*across[c]+h)*2+v*2*line;
                        to[p]=middle+x+y+xy>>10;
                        to[p+1]=middle-x+y-xy>>10;
                        to[p+line]=middle+x-y-xy>>10;
                        to[p+line+1]=middle-x-y+xy>>10;
                    }
                }
            }
            for(int y=0;y<2*high && row*2*high+y<ph;y++) {
                int o=(row*2*high+y)*pw, base=y*down[0]/high*span[0];
                if(n==1) for(int x=0;x<pw;x++) { int g=clip(strip[0][base+x]); out[o+x]=g<<16|g<<8|g; }
                else {
                    int[] ys=strip[0], us=strip[1], vs=strip[2];
                    int ub=y*down[1]/high*span[1], vb=y*down[2]/high*span[2], ya=across[0], ua=across[1], va=across[2];
                    for(int x=0;x<pw;x++) {
                        int g=ys[base+x*ya/wide], u=us[ub+x*ua/wide]-128, v=vs[vb+x*va/wide]-128;
                        out[o+x]=clip(g+(1436*v>>10))<<16|clip(g-(352*u+731*v>>10))<<8|clip(g+(1815*u>>10));
                    }
                }
            }
        }
        pixels=out; pixelWidth=pw; pixelHeight=ph;
        return true;
    }

    private static int clip(int v) { return v<0?0:v>255?255:v; }

    /**
     * Part of a picture, turned upright, that fits into w x h after enlarging the whole by zoom.
     * Returns {width, height} and leaves the pixels in out.
     */
    static int[] render(int[] from,int fw,int fh,int orientation,int w,int h,int zoom,int left,int top,int[] out) {
        boolean swap=orientation>4;
        int uw=swap?fh:fw, uh=swap?fw:fh;
        long bw=w*zoom, bh=h*zoom;
        int all=(int)Math.max(1,Math.min(bw,bh*uw/uh)), tall=(int)Math.max(1,Math.min(bh,bw*uh/uw));
        left=Math.max(0,Math.min(left,all-w));
        top=Math.max(0,Math.min(top,tall-h));
        int ow=Math.min(w,all), oh=Math.min(h,tall);
        int[] xs=new int[ow+1], ys=new int[oh+1];
        for(int i=0;i<=ow;i++) xs[i]=(int)((long)(left+i)*uw/all);
        for(int i=0;i<=oh;i++) ys[i]=(int)((long)(top+i)*uh/tall);
        // Position of the upright pixel 0,0 and the way to its neighbours.
        boolean backX=orientation==2 || orientation==3 || orientation==7 || orientation==8;
        boolean backY=orientation==3 || orientation==4 || orientation==6 || orientation==7;
        int zero=(backX?fw-1:0)+(backY?(fh-1)*fw:0), dx=backX?-1:1, dy=backY?-fw:fw;
        if(swap) { int t=dx; dx=dy; dy=t; }
        for(int y=0;y<oh;y++) for(int x=0;x<ow;x++) {
            int x0=xs[x], x1=Math.max(x0+1,xs[x+1]), y0=ys[y], y1=Math.max(y0+1,ys[y+1]), r=0, g=0, b=0;
            for(int v=y0;v<y1;v++) for(int u=x0, p=zero+x0*dx+v*dy;u<x1;u++, p+=dx) {
                int c=from[p];
                r+=c>>16&255; g+=c>>8&255; b+=c&255;
            }
            int n=(x1-x0)*(y1-y0);
            out[y*ow+x]=0xff000000|r/n<<16|g/n<<8|b/n;
        }
        return new int[]{ow,oh};
    }

    /** The orientation after one more turn clockwise. */
    static int turned(int orientation) { return "067852341".charAt(orientation)-'0'; }
}
