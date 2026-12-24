public class SyncSmoke extends RetroHub {
    private static byte[] cameraFrame(byte[] png,int width,boolean mirror) throws Exception {
        java.awt.image.BufferedImage qr=javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
        int height=width*3/4;
        java.awt.image.BufferedImage frame=new java.awt.image.BufferedImage(width,height,1);
        java.awt.Graphics2D g=frame.createGraphics();
        g.setColor(java.awt.Color.gray);
        g.fillRect(0,0,width,height);
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.rotate(0.055,width/2,height/2);
        int size=height*9/10;
        g.drawImage(qr,(width-size)/2+(mirror?size:0),(height-size)/2,mirror?-size:size,size,null);
        g.dispose();
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(frame,"jpeg",out);
        return out.toByteArray();
    }

    private static Object field(Object o,String name,Object value) throws Exception {
        java.lang.reflect.Field f=PhonePlanner.class.getDeclaredField(name);
        f.setAccessible(true);
        if(value!=null) f.set(o,value);
        return f.get(o);
    }

    private static javax.microedition.lcdui.Displayable await(javax.microedition.lcdui.Display display,Class wanted) throws Exception {
        for(int n=0;n<100;n++) {
            if(wanted.isInstance(display.getCurrent())) return display.getCurrent();
            Thread.sleep(20);
        }
        throw new Exception("expected "+wanted.getName()+", got "+display.getCurrent());
    }

    /** GPS, list, departures, back to the list and to the menu. */
    private void near(DeviceLink link,String host) throws Exception {
        javax.microedition.lcdui.Display display=javax.microedition.lcdui.Display.getDisplay(this);
        javax.microedition.lcdui.Displayable home=new javax.microedition.lcdui.Form("Menü");
        PhonePlanner p=new PhonePlanner(display);
        field(p,"link",link);
        field(p,"base",host);
        field(p,"expiry",Long.valueOf(Long.MAX_VALUE));
        javax.microedition.lcdui.Command back=(javax.microedition.lcdui.Command)field(p,"back",null);
        System.setProperty("microedition.location.version","1.0");
        javax.microedition.location.LocationProvider.blocked=true;
        p.open(host,PhonePlanner.NEAR,home);
        Thread.sleep(80);
        p.commandAction(back,display.getCurrent());
        Thread.sleep(80);
        if(display.getCurrent()!=home) throw new Exception("near cancel");
        javax.microedition.location.LocationProvider.blocked=false;
        p.open(host,PhonePlanner.NEAR,home);
        Agenda list=(Agenda)await(display,Agenda.class);
        list.keyPressed(list.getKeyCode(javax.microedition.lcdui.Canvas.LEFT));
        list.keyPressed(javax.microedition.lcdui.Canvas.KEY_POUND);
        list.keyPressed(list.getKeyCode(javax.microedition.lcdui.Canvas.DOWN));
        list.keyPressed(list.getKeyCode(javax.microedition.lcdui.Canvas.FIRE));
        Departures board=(Departures)await(display,Departures.class);
        if(!"stop 1".equals(field(p,"command",null))) throw new Exception("near choice");
        p.commandAction((javax.microedition.lcdui.Command)field(p,"reload",null),board);
        for(int n=0;n<100 && display.getCurrent()==board;n++) Thread.sleep(20);
        if(!(display.getCurrent() instanceof Departures) || display.getCurrent()==board) throw new Exception("near reload");
        p.commandAction(back,display.getCurrent());
        Thread.sleep(80);
        if(display.getCurrent()!=list || list.selection()!=1) throw new Exception("near list");
        p.commandAction(back,list);
        Thread.sleep(80);
        if(display.getCurrent()!=home) throw new Exception("near home");
    }

    public void startApp() {
        super.startApp();
        // Off the event thread, because the screens change through it.
        new Thread(new Runnable() { public void run() { check(); } }).start();
    }

    private void check() {
        try {
            String host="http://127.0.0.1:18770";
            byte[] png=java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("build/sample.png"));
            String digits=Qr.read(png);
            for(int w=160;w<=640;w*=2)
                if(!digits.equals(Qr.read(cameraFrame(png,w,false)))) throw new Exception("JPEG");
            if(!digits.equals(Qr.read(cameraFrame(png,320,true)))) throw new Exception("mirror");
            DeviceLink link=new DeviceLink(host,digits);
            if(!link.send("pair").startsWith("P\t")) throw new Exception("pair");
            try {
                link.send("calendar");
                throw new Error("forged response accepted");
            } catch(org.bouncycastle.crypto.InvalidCipherTextException expected) {}
            link.save();
            link.clear();
            if(DeviceLink.restore(host+"/other")!=null) throw new Exception("host");
            link=DeviceLink.restore(host);
            DeviceLink.forget();
            if(DeviceLink.restore(host)!=null) throw new Exception("forget");
            if(!link.warmIfFirst() || link.warmIfFirst()) throw new Exception("startup");
            byte[] sky=loadWeather(host,link);
            if(sky[1]!=50 || !decode(sky).startsWith("Köln\n")) throw new Exception("weather");
            if(new Departures(null,link.send("bus 2"),5).page()!=0) throw new Exception("bus");
            String groups=link.send("quick open tasks");
            String id=groups.substring(groups.lastIndexOf('\n')+1).substring(0,24);
            String tasks=link.send("list "+id);
            if(tasks.indexOf("Brötchen")==-1) throw new Exception("load");
            String ref=tasks.substring(tasks.indexOf('\n')+1).substring(0,24);
            if(!link.send("done "+ref).startsWith("T\t0\t7\tB")) throw new Exception("done");
            if(!link.send("sources").startsWith("S")) throw new Exception("sources");
            if(!link.send("open tasks").startsWith("T")) throw new Exception("last list");
            String cal=link.send("calendar");
            if(link.send("list "+cal.substring(cal.indexOf('\n')+1).substring(0,24)).indexOf("Termin")==-1)
                throw new Exception("calendar");
            near(link,host);
            if(!link.send("close").equals("OK")) throw new Exception("close");
            System.out.println("SYNC_OK");
        } catch(Throwable ex) { ex.printStackTrace(); }
        notifyDestroyed();
    }
}
