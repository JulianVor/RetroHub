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
        java.lang.reflect.Field f=o.getClass().getDeclaredField(name);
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

    private static void cell(String id) {
        System.setProperty("com.sonyericsson.net.cmcc","262");
        System.setProperty("com.sonyericsson.net.cmnc","01");
        System.setProperty("com.sonyericsson.net.lac","1234");
        System.setProperty("com.sonyericsson.net.cellid",id);
    }

    /** Network cell, list, departures, back to the list and to the menu. */
    private void near(DeviceLink link,String host) throws Exception {
        javax.microedition.lcdui.Display display=javax.microedition.lcdui.Display.getDisplay(this);
        javax.microedition.lcdui.Displayable home=new javax.microedition.lcdui.Form("Menü");
        PhonePlanner p=new PhonePlanner(display);
        field(p,"link",link);
        field(p,"base",host);
        field(p,"expiry",Long.valueOf(Long.MAX_VALUE));
        javax.microedition.lcdui.Command back=(javax.microedition.lcdui.Command)field(p,"back",null);
        javax.microedition.lcdui.Command nearby=(javax.microedition.lcdui.Command)field(p,"nearby",null);
        p.open(host,PhonePlanner.BUS,home);
        Departures own=(Departures)await(display,Departures.class);
        p.commandAction(nearby,own);
        wait("Das Handy nennt gerade keine Funkzelle");
        p.commandAction(back,display.getCurrent());
        cell("ffee");
        p.commandAction(nearby,own);
        wait("Diese Funkzelle ist nicht verzeichnet (262-1-4660-65518)");
        p.commandAction(back,display.getCurrent());
        // The answer to a cancelled search is ignored.
        cell("5");
        p.commandAction(nearby,own);
        wait("Suche Standort über Mobilfunk");
        p.commandAction(back,display.getCurrent());
        Thread.sleep(700);
        if(display.getCurrent()!=own) throw new Exception("near cancel");
        cell("1a2b");
        p.commandAction(nearby,own);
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
        if(display.getCurrent()!=own) throw new Exception("near home");
        p.commandAction((javax.microedition.lcdui.Command)field(p,"reload",null),own);
        for(int n=0;n<100 && display.getCurrent()==own;n++) Thread.sleep(20);
        if(!"bus".equals(field(p,"command",null)) || !(display.getCurrent() instanceof Departures)) throw new Exception("own reload");
        p.commandAction(back,display.getCurrent());
        Thread.sleep(80);
        if(display.getCurrent()!=home) throw new Exception("menu");
    }

    private static void press(Agenda list,int key) { list.keyPressed(key); }

    private static String text(javax.microedition.lcdui.Displayable d) {
        javax.microedition.lcdui.Form f=(javax.microedition.lcdui.Form)d;
        String all="";
        for(int i=0;i<f.size();i++) if(f.get(i) instanceof javax.microedition.lcdui.StringItem) all+=((javax.microedition.lcdui.StringItem)f.get(i)).getText()+"|";
        return all;
    }

    private Agenda moved(PhonePlanner p,Agenda old,int position) throws Exception {
        javax.microedition.lcdui.Display display=javax.microedition.lcdui.Display.getDisplay(this);
        for(int n=0;n<150;n++) {
            if(display.getCurrent() instanceof Agenda) {
                Agenda now=(Agenda)display.getCurrent();
                if(now.offset()+now.selection()==position && !((Boolean)field(p,"busy",null)).booleanValue()) return now;
            }
            Thread.sleep(20);
        }
        throw new Exception("position "+position);
    }

    private String wait(String start) throws Exception {
        javax.microedition.lcdui.Display display=javax.microedition.lcdui.Display.getDisplay(this);
        for(int n=0;n<150;n++) {
            if(display.getCurrent() instanceof javax.microedition.lcdui.Form && text(display.getCurrent()).startsWith(start)) return text(display.getCurrent());
            Thread.sleep(20);
        }
        throw new Exception("expected "+start+" got "+display.getCurrent()+(display.getCurrent() instanceof javax.microedition.lcdui.Form?text(display.getCurrent()):""));
    }

    /** Scroll, jump by letter, details, save from details and from the list. */
    private void contacts(DeviceLink link,String host) throws Exception {
        javax.microedition.lcdui.Display display=javax.microedition.lcdui.Display.getDisplay(this);
        javax.microedition.lcdui.Displayable home=new javax.microedition.lcdui.Form("Menü");
        PhonePlanner p=new PhonePlanner(display);
        field(p,"link",link);
        field(p,"base",host);
        field(p,"expiry",Long.valueOf(Long.MAX_VALUE));
        System.setProperty("microedition.pim.version","1.0");
        javax.microedition.lcdui.Command back=(javax.microedition.lcdui.Command)field(p,"back",null);
        javax.microedition.lcdui.Command store=(javax.microedition.lcdui.Command)field(p,"store",null);
        p.open(host,PhonePlanner.CONTACTS,home);
        Agenda list=(Agenda)await(display,Agenda.class);
        press(list,'2'); list=moved(p,list,20);
        press(list,'2'); list=moved(p,list,40);
        press(list,'2'); list=moved(p,list,0);
        press(list,'3'); press(list,'1'); list=moved(p,list,0);
        press(list,'6'); list=moved(p,list,60);
        for(int i=59;i>=55;i--) { press(list,list.getKeyCode(javax.microedition.lcdui.Canvas.UP)); list=moved(p,list,i); }
        press(list,'9'); list=moved(p,list,80);
        press(list,list.getKeyCode(javax.microedition.lcdui.Canvas.DOWN)); list=moved(p,list,80);
        press(list,list.getKeyCode(javax.microedition.lcdui.Canvas.FIRE));
        if(!wait("Zoë Groß|").equals("Zoë Groß|+49 (0)170 1|040/22|33|z@example.org|Firma|Chefin|Weg 1, Ort|")) throw new Exception("card");
        javax.microedition.pim.PIM.denied=true;
        p.commandAction(store,display.getCurrent());
        wait("Zugriff auf das Telefonbuch wurde nicht");
        javax.microedition.pim.PIM.denied=false;
        p.commandAction(back,display.getCurrent());
        list=moved(p,list,80);
        p.commandAction(store,list);
        if(wait("Im Telefon gespeichert: Zoë Groß").indexOf("gepasst: 2 Angaben")<0) throw new Exception("lost");
        String saved=javax.microedition.pim.PIM.saved.toString();
        if(!saved.equals("[{100/8=[null, null, Weg 1, Ort, null, null, null], 103/8=z@example.org, 106/0=[Groß, Zoë, null, null, null], 109/0=Firma, 115/16=+491701, 115/8=04022}]"))
            throw new Exception(saved);
        p.commandAction(back,display.getCurrent());
        list=moved(p,list,80);
        p.commandAction(store,list);
        wait("Diesen Kontakt hast du");
        if(javax.microedition.pim.PIM.saved.size()!=1) throw new Exception("twice");
        p.commandAction(back,display.getCurrent());
        list=moved(p,list,80);
        p.commandAction(back,list);
        Thread.sleep(80);
        if(display.getCurrent()!=home) throw new Exception("contacts home");
    }

    private Chat shown(PhonePlanner p,String start,boolean busy) throws Exception {
        for(int n=0;n<250;n++) {
            Object now=javax.microedition.lcdui.Display.getDisplay(this).getCurrent();
            if(now instanceof Chat && ((Chat)now).busy()==busy && ((Chat)now).body().startsWith(start)) return (Chat)now;
            Thread.sleep(20);
        }
        throw new Exception("chat "+start);
    }

    private void pressed(Chat chat,int action) {
        // Paint first, because scrolling depends on the wrapped text.
        chat.draw(javax.microedition.lcdui.Image.createImage(240,226).getGraphics(),240,226);
        chat.keyPressed(chat.getKeyCode(action));
    }

    private void chat(DeviceLink link,String host) throws Exception {
        StringBuffer long_=new StringBuffer();
        for(int i=0;i<200;i++) long_.append("ä€");
        String[] parts=PhonePlanner.parts(long_+"\ud83d\ude00");
        String joined="";
        for(int i=0;i<parts.length;i++) {
            joined+=parts[i];
            if(("say 99 "+parts[i]).getBytes("UTF-8").length>100) throw new Exception("part size");
        }
        if(!joined.equals(long_+"\ud83d\ude00")) throw new Exception("parts");
        javax.microedition.lcdui.Display display=javax.microedition.lcdui.Display.getDisplay(this);
        javax.microedition.lcdui.Displayable home=new javax.microedition.lcdui.Form("Menü");
        PhonePlanner p=new PhonePlanner(display);
        field(p,"link",link);
        field(p,"base",host);
        field(p,"expiry",Long.valueOf(Long.MAX_VALUE));
        javax.microedition.lcdui.Command back=(javax.microedition.lcdui.Command)field(p,"back",null);
        javax.microedition.lcdui.Command send=(javax.microedition.lcdui.Command)field(p,"send",null);
        p.open(host,PhonePlanner.CHAT,home);
        Chat chat=shown(p,"",false);
        pressed(chat,javax.microedition.lcdui.Canvas.FIRE);
        javax.microedition.lcdui.TextBox box=(javax.microedition.lcdui.TextBox)await(display,javax.microedition.lcdui.TextBox.class);
        String question="Größe? "+long_.toString().substring(0,150);
        box.setString(question);
        p.commandAction(back,box);
        chat=shown(p,"",false);
        pressed(chat,javax.microedition.lcdui.Canvas.FIRE);
        box=(javax.microedition.lcdui.TextBox)await(display,javax.microedition.lcdui.TextBox.class);
        if(!box.getString().equals(question)) throw new Exception("draft");
        p.commandAction(send,box);
        chat=shown(p,"Q"+question+"\nAErster Teil",true);
        Chat same=shown(p,"Q"+question+"\nAErster Teil, zweiter",false);
        if(chat!=same) throw new Exception("grows in place");
        // Down runs through the first page and on to the second.
        for(int n=0;n<80 && display.getCurrent()==chat;n++) pressed(chat,javax.microedition.lcdui.Canvas.DOWN);
        chat=shown(p,"A",false);
        if(chat.page()!=1) throw new Exception("page");
        pressed(chat,javax.microedition.lcdui.Canvas.UP);
        chat=shown(p,"Q"+question,false);
        if(chat.page()!=0) throw new Exception("page back");
        pressed(chat,javax.microedition.lcdui.Canvas.FIRE);
        box=(javax.microedition.lcdui.TextBox)await(display,javax.microedition.lcdui.TextBox.class);
        if(box.getString().length()!=0) throw new Exception("draft kept");
        p.commandAction(back,box);
        chat=shown(p,"Q"+question,false);
        p.commandAction((javax.microedition.lcdui.Command)field(p,"fresh",null),chat);
        chat=shown(p,"",false);
        for(int n=0;n<100 && chat.body().length()>0;n++) { Thread.sleep(20); chat=shown(p,"",false); }
        if(chat.body().length()>0) throw new Exception("new chat");
        p.commandAction(back,chat);
        Thread.sleep(80);
        if(display.getCurrent()!=home) throw new Exception("chat home");
    }

    static final class TestPlayer implements javax.microedition.media.Player {
        long time;
        int state=STARTED;
        public long setMediaTime(long value) { return time=value; }
        public long getMediaTime() { return time; }
        public long getDuration() { return 5400000000L; }
        public int getState() { return state; }
        public void start() { state=STARTED; }
        public void stop() { state=PREFETCHED; }
        public void close() { state=CLOSED; }
        public void prefetch() {}
        public void realize() {}
        public void deallocate() {}
        public void setLoopCount(int count) {}
        public String getContentType() { return "audio/mpeg"; }
        public void addPlayerListener(javax.microedition.media.PlayerListener l) {}
        public void removePlayerListener(javax.microedition.media.PlayerListener l) {}
        public javax.microedition.media.Control[] getControls() { return null; }
        public javax.microedition.media.Control getControl(String type) { return null; }
    }

    private void podcasts(DeviceLink link) throws Exception {
        javax.microedition.lcdui.Display display=javax.microedition.lcdui.Display.getDisplay(this);
        javax.microedition.lcdui.Form home=new javax.microedition.lcdui.Form("Menü");
        String host="podtest"+System.currentTimeMillis();
        Podcasts ui=new Podcasts(display,home,link,host);
        // The lower priority number gets the middle key.
        if(((javax.microedition.lcdui.Command)field(ui,"details",null)).getPriority()>=((javax.microedition.lcdui.Command)field(ui,"refresh",null)).getPriority()) throw new Exception("middle key");
        String sub=link.send("pod").substring(2,22);
        String id=link.send("pod list "+sub).substring(2,22);
        if(!link.send("pod page "+sub+" 0").startsWith("L\t0\t1\t10\n"+id)) throw new Exception("pod page");
        byte[] art=link.showCover(sub);
        for(int i=0;art.length==4 && i<10;i++) { Thread.sleep(100); art=link.showCover(sub); }
        if(javax.microedition.lcdui.Image.createImage(art,0,art.length).getWidth()!=44) throw new Exception("show art");
        PodcastFiles.Track show=new PodcastFiles.Track();
        show.showTag="test";
        PodcastFiles.cover(show,art);
        if(PodcastFiles.cover(show,null).length!=art.length) throw new Exception("show cache");
        show.showTag="changed";
        if(PodcastFiles.cover(show,null)!=null) throw new Exception("wrong cover");
        PodcastFiles files=(PodcastFiles)field(ui,"files",null);
        PodcastFiles.Track t=new PodcastFiles.Track();
        t.title="Offline"; t.show="Test"; t.date=""; t.id=id;
        Downloads.Job audio=new Downloads.Job(files,t,link);
        MapStore.Area dummy=new MapStore.Area();
        dummy.name="Nicht laden"; dummy.id="cancel";
        Downloads.Job skipped=new Downloads.Job(new MapStore(),dummy,link);
        synchronized(downloads) {
            if(!downloads.add(display,audio) || downloads.add(display,new Downloads.Job(files,t,link))) throw new Exception("duplicate");
            if(!downloads.add(display,skipped) || downloads.pending()!=2) throw new Exception("queue");
            if(downloads.library(host)!=files || downloads.track(files,id)!=t) throw new Exception("shared library");
            skipped.cancelled=true;
        }
        downloads.open(display,home,null,null);
        Thread.sleep(80);
        javax.microedition.lcdui.Displayable center=display.getCurrent();
        ((javax.microedition.lcdui.CommandListener)center).commandAction((javax.microedition.lcdui.Command)field(center,"back",null),center);
        for(int i=0;i<500 && downloads.pending()!=0;i++) Thread.sleep(20);
        if(!audio.finished || audio.percent!=100 || !skipped.finished || !"Abgebrochen".equals(skipped.status))
            throw new Exception("audio "+audio.status+" and "+skipped.status);
        if(t.url.length()==0 || downloads.library(host)!=null) throw new Exception("MP3 missing");
        TestPlayer player=new TestPlayer();
        PodcastPanel panel=new PodcastPanel(ui,PodcastPanel.PLAYER,t,null,0);
        field(ui,"track",t); field(ui,"player",player); field(ui,"playing",panel);
        int left=panel.getKeyCode(PodcastPanel.LEFT),right=panel.getKeyCode(PodcastPanel.RIGHT);
        player.time=3000000L;
        panel.keyPressed(left);
        if(player.time!=0) throw new Exception("skip before start");
        player.time=player.getDuration()-4000000L;
        panel.keyPressed(right);
        if(player.time!=player.getDuration()) throw new Exception("skip past end");
        player.time=813900000L;
        panel.keyPressed(right);
        if(player.time!=823900000L || player.state!=TestPlayer.STARTED || t.seconds!=823)
            throw new Exception("skip forward");
        ui.pause();
        panel.keyPressed(left);
        if(player.state!=TestPlayer.PREFETCHED || player.time!=813900000L || t.seconds!=813)
            throw new Exception("skip while paused");
        extras(display,ui,panel,player);
        player.time=803900000L;
        panel.keyPressed(right);
        ui.shutdown();
        PodcastFiles restored=new PodcastFiles(host);
        restored.load();
        PodcastFiles.Track saved=restored.find(id);
        if(!"Weiter bei 13:33".equals(saved.status()) || !saved.url.endsWith(".mp3")) throw new Exception("bookmark");
        restored.flush(link);
        if(!link.send("pod list "+sub).endsWith("\t813")) throw new Exception("progress");
        Podcasts.seek(player,saved.seconds);
        if(player.time!=813000000L) throw new Exception("resume");
        Podcasts offline=new Podcasts(display,home,null,host);
        offline.begin();
        PodcastPanel library=(PodcastPanel)field(offline,"root",null);
        if(library.selection()!=0) throw new Exception("continue selection");
        offline.commandAction(library.primary,library);
        PodcastView queue=(PodcastView)field(offline,"episodes",null);
        if(queue.visibleTrack(0).seconds!=813) throw new Exception("continue list");
        offline.openTrack();
        PodcastPanel details=(PodcastPanel)field(offline,"detail",null);
        if(!"Weiter".equals(details.primary.getLabel())) throw new Exception("continue action");
        field(offline,"track",saved);
        field(offline,"player",player);
        offline.playerUpdate(player,javax.microedition.media.PlayerListener.END_OF_MEDIA,null);
        Thread.sleep(180);
        PodcastFiles checked=new PodcastFiles(host);
        checked.load();
        if(checked.find(id).seconds!=-1) throw new Exception("heard");
        saved.url=""; restored.save(saved);
    }


    /** Media keys, their light and the headset. */
    private void extras(javax.microedition.lcdui.Display display,Podcasts ui,PodcastPanel panel,TestPlayer player) throws Exception {
        PlayerExtras extra=(PlayerExtras)field(ui,"extras",null);
        java.lang.reflect.Method controls=Podcasts.class.getDeclaredMethod("controls",new Class[]{boolean.class});
        controls.setAccessible(true);
        javax.microedition.lcdui.Command select=javax.microedition.lcdui.List.SELECT_COMMAND, back=(javax.microedition.lcdui.Command)field(extra,"back",null);
        panel.setCommandListener(ui);
        display.setCurrent(panel);
        controls.invoke(ui,new Object[]{Boolean.FALSE});
        // Play and pause are known, the light follows.
        panel.keyPressed(-23);
        if(player.state!=TestPlayer.STARTED || !panel.active || !com.nokia.mid.ui.DeviceControl.last.equals("1 100")) throw new Exception("play key");
        panel.keyPressed(-23);
        if(player.state!=TestPlayer.PREFETCHED || panel.active || !com.nokia.mid.ui.DeviceControl.last.equals("1 0")) throw new Exception("pause key");
        // Volume and Walkman ask nothing. Others are learned once.
        panel.keyPressed(-36); panel.keyPressed(-22);
        Thread.sleep(80);
        if(display.getCurrent()!=panel) throw new Exception("reserved keys");
        for(int i=0;i<2;i++) {
            panel.keyPressed(-101-i);
            javax.microedition.lcdui.List ask=(javax.microedition.lcdui.List)await(display,javax.microedition.lcdui.List.class);
            ask.setSelectedIndex(i,true);
            extra.commandAction(select,ask);
            reached(display,panel);
        }
        player.time=100000000L;
        panel.keyPressed(-102);
        if(player.time!=110000000L) throw new Exception("forward key");
        panel.keyPressed(-101); panel.keyPressed(-101);
        if(player.time!=90000000L) throw new Exception("back key");
        // The headset: chosen from the paired devices, asked only while it plays.
        Headset.every=40;
        ui.commandAction((javax.microedition.lcdui.Command)field(ui,"settings",null),panel);
        javax.microedition.lcdui.List options=(javax.microedition.lcdui.List)await(display,javax.microedition.lcdui.List.class);
        javax.bluetooth.LocalDevice.on=false;
        extra.commandAction(select,options);
        await(display,javax.microedition.lcdui.Alert.class);
        display.setCurrent(options);
        reached(display,options);
        javax.bluetooth.LocalDevice.on=true;
        extra.commandAction(select,options);
        for(int n=0;n<100 && display.getCurrent()==options;n++) Thread.sleep(20);
        javax.microedition.lcdui.List devices=(javax.microedition.lcdui.List)display.getCurrent();
        if(devices.size()!=3 || !devices.getString(2).equals("Kopfhörer")) throw new Exception("paired");
        devices.setSelectedIndex(2,true);
        extra.commandAction(select,devices);
        for(int n=0;n<100 && display.getCurrent()==devices;n++) Thread.sleep(20);
        options=(javax.microedition.lcdui.List)display.getCurrent();
        if(!options.getString(0).equals("Headset: Kopfhörer")) throw new Exception("headset name");
        extra.commandAction(back,options);
        reached(display,panel);
        panel.keyPressed(-23);
        Thread.sleep(300);
        if(player.state!=TestPlayer.STARTED || javax.bluetooth.RemoteDevice.asked<3) throw new Exception("headset present "+javax.bluetooth.RemoteDevice.asked);
        javax.bluetooth.RemoteDevice.reachable=false;
        for(int n=0;n<100 && player.state==TestPlayer.STARTED;n++) Thread.sleep(20);
        if(player.state!=TestPlayer.PREFETCHED || panel.active) throw new Exception("headset gone");
        // Without the headset the loudspeaker is what the user wants, and nobody keeps calling.
        int asked=javax.bluetooth.RemoteDevice.asked;
        panel.keyPressed(-23);
        Thread.sleep(300);
        if(player.state!=TestPlayer.STARTED || javax.bluetooth.RemoteDevice.asked!=asked+1) throw new Exception("without headset");
        // Headphones: plugging in changes nothing, unplugging pauses, starting without them is fine.
        ui.pause();
        Presence.every=20;
        for(int n=0;n<100 && javax.microedition.sensor.SensorManager.plugOpen;n++) Thread.sleep(20);
        panel.keyPressed(-23);
        Thread.sleep(150);
        if(player.state!=TestPlayer.STARTED || !javax.microedition.sensor.SensorManager.plugOpen) throw new Exception("no headphones");
        javax.microedition.sensor.SensorManager.plugged=1;
        Thread.sleep(150);
        if(player.state!=TestPlayer.STARTED) throw new Exception("plugged in");
        javax.microedition.sensor.SensorManager.plugged=0;
        for(int n=0;n<100 && (player.state==TestPlayer.STARTED || javax.microedition.sensor.SensorManager.plugOpen);n++) Thread.sleep(20);
        if(player.state!=TestPlayer.PREFETCHED || panel.active || javax.microedition.sensor.SensorManager.plugOpen) throw new Exception("unplugged");
        // Everything is stored.
        PlayerExtras again=new PlayerExtras(ui,display);
        if(!"00AA".equals(field(again,"address",null)) || ((int[])field(again,"keys",null)).length!=4) throw new Exception("not stored");
        // Device test.
        extra.options(panel);
        for(int n=0;n<100 && !(display.getCurrent() instanceof javax.microedition.lcdui.List);n++) Thread.sleep(20);
        options=(javax.microedition.lcdui.List)display.getCurrent();
        options.setSelectedIndex(2,true);
        extra.commandAction(select,options);
        reached(display,(javax.microedition.lcdui.Displayable)field(extra,"test",null));
        javax.microedition.lcdui.Canvas test=(javax.microedition.lcdui.Canvas)display.getCurrent();
        java.lang.reflect.Method press=test.getClass().getDeclaredMethod("keyPressed",new Class[]{int.class});
        press.setAccessible(true);
        press.invoke(test,new Object[]{Integer.valueOf('1')});
        press.invoke(test,new Object[]{Integer.valueOf('7')});
        press.invoke(test,new Object[]{Integer.valueOf(-105)});
        ui.playerUpdate(player,"accessory","x");
        Thread.sleep(200);
        String log=field(extra,"lines",null).toString();
        if(log.indexOf("Ereignis accessory x")<0 || log.indexOf("Taste -105")<0 || log.indexOf("Licht 1: an?")<0 || log.indexOf("Licht 7: gibt es nicht")<0
            || log.indexOf("Sensoren: acceleration")<0 || log.indexOf("Headset weg")<0 || log.indexOf("Kopfhörer: 1")<0) throw new Exception("log "+log);
        extra.commandAction(back,test);
        for(int n=0;n<100 && display.getCurrent()==test;n++) Thread.sleep(20);
        extra.commandAction(back,display.getCurrent());
        reached(display,panel);
        ui.pause();
        Headset.every=3000;
        Presence.every=500;
    }

    private static javax.microedition.lcdui.List maplist(javax.microedition.lcdui.Display display,String start) throws Exception {
        for(int n=0;n<1500;n++) {
            if(display.getCurrent() instanceof javax.microedition.lcdui.List && ((javax.microedition.lcdui.List)display.getCurrent()).getString(0).startsWith(start))
                return (javax.microedition.lcdui.List)display.getCurrent();
            Thread.sleep(20);
        }
        throw new Exception("expected "+start+" got "+display.getCurrent());
    }

    private static String names(PlaceList list) throws Exception {
        java.util.Vector rows=(java.util.Vector)field(list,"rows",null);
        String out="";
        for(int i=0;i<rows.size();i++) out+=((PlaceList.Place)rows.elementAt(i)).name+"|";
        return out;
    }

    private static PlaceList shoplist(javax.microedition.lcdui.Display display,PlaceList old) throws Exception {
        for(int n=0;n<100 && (display.getCurrent()==old || !(display.getCurrent() instanceof PlaceList));n++) Thread.sleep(20);
        return (PlaceList)display.getCurrent();
    }

    private static void state(String hours,String time,String holidays,int state,String text) throws Exception {
        Hours h=new Hours(hours,new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").parse(time),holidays);
        if(h.state!=state || !h.text.equals(text)) throw new Exception(hours+" "+time+": "+h.state+" "+h.text);
    }

    /** Opening hours, categories, open only, search by name, details. */
    private void shops(javax.microedition.lcdui.Display display,Maps ui,MapView view,javax.microedition.lcdui.List options) throws Exception {
        String shop="420-1320,=,=,=,=,=,,?",bar="1080-1500,=,=,=,1080-1560,=,,=";
        // 21 December 2026 is a Monday.
        state(shop,"2026-12-21 06:59","",0,"zu, öffnet 07:00");
        state(shop,"2026-12-21 12:00","",1,"offen bis 22:00");
        state(shop,"2026-12-21 21:35","",2,"schließt um 22:00");
        state(shop,"2026-12-21 22:00","",0,"zu, öffnet morgen 07:00");
        state(shop,"2026-12-19 23:00","",0,"zu, öffnet Mo 07:00");
        state(shop,"2026-12-26 12:00","20261225 20261226",-1,"Feiertag, Zeiten unsicher");
        state(shop,"2026-12-24 23:00","20261225 20261226",0,"zu, öffnet Mo 07:00");
        state(bar,"2026-12-22 00:10","",1,"offen bis 01:00");
        state(bar,"2026-12-26 01:45","",2,"schließt um 02:00");
        state("960-1440,=,=,=,=,=,=,=","2026-12-22 18:00","",1,"offen bis 24:00");
        state("0-1440,=,=,=,=,=,=,=","2026-12-25 18:00","20261225",1,"rund um die Uhr offen");
        state(",=,=,=,=,=,=,=","2026-12-22 18:00","",0,"geschlossen");
        state("","2026-12-22 18:00","",-1,"Zeiten unbekannt");
        state("!nach Vereinbarung","2026-12-22 18:00","",-1,"Zeiten in den Details");
        if(!Hours.table("480-720+840-1080,=,=,=,=,540-1440,,?").equals("Mo–Fr: 08:00–12:00, 14:00–18:00\nSa: 09:00–24:00\nSo: geschlossen\nFeiertag: nicht angegeben"))
            throw new Exception(Hours.table("480-720+840-1080,=,=,=,=,540-1440,,?"));
        javax.microedition.lcdui.Command back=(javax.microedition.lcdui.Command)field(ui,"back",null);
        int zoom=view.zoom,x=view.cx,y=view.cy;
        view.cx=view.area.x; view.cy=view.area.y; view.zoom=13;
        pick(ui,options,"Einblenden");
        javax.microedition.lcdui.List layers=(javax.microedition.lcdui.List)field(ui,"layers",null);
        reached(display,layers);
        if(layers.size()!=Maps.GROUPS.length()+2 || !layers.getString(2).equals("Restaurant")) throw new Exception("layers");
        javax.microedition.lcdui.Command apply=(javax.microedition.lcdui.Command)field(ui,"apply",null);
        // Without pairing there are no stops, shops work offline.
        layers.setSelectedIndex(0,true);
        ui.commandAction(apply,layers);
        if(view.hasStops() || view.layers()) throw new Exception("stops without pairing");
        layers.setSelectedIndex(0,false);
        layers.setSelectedIndex(1,true);
        layers.setSelectedIndex(2,true);
        ui.commandAction(apply,layers);
        shown(view,"Großmarkt Süd|Immer Zu|Ohne Zeit|Trattoria|");
        reached(display,view);
        if(view.selected<0 || view.shop()==null || field(ui,"middle",null)!=field(ui,"info",null)) throw new Exception("shop markers");
        // 7 and 9 change the shop, a reload keeps the choice, the middle key opens the details and Back returns to the map.
        for(int n=0;n<4 && !view.shop().name.equals("Großmarkt Süd");n++) view.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM9);
        if(!view.shop().name.equals("Großmarkt Süd")) throw new Exception("shop choice");
        view.reload();
        for(int n=0;n<250 && field(view,"loading",null)!=null;n++) Thread.sleep(20);
        if(field(view,"loading",null)!=null || view.shop()==null || !view.shop().name.equals("Großmarkt Süd")) throw new Exception("shop choice lost");
        view.middle();
        javax.microedition.lcdui.Form card=(javax.microedition.lcdui.Form)await(display,javax.microedition.lcdui.Form.class);
        if(!card.getTitle().equals("Großmarkt Süd") || text(card).indexOf("Weg 1, Ort")<0 || card.size()!=3) throw new Exception("card "+text(card));
        ui.commandAction(back,card);
        if(await(display,MapView.class)!=view) throw new Exception("card back");
        // Known surroundings are not read again.
        view.keyPressed(view.getKeyCode(javax.microedition.lcdui.Canvas.LEFT));
        if(field(view,"loading",null)!=null) throw new Exception("needless load");
        // The same as a list.
        ui.commandAction((javax.microedition.lcdui.Command)field(ui,"more",null),view);
        options=(javax.microedition.lcdui.List)field(ui,"options",null);
        pick(ui,options,"Eingeblendete Läden als Liste");
        PlaceList list=shoplist(display,null);
        if(((java.util.Vector)field(list,"rows",null)).size()!=4) throw new Exception("layer list "+names(list));
        ui.commandAction((javax.microedition.lcdui.Command)field(ui,"details",null),list);
        await(display,javax.microedition.lcdui.Form.class);
        ui.commandAction(back,display.getCurrent());
        reached(display,list);
        ui.commandAction(back,list);
        reached(display,view);
        // Only open ones, then nothing.
        pick(ui,options,"Einblenden");
        layers=(javax.microedition.lcdui.List)field(ui,"layers",null);
        if(!layers.isSelected(1) || !layers.isSelected(2) || layers.isSelected(3) || layers.isSelected(15)) throw new Exception("layer state");
        layers.setSelectedIndex(15,true);
        ui.commandAction(apply,layers);
        shown(view,"Großmarkt Süd|Trattoria|");
        pick(ui,options,"Einblenden");
        layers=(javax.microedition.lcdui.List)field(ui,"layers",null);
        for(int k=0;k<16;k++) layers.setSelectedIndex(k,false);
        ui.commandAction(apply,layers);
        if(view.layers() || view.selected>=0 || field(view,"stops",null)!=null || field(ui,"middle",null)!=field(ui,"locate",null)) throw new Exception("layer off");
        // By name.
        pick(ui,options,"Läden nach Name suchen");
        javax.microedition.lcdui.TextBox box=(javax.microedition.lcdui.TextBox)await(display,javax.microedition.lcdui.TextBox.class);
        box.setString("markt");
        ui.commandAction((javax.microedition.lcdui.Command)field(ui,"find",null),box);
        list=shoplist(display,null);
        if(!names(list).equals("Großmarkt Süd|")) throw new Exception(names(list));
        ui.commandAction((javax.microedition.lcdui.Command)field(ui,"filter",null),list);
        list=shoplist(display,list);
        if(!names(list).equals("Großmarkt Süd|") || !list.selected().now.text.startsWith("rund um")) throw new Exception("open "+names(list));
        ui.commandAction((javax.microedition.lcdui.Command)field(ui,"details",null),list);
        card=(javax.microedition.lcdui.Form)await(display,javax.microedition.lcdui.Form.class);
        ui.commandAction((javax.microedition.lcdui.Command)field(ui,"onMap",null),card);
        if(await(display,MapView.class)!=view || !"Großmarkt Süd".equals(view.pin)) throw new Exception("shop on map");
        view.zoom=zoom; view.cx=x; view.cy=y;
        String[] wishes={"GROSSMARKT s","pizza","größe","gibtsnicht"}, hits={"Großmarkt Süd|","Trattoria|","Bäcker Größe|",""};
        for(int i=0;i<4;i++) {
            java.util.Vector found=MapStore.places(view.area,(char)0,wishes[i],view.cx,view.cy,false,50,new String[1],ui);
            if(!names(new PlaceList("","",found,null)).equals(hits[i])) throw new Exception(wishes[i]);
        }
        if(MapStore.places(view.area,'S',"",view.cx,view.cy,false,2,new String[1],ui).size()!=2) throw new Exception("limit");
        if(MapStore.places(view.area,'W',"",view.cx,view.cy,false,2,new String[1],ui).size()!=0) throw new Exception("no such places");
    }

    private static void pick(Maps ui,javax.microedition.lcdui.List list,String entry) throws Exception {
        for(int n=0;n<list.size();n++) if(list.getString(n).equals(entry)) {
            list.setSelectedIndex(n,true);
            ui.commandAction(javax.microedition.lcdui.List.SELECT_COMMAND,list);
            return;
        }
        throw new Exception("no entry "+entry);
    }

    private static void reached(javax.microedition.lcdui.Display display,javax.microedition.lcdui.Displayable wanted) throws Exception {
        for(int n=0;n<100 && display.getCurrent()!=wanted;n++) Thread.sleep(20);
        if(display.getCurrent()!=wanted) throw new Exception("expected "+wanted+" got "+display.getCurrent());
    }

    private static void shown(MapView view,String wanted) throws Exception {
        String have="";
        for(int n=0;n<250;n++) {
            String[] names=(String[])field(view,"stops",null);
            have="";
            if(names!=null && field(view,"loading",null)==null) {
                names=(String[])names.clone();
                java.util.Arrays.sort(names);
                for(int i=0;i<names.length;i++) have+=names[i]+"|";
                if(have.equals(wanted)) return;
            }
            Thread.sleep(20);
        }
        throw new Exception("shown "+have+" "+view.note);
    }

    private static void held(int x,int y,int z) {
        javax.microedition.sensor.SensorManager.x=x;
        javax.microedition.sensor.SensorManager.y=y;
        javax.microedition.sensor.SensorManager.z=z;
    }

    private static void turned(MapView view,int side) throws Exception {
        for(int n=0;n<150;n++) {
            if(Integer.valueOf(side).equals(field(view,"turned",null))) return;
            Thread.sleep(20);
        }
        throw new Exception("turned "+field(view,"turned",null)+" instead of "+side);
    }

    private static int[] pixels(javax.microedition.lcdui.Image image) {
        int[] p=new int[image.getWidth()*image.getHeight()];
        image.getRGB(p,0,image.getWidth(),0,0,image.getWidth(),image.getHeight());
        return p;
    }

    /** Landscape by sensor and by hand. */
    private void turning(javax.microedition.lcdui.Display display,Maps ui,MapView view) throws Exception {
        double[][] cases={{0,1,0,0,0},{.9,.2,.3,0,90},{-.9,.2,.3,0,270},{.1,.1,1,90,90},{.7,.7,0,90,90},{.7,.7,0,0,0},{.2,.9,.3,270,0}};
        for(int i=0;i<cases.length;i++) if(Tilt.side(cases[i][0],cases[i][1],cases[i][2],(int)cases[i][3])!=(int)cases[i][4]) throw new Exception("side "+i);
        int x=view.cx,y=view.cy;
        int[] sides={90,270};
        for(int i=0;i<2;i++) {
            held(i==0?950:-950,100,200);
            turned(view,sides[i]);
            view.cx=x; view.cy=y;
            // The key that points up now moves the map up.
            view.keyPressed(view.getKeyCode(i==0?javax.microedition.lcdui.Canvas.RIGHT:javax.microedition.lcdui.Canvas.LEFT));
            if(view.cx!=x || view.cy>=y+1 || view.cy==y && y!=view.area.y-view.area.reach()*5/4) throw new Exception("turned up "+(view.cx-x)+" "+(view.cy-y));
            int before=view.cx;
            view.keyPressed(i==0?javax.microedition.lcdui.Canvas.KEY_NUM8:javax.microedition.lcdui.Canvas.KEY_NUM2);
            if(view.cx!=before+56) throw new Exception("turned right "+(view.cx-before));
            view.cx=view.area.x; view.cy=view.area.y;
            view.refresh();
            Thread.sleep(700);
            int w=view.getWidth(),h=view.getHeight();
            javax.microedition.lcdui.Image screen=javax.microedition.lcdui.Image.createImage(w,h);
            view.paint(screen.getGraphics());
            javax.microedition.lcdui.Image wide=(javax.microedition.lcdui.Image)field(view,"sideways",null);
            if(wide.getWidth()!=h || wide.getHeight()!=w) throw new Exception("wide "+wide.getWidth());
            int[] a=pixels(screen),b=pixels(wide);
            for(int v=0;v<w;v++) for(int u=0;u<h;u++)
                if(a[i==0?u*w+w-1-v:(h-1-u)*w+v]!=b[v*h+u]) throw new Exception("rotation "+sides[i]+" "+u+" "+v);
            java.awt.image.BufferedImage out=new java.awt.image.BufferedImage(h,w,1);
            out.setRGB(0,0,h,w,b,0,h);
            javax.imageio.ImageIO.write(out,"png",new java.io.File("build/landscape.png"));
        }
        // Flat on the table nothing changes. Upright it returns.
        held(20,30,1000);
        Thread.sleep(900);
        turned(view,270);
        held(0,1000,0);
        turned(view,0);
        // A sensor with the opposite sign is recognised while upright.
        held(0,-1000,0);
        Thread.sleep(900);
        held(-950,-100,0);
        turned(view,90);
        held(0,1000,0);
        turned(view,0);
        Thread.sleep(400);
        // By hand: landscape, portrait, automatic.
        String[] names={"Querformat","Hochformat","Automatisch"};
        for(int i=0;i<3;i++) {
            ui.commandAction((javax.microedition.lcdui.Command)field(ui,"more",null),view);
            javax.microedition.lcdui.List options=(javax.microedition.lcdui.List)await(display,javax.microedition.lcdui.List.class);
            int reads=javax.microedition.sensor.SensorManager.reads;
            pick(ui,options,"Einstellungen");
            options=(javax.microedition.lcdui.List)field(ui,"settings",null);
            for(int n=0;n<options.size();n++) if(options.getString(n).startsWith("Drehung")) options.setSelectedIndex(n,true);
            Thread.sleep(700);
            if(javax.microedition.sensor.SensorManager.reads>reads+1) throw new Exception("sensor read behind the menu");
            ui.commandAction(javax.microedition.lcdui.List.SELECT_COMMAND,options);
            if(await(display,MapView.class)!=view || !("Drehung: "+names[i]).equals(view.note)) throw new Exception("choice "+view.note);
            turned(view,i==0?90:0);
        }
        view.cx=x; view.cy=y;
        // Leaving the maps releases the sensor. Without permission only the choice by hand is left.
        if(!javax.microedition.sensor.SensorManager.open) throw new Exception("sensor closed early");
        java.lang.reflect.Method end=Maps.class.getDeclaredMethod("still",new Class[0]);
        end.setAccessible(true);
        end.invoke(ui,new Object[0]);
        for(int n=0;n<100 && javax.microedition.sensor.SensorManager.open;n++) Thread.sleep(20);
        if(javax.microedition.sensor.SensorManager.open) throw new Exception("sensor still open");
        javax.microedition.sensor.SensorManager.denied=true;
        field(ui,"tilt",Tilt.start(ui));
        for(int n=0;n<100 && !((Boolean)field(ui,"blind",null)).booleanValue();n++) Thread.sleep(20);
        if(!((Boolean)field(ui,"blind",null)).booleanValue()) throw new Exception("denied sensor");
        javax.microedition.sensor.SensorManager.denied=false;
    }

    /** List, cancelled and continued download, tiles, search, GPS, offline start, delete. */
    private void maps(DeviceLink link) throws Exception {
        if(Math.abs(MapView.ln(10)-Math.log(10))>1e-12 || Math.abs(MapView.ln(.01)-Math.log(.01))>1e-12) throw new Exception("ln");
        if(!MapStore.fold("Große Straße-Süd").equals("grosse strasse süd")) throw new Exception("fold");
        javax.microedition.lcdui.Display display=javax.microedition.lcdui.Display.getDisplay(this);
        javax.microedition.lcdui.Displayable home=new javax.microedition.lcdui.Form("Menü");
        Maps ui=new Maps(display,home,link);
        ui.begin();
        javax.microedition.lcdui.List list=maplist(display,"Testgebiet (neu, ");
        if(list.size()!=3 || !list.getString(2).startsWith("Online-Karte (lädt") || !list.getString(1).equals("Wartet · Wandern (wird erstellt)")) throw new Exception("map list");
        MapStore store=ui.store;
        MapStore.Area a=(MapStore.Area)store.areas.elementAt(0);
        // Stop after the first progress, then continue.
        final Downloads.Job stopping=new Downloads.Job(store,a,link);
        Thread stop=new Thread() { public void run() {
            try { while(((Integer)field(stopping,"percent",null)).intValue()<1) Thread.sleep(1); } catch(Exception ignored) {}
            stopping.cancelled=true;
        } };
        stop.start();
        store.download(a,link,stopping);
        int half=a.have.size();
        if(half==0 || a.version.length()!=0) throw new Exception("cancel "+half);
        // The server drops answers now and then, and the card refuses twice. Neither may end the download.
        MapStore.pauses=new int[]{0,0,0};
        System.setProperty("test.create","2");
        Downloads.Job transfer=new Downloads.Job(store,a,link);
        downloads.add(display,transfer);
        if(new Maps(display,home,link).store!=store) throw new Exception("parallel indexes");
        for(int n=0;n<1500 && downloads.pending()>0;n++) Thread.sleep(20);
        if(!transfer.finished || transfer.percent!=100) throw new Exception("queue map "+transfer.status);
        if(Integer.getInteger("test.create").intValue()!=0) throw new Exception("create");
        if(a.have.size()<=half || a.fresh() || !a.usable() || a.bytes!=a.serverBytes || a.max!=16) throw new Exception("download");
        // Deleting removes the folder. The next download, also after someone emptied the card, has to bring it back.
        int blocks=a.have.size();
        store.remove(a,ui);
        store.download(a,link,new Downloads.Job(store,a,link));
        if(a.have.size()!=blocks || !a.usable()) throw new Exception("after deleting");
        java.io.File folder=new java.io.File("build/card/"+a.url.substring(8).replace(":",""));
        java.io.File[] files=folder.listFiles();
        if(files.length!=blocks) throw new Exception("files "+files.length);
        for(int i=0;i<files.length;i++) files[i].delete();
        folder.delete();
        a.serverVersion="0";
        store.download(a,link,new Downloads.Job(store,a,link));
        if(folder.list().length!=blocks || a.have.size()!=blocks) throw new Exception("after emptying the card");
        MapStore.tile(a,a.max,a.x>>16-a.max+8,a.y>>16-a.max+8).getWidth();
        MapStore again=new MapStore();
        again.load();
        MapStore.Area b=again.find(a.id);
        if(!b.version.equals(a.version) || b.have.size()!=a.have.size() || b.x!=a.x) throw new Exception("stored map");
        // An offline start needs no pairing.
        // Offline tiles stay offline while the stop overlay uses the paired server.
        Maps linked=new Maps(display,home,link);
        linked.begin();
        javax.microedition.lcdui.List saved=(javax.microedition.lcdui.List)field(linked,"list",null);
        linked.commandAction((javax.microedition.lcdui.Command)field(linked,"open",null),saved);
        MapView overlay=(MapView)await(display,MapView.class);
        if(overlay.online()) throw new Exception("expected offline tiles");
        overlay.show("Test",a.x,a.y+700);
        overlay.enableStops();
        for(int i=0;i<200 && overlay.selected<0;i++) Thread.sleep(20);
        if(overlay.selected<0) throw new Exception("offline markers "+overlay.note);
        String originalToken=overlay.stopToken;
        for(int i=0;i<6;i++) overlay.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM6);
        for(int i=0;i<220 && originalToken.equals(overlay.stopToken);i++) Thread.sleep(20);
        if(originalToken.equals(overlay.stopToken) || overlay.selected<0) throw new Exception("automatic stops "+overlay.note);
        for(int i=0;i<6;i++) overlay.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM4);
        if(!originalToken.equals(overlay.stopToken) || overlay.selected<0) throw new Exception("cached window");
        if(!link.send("rides "+originalToken+" 0 0").startsWith("B\t")) throw new Exception("cached board");
        System.setProperty("microedition.location.version","1.0");
        overlay.locate();
        for(int i=0;i<250 && !overlay.fixed;i++) Thread.sleep(20);
        if(!overlay.fixed || !overlay.rough() || !overlay.follow || !Integer.valueOf(900).equals(field(overlay,"accuracy",null))) throw new Exception("map cell "+overlay.note);
        // An unknown cell keeps the last position.
        int before=overlay.gx;
        cell("ffee");
        Object track=field(overlay,"track",null);
        synchronized(track) { track.notifyAll(); }
        for(int i=0;i<250 && String.valueOf(overlay.note).indexOf("verzeichnet")<0;i++) Thread.sleep(20);
        if(String.valueOf(overlay.note).indexOf("verzeichnet")<0 || !overlay.fixed || overlay.gx!=before) throw new Exception("unknown cell "+overlay.note);
        cell("1a2b");
        overlay.untrack();
        if(overlay.fixed || overlay.tracking()) throw new Exception("cell still on");
        overlay.track(true);
        if(overlay.rough()) throw new Exception("still rough");
        for(int i=0;i<220 && originalToken.equals(overlay.stopToken);i++) Thread.sleep(20);
        if(!overlay.follow || originalToken.equals(overlay.stopToken) || overlay.selected<0) throw new Exception("GPS stops");
        overlay.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM9);
        Thread.sleep(380);
        if(overlay.selected!=1) throw new Exception("GPS reset selection");
        overlay.hideStops();
        linked.shutdown();
        Maps offline=new Maps(display,home,null);
        offline.begin();
        list=(javax.microedition.lcdui.List)field(offline,"list",null);
        for(int n=0;n<50 && display.getCurrent()!=list;n++) Thread.sleep(20);
        if(list.size()!=1 || list.getString(0).indexOf("MB")<0) throw new Exception("offline list");
        offline.commandAction((javax.microedition.lcdui.Command)field(offline,"open",null),list);
        MapView view=(MapView)await(display,MapView.class);
        int whole=view.zoom;
        for(int i=0;i<10;i++) view.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM3);
        if(view.zoom!=16 || whole>=16) throw new Exception("zoom");
        int x=view.cx;
        view.keyPressed(view.getKeyCode(javax.microedition.lcdui.Canvas.RIGHT));
        if(view.cx!=x+56) throw new Exception("pan");
        java.util.Hashtable tiles=(java.util.Hashtable)field(view,"tiles",null);
        for(int n=0;n<100 && tiles.size()<4;n++) Thread.sleep(20);
        int pictures=0;
        synchronized(view) {
            for(java.util.Enumeration e=tiles.elements();e.hasMoreElements();) if(e.nextElement() instanceof javax.microedition.lcdui.Image) pictures++;
        }
        if(pictures<4) throw new Exception("tiles "+pictures+" of "+tiles.size());
        for(int i=0;i<200;i++) view.keyPressed(view.getKeyCode(javax.microedition.lcdui.Canvas.UP));
        if(view.cy!=a.y-a.reach()*5/4) throw new Exception("edge");
        turning(display,offline,view);
        // GPS
        System.setProperty("microedition.location.version","1.0");
        view.locate();
        for(int n=0;n<150 && !(view.fixed && Math.abs(view.gy-a.y)<30);n++) Thread.sleep(20);
        if(!view.follow || view.cx!=view.gx || Math.abs(view.gx-a.x)>30 || Math.abs(view.gy-a.y)>30) throw new Exception("gps "+view.gx+" "+view.gy);
        view.keyPressed(view.getKeyCode(javax.microedition.lcdui.Canvas.LEFT));
        if(view.follow || !view.tracking()) throw new Exception("free look");
        // Search
        offline.commandAction((javax.microedition.lcdui.Command)field(offline,"more",null),view);
        javax.microedition.lcdui.List options=(javax.microedition.lcdui.List)await(display,javax.microedition.lcdui.List.class);
        shops(display,offline,view,options);
        pick(offline,(javax.microedition.lcdui.List)field(offline,"options",null),"Straße oder Ort suchen");
        javax.microedition.lcdui.TextBox input=(javax.microedition.lcdui.TextBox)await(display,javax.microedition.lcdui.TextBox.class);
        input.setString("grosse strasse 1");
        offline.commandAction((javax.microedition.lcdui.Command)field(offline,"find",null),input);
        list=maplist(display,"Große Straße 1 · ");
        offline.commandAction(javax.microedition.lcdui.List.SELECT_COMMAND,list);
        if(await(display,MapView.class)!=view || !"Große Straße 1".equals(view.pin) || view.cx!=view.px) throw new Exception("found");
        offline.commandAction((javax.microedition.lcdui.Command)field(offline,"back",null),view);
        for(int n=0;n<50 && javax.microedition.location.LocationProvider.active;n++) Thread.sleep(20);
        if(javax.microedition.location.LocationProvider.active) throw new Exception("gps still on");
        again.load();
        if(again.find(a.id).viewX!=view.px) throw new Exception("last view");
        list=(javax.microedition.lcdui.List)await(display,javax.microedition.lcdui.List.class);
        offline.commandAction((javax.microedition.lcdui.Command)field(offline,"drop",null),list);
        offline.commandAction((javax.microedition.lcdui.Command)field(offline,"yes",null),await(display,javax.microedition.lcdui.Form.class));
        maplist(display,"Zuerst W995");
        again.load();
        if(again.areas.size()!=0) throw new Exception("deleted");
        online(display,home,link);
    }

    /** Loaded tiles, or 0 while one is missing. */
    private static int pictures(MapView view) throws Exception {
        java.util.Hashtable tiles=(java.util.Hashtable)field(view,"tiles",null);
        int n=0;
        synchronized(view) {
            for(java.util.Enumeration e=tiles.elements();e.hasMoreElements();) if(e.nextElement() instanceof javax.microedition.lcdui.Image) n++;
            return n<tiles.size()?0:n;
        }
    }

    private static MapView live(javax.microedition.lcdui.Display display,Maps ui) throws Exception {
        javax.microedition.lcdui.List list=(javax.microedition.lcdui.List)field(ui,"list",null);
        list.setSelectedIndex(list.size()-1,true);
        ui.commandAction((javax.microedition.lcdui.Command)field(ui,"open",null),list);
        // A map closed just before may still be on the screen.
        for(int n=0;n<250 && (field(ui,"view",null)==null || display.getCurrent()!=field(ui,"view",null));n++) Thread.sleep(20);
        if(display.getCurrent()!=field(ui,"view",null)) throw new Exception("map does not open");
        return (MapView)display.getCurrent();
    }

    /** The map without download: tiles, cache, shops, search, use without network, clearing. */
    private void online(javax.microedition.lcdui.Display display,javax.microedition.lcdui.Displayable home,DeviceLink link) throws Exception {
        MapStore.waiting=5;
        Maps ui=new Maps(display,home,link);
        ui.begin();
        maplist(display,"Testgebiet (neu, ");
        MapView view=live(display,ui);
        if(view.zoom!=13 || !view.online()) throw new Exception("home");
        for(int n=0;n<300 && pictures(view)<2;n++) Thread.sleep(20);
        if(pictures(view)<2 || ui.store.cached==0) throw new Exception("online tiles "+pictures(view)+" "+view.note);
        if(Math.abs(((Integer)call(view,"micro")).intValue()-1422000)>4000) throw new Exception("scale "+call(view,"micro"));
        ui.commandAction((javax.microedition.lcdui.Command)field(ui,"more",null),view);
        javax.microedition.lcdui.List choices=(javax.microedition.lcdui.List)await(display,javax.microedition.lcdui.List.class);
        pick(ui,choices,"Einblenden");
        javax.microedition.lcdui.List layers=(javax.microedition.lcdui.List)field(ui,"layers",null);
        layers.setSelectedIndex(0,true);
        ui.commandAction((javax.microedition.lcdui.Command)field(ui,"apply",null),layers);
        if(await(display,MapView.class)!=view) throw new Exception("stop layer");
        for(int i=0;i<200 && view.selected<0;i++) Thread.sleep(20);
        if(view.selected!=0) throw new Exception("stop markers "+view.note);
        view.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM9);
        if(view.selected!=1) throw new Exception("next stop");
        view.middle();
        Departures panel=(Departures)await(display,Departures.class);
        if(panel.batches!=2 || !((String[])field(panel,"names",null))[0].equals("Bus 1")) throw new Exception("map rides");
        panel.keyPressed(panel.getKeyCode(javax.microedition.lcdui.Canvas.RIGHT));
        Thread.sleep(100);
        panel=(Departures)await(display,Departures.class);
        if(panel.batch!=1) throw new Exception("later departures");
        javax.microedition.lcdui.Command fav=(javax.microedition.lcdui.Command)field(ui,"favorite",null);
        java.lang.reflect.Field listener=javax.microedition.lcdui.Displayable.class.getDeclaredField("listener");
        listener.setAccessible(true);
        panel.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM5);
        choices=(javax.microedition.lcdui.List)await(display,javax.microedition.lcdui.List.class);
        if(choices.size()!=3 || !choices.getString(0).equals("Alle") || !choices.getString(2).startsWith("Süd")) throw new Exception("target menu");
        {
            ui.commandAction(Departures.homeward,panel);
            HomeRoute route=(HomeRoute)await(display,HomeRoute.class);
            for(int n=0;n<200 && route.busy;n++) Thread.sleep(20);
            if(route.problem!=null || route.trips.length!=3 || route.trips[0].length!=3) throw new Exception("home "+route.problem);
            route.keyPressed(route.getKeyCode(javax.microedition.lcdui.Canvas.DOWN));
            route.keyPressed(route.getKeyCode(javax.microedition.lcdui.Canvas.FIRE));
            if(!route.open || !route.trips[route.selected][1][1].equals("10")) throw new Exception("home details");
            javax.microedition.lcdui.Command leave=(javax.microedition.lcdui.Command)field(route,"back",null);
            route.commandAction(leave,route);
            if(route.open || display.getCurrent()!=route) throw new Exception("home overview");
            route.commandAction(leave,route);
            for(int n=0;n<100 && display.getCurrent()!=panel;n++) Thread.sleep(20);
            if(display.getCurrent()!=panel) throw new Exception("home back");
        }
        choices.setSelectedIndex(2,true);
        ((DirectionPicker)listener.get(choices)).commandAction(javax.microedition.lcdui.List.SELECT_COMMAND,choices);
        for(int n=0;n<100 && display.getCurrent()==panel;n++) Thread.sleep(20);
        panel=(Departures)await(display,Departures.class);
        if(!"Süd".equals(panel.target()) || panel.batches!=1 || ((String[][][])field(panel,"rows",null))[0].length!=3)
            throw new Exception("target filtering");
        panel.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM5);
        choices=(javax.microedition.lcdui.List)await(display,javax.microedition.lcdui.List.class);
        if(choices.getSelectedIndex()!=2) throw new Exception("target selection");
        choices.setSelectedIndex(0,true);
        ((DirectionPicker)listener.get(choices)).commandAction(javax.microedition.lcdui.List.SELECT_COMMAND,choices);
        for(int n=0;n<100 && display.getCurrent()==panel;n++) Thread.sleep(20);
        panel=(Departures)await(display,Departures.class);
        if(panel.target()!=null || panel.batches!=2) throw new Exception("all targets");
        ui.commandAction(fav,panel);
        choices=(javax.microedition.lcdui.List)await(display,javax.microedition.lcdui.List.class);
        if(choices.size()!=12 || choices.isSelected(10)) throw new Exception("directions");
        choices.setSelectedIndex(10,true);
        StopFavorite editor=(StopFavorite)listener.get(choices);
        editor.commandAction((javax.microedition.lcdui.Command)field(editor,"save",null),choices);
        await(display,Departures.class);
        ui.commandAction(fav,panel);
        choices=(javax.microedition.lcdui.List)await(display,javax.microedition.lcdui.List.class);
        if(!choices.isSelected(10) || choices.isSelected(0)) throw new Exception("saved direction");
        editor=(StopFavorite)listener.get(choices);
        editor.commandAction((javax.microedition.lcdui.Command)field(editor,"remove",null),choices);
        javax.microedition.lcdui.Displayable ask=await(display,javax.microedition.lcdui.Form.class);
        if(!"Favorit entfernen".equals(ask.getTitle())) throw new Exception("confirmation");
        editor.commandAction((javax.microedition.lcdui.Command)field(editor,"confirm",null),ask);
        await(display,Departures.class);
        ui.commandAction((javax.microedition.lcdui.Command)field(ui,"back",null),panel);
        if(await(display,MapView.class)!=view || view.selected!=1) throw new Exception("back to map");
        // Shops from the server next to the stops. Stops come first and keep their number.
        int stops=((String[])field(view,"stops",null)).length;
        String chosen=((String[])field(view,"stops",null))[1];
        view.showShops("S",false);
        for(int n=0;n<250 && (view.shops().size()==0 || field(view,"loading",null)!=null);n++) Thread.sleep(20);
        String[] both=(String[])field(view,"stops",null);
        if(view.shops().size()!=3 || both.length!=stops+3 || !both[1].equals(chosen) || view.selected!=1 || view.shop()!=null) throw new Exception("online shops "+view.shops().size()+" "+view.note);
        view.hideStops();
        if(!view.layers() || view.hasStops() || ((String[])field(view,"stops",null)).length!=3) throw new Exception("shops alone");
        view.enableStops();
        for(int n=0;n<200 && ((String[])field(view,"stops",null)).length!=stops+3;n++) Thread.sleep(20);
        // The other type: new view, own pictures, own memory.
        if(ui.store.kept(true,13,view.cx>>11,view.cy>>11,false)!=null) throw new Exception("mixed types");
        ui.commandAction((javax.microedition.lcdui.Command)field(ui,"more",null),view);
        javax.microedition.lcdui.List choice=(javax.microedition.lcdui.List)await(display,javax.microedition.lcdui.List.class);
        pick(ui,choice,"Einstellungen");
        pick(ui,(javax.microedition.lcdui.List)field(ui,"settings",null),"Kartentyp: Standard");
        MapView walk=(MapView)field(ui,"view",null);
        if(walk==view || !ui.store.live.hike || walk.cx!=view.cx) throw new Exception("type");
        if(!walk.hasStops() || !walk.kinds.equals("S")) throw new Exception("layers lost");
        // Both layers have to arrive before the map is closed again.
        for(int n=0;n<250 && ((String[])field(walk,"stops",null)).length!=stops+3;n++) Thread.sleep(20);
        if(((String[])field(walk,"stops",null)).length!=stops+3) throw new Exception("layers not reloaded "+walk.note);
        for(int n=0;n<300 && pictures(walk)<2;n++) Thread.sleep(20);
        for(int n=0;n<50 && ui.store.kept(true,13,walk.cx>>11,walk.cy>>11,false)==null;n++) Thread.sleep(20);
        // Every visible tile has to be on the card before the map closes, also those that have not been started yet.
        int wide=((Integer)field(walk,"wide",null)).intValue()/2, high=((Integer)field(walk,"high",null)).intValue()/2;
        for(int n=0;n<250;n++) {
            boolean stored=true;
            for(int y=(walk.cy>>3)-high>>8;y<=(walk.cy>>3)+high>>8;y++) for(int x=(walk.cx>>3)-wide>>8;x<=(walk.cx>>3)+wide>>8;x++)
                if(ui.store.kept(true,13,x,y,false)==null) stored=false;
            if(stored) break;
            if(n==249) throw new Exception("not all tiles stored");
            Thread.sleep(20);
        }
        if(pictures(walk)<2 || ui.store.kept(true,13,walk.cx>>11,walk.cy>>11,false)==null) throw new Exception("hiking tiles "+walk.note);
        MapStore reread=new MapStore();
        reread.load();
        if(!reread.live.hike) throw new Exception("type not stored");
        view=walk;
        java.util.Vector towns=MapStore.remoteSearch(link,"Lüneburg");
        if(towns.size()==0 || !((String[])towns.elementAt(0))[0].startsWith("Lüneburg")) throw new Exception("towns");
        ui.commandAction((javax.microedition.lcdui.Command)field(ui,"back",null),view);
        // The kept tiles still show without any connection.
        Maps offline=new Maps(display,home,null);
        offline.begin();
        MapView again=live(display,offline);
        for(int n=0;n<150 && pictures(again)<2;n++) Thread.sleep(20);
        if(again.online() || pictures(again)<2 || again.cx!=view.cx) throw new Exception("kept tiles "+pictures(again));
        call(again,"wake");
        if(again.cx!=view.cx || again.cy!=view.cy) throw new Exception("moved to "+again.cx);
        offline.commandAction((javax.microedition.lcdui.Command)field(offline,"back",null),again);
        offline.store.clear(offline);
        if(offline.store.cached!=0 || offline.store.kept(false,13,again.cx>>11,again.cy>>11,false)!=null) throw new Exception("clear");
        // A failing server is not asked all the time.
        ui=new Maps(display,home,new DeviceLink("http://127.0.0.1:1","0000100002000030000400005000060000700008"));
        ui.store.load();
        closer(display,link,ui);
        MapView lost=new MapView(ui,ui.store.live);
        lost.begin();
        for(int n=0;n<150 && lost.note==null;n++) Thread.sleep(20);
        if(!"Keine Verbindung zum Server. Neuer Versuch in 5 s".equals(lost.note)) throw new Exception("no network "+lost.note);
        lost.close();
    }

    /** Closer than the offline map: question, then rough pictures at once and the real ones from the server. */
    private void closer(javax.microedition.lcdui.Display display,DeviceLink link,Maps lost) throws Exception {
        for(int n=0;n<2;n++) {
            Maps ui=n==0?lost:new Maps(display,null,link);
            ui.store.load();
            ui.store.online=false;
            MapStore.Area a=new MapStore.Area();
            a.id="x"; a.name="Klein"; a.version="v"; a.max=15; a.radius=5; a.micro=1420000;
            a.x=ui.store.live.viewX; a.y=ui.store.live.viewY; a.viewX=a.x; a.viewY=a.y; a.viewZoom=15;
            // The picture one step further out is known already.
            for(int y=(a.y>>9)-1;y<=(a.y>>9)+1;y++) for(int x=(a.x>>9)-1;x<=(a.x>>9)+1;x++) ui.store.keep(false,15,x,y,PNG,0,PNG.length);
            java.lang.reflect.Method map=Maps.class.getDeclaredMethod("map",new Class[]{MapStore.Area.class});
            map.setAccessible(true);
            map.invoke(ui,new Object[]{a});
            MapView view=(MapView)field(ui,"view",null);
            for(int i=0;i<100 && display.getCurrent()!=view;i++) Thread.sleep(20);
            view.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM3);
            javax.microedition.lcdui.Displayable ask=await(display,javax.microedition.lcdui.Form.class);
            if(view.zoom!=15 || ui.store.online) throw new Exception("asked too late");
            ui.commandAction((javax.microedition.lcdui.Command)field(ui,"connect",null),ask);
            if(await(display,MapView.class)!=view || view.zoom!=16) throw new Exception("closer "+view.zoom);
            java.util.Hashtable tiles=(java.util.Hashtable)field(view,"tiles",null);
            if(n==0) {
                int rough=0;
                for(int i=0;i<100 && rough<2;i++) {
                    Thread.sleep(20);
                    rough=0;
                    synchronized(view) { for(java.util.Enumeration e=tiles.elements();e.hasMoreElements();) if(e.nextElement().getClass().getName().endsWith("Rough")) rough++; }
                }
                if(rough<2) throw new Exception("rough "+rough);
            } else {
                view.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM3);
                if(view.zoom!=17) throw new Exception("closest");
                int x=view.cx;
                view.keyPressed(view.getKeyCode(javax.microedition.lcdui.Canvas.RIGHT));
                if(view.cx!=x+28) throw new Exception("pan 17");
                for(int i=0;i<300;i++) {
                    int real=0,z17=0;
                    synchronized(view) { for(java.util.Enumeration e=tiles.keys();e.hasMoreElements();) { Long k=(Long)e.nextElement(); if(k.longValue()>>40==17) { z17++; if(tiles.get(k) instanceof javax.microedition.lcdui.Image) real++; } } }
                    if(real>=2 && real==z17) break;
                    if(i==299) throw new Exception("tiles 17: "+real+" of "+z17+" "+view.note);
                    Thread.sleep(20);
                }
            }
            view.close();
            Thread.sleep(400);
            ui.store.clear(ui);
        }
    }

    private static final byte[] PNG=png();

    private static byte[] png() {
        try {
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(256,256,1),"png",out);
            return out.toByteArray();
        } catch(java.io.IOException ex) { throw new RuntimeException(ex); }
    }

    private static Object call(Object o,String name) throws Exception {
        java.lang.reflect.Method m=o.getClass().getDeclaredMethod(name,new Class[0]);
        m.setAccessible(true);
        return m.invoke(o,new Object[0]);
    }

    private static void shows(Gallery g,String text) throws Exception {
        for(int i=0;i<250;i++) {
            if(g.shown.indexOf(text)>=0) return;
            if(g.problem!=null) throw new Exception(g.problem);
            Thread.sleep(20);
        }
        throw new Exception("gallery "+text+" but "+g.shown);
    }

    /** Until the background check is over and its result is on the screen. */
    private static void quiet(Gallery g) throws Exception {
        for(int i=0;i<300;i++) {
            synchronized(g) { if(!((Boolean)field(g,"refreshing",null)).booleanValue() && field(g,"pending",null)==null && g.total>=0) return; }
            Thread.sleep(20);
        }
        throw new Exception("check does not end");
    }

    private static Camera search() throws Exception {
        Camera c=new Camera(new Camera.Owner() {
            public boolean stopped() { return false; }
            public void progress(String text,int percent) {}
        });
        c.find(true);
        return c;
    }

    private void gallery(javax.microedition.lcdui.Display display,javax.microedition.lcdui.Displayable home,DeviceLink link) throws Exception {
        String[] add={"NEW.JPG","C3.JPG"};
        for(int i=0;i<2;i++) java.nio.file.Files.copy(java.nio.file.Paths.get("build/gallery/"+add[i]),java.nio.file.Paths.get("build/card/e/DCIM/100MSDCF/"+add[i]),java.nio.file.StandardCopyOption.COPY_ATTRIBUTES);
        Gallery g=new Gallery(display,home,link);
        g.begin();
        shows(g,"page ");
        // Four only on the phone, eleven at Google. C3 is in both places and appears once.
        if(g.total!=15 || g.alone!=null) throw new Exception("photos "+g.total+" "+g.alone);
        for(int i=0;i<15;i++) if((g.cloud[i]<0)!=(i<4) || (g.local[i]>=0)!=(i<4 || i==7)) throw new Exception("row "+i+" "+g.cloud[i]+" "+g.local[i]);
        g.draw(javax.microedition.lcdui.Image.createImage(240,266).getGraphics(),240,266);
        int right=g.getKeyCode(javax.microedition.lcdui.Canvas.RIGHT), down=g.getKeyCode(javax.microedition.lcdui.Canvas.DOWN);
        // The new photo comes from the memory card.
        g.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM5);
        shows(g,"photo ");
        String size=" "+Math.max(100,Math.min(480,g.getWidth()))+" "+Math.max(100,Math.min(480,g.getHeight()));
        shows(g,size+" 0 1 0 0");
        int[] shape=((int[][])field(g,"sizes",null))[0];
        if(shape[0]!=1200 || shape[1]!=1600) throw new Exception("upright");
        Thread.sleep(300);
        g.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM5);
        shows(g,size+" 0 2 ");
        g.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM0);
        shows(g,size+" 1 1 0 0");
        g.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM0);
        // A broken file says so and does not block the next photo.
        g.keyPressed(right);
        for(int i=0;i<200 && g.problem==null;i++) Thread.sleep(20);
        if(!"Foto nicht lesbar.".equals(g.problem)) throw new Exception("broken "+g.problem);
        javax.microedition.lcdui.Command leave=(javax.microedition.lcdui.Command)field(g,"back",null);
        g.commandAction(leave,g);
        shows(g," 0 ");
        for(int i=0;i<4;i++) g.keyPressed(down);
        shows(g," 9 ");
        g.keyPressed(right); g.keyPressed(right);
        if(g.index!=14) throw new Exception("end "+g.index);
        g.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM5);
        shows(g," 10"+size+" 0 1 0 0");
        g.keyPressed(g.getKeyCode(javax.microedition.lcdui.Canvas.LEFT));
        shows(g," 9"+size+" 0 1 0 0");
        Thread.sleep(300);
        g.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM5);
        shows(g,size+" 0 2 ");
        String before=g.shown;
        g.keyPressed(right);
        for(int i=0;i<100 && g.shown.equals(before);i++) Thread.sleep(20);
        if(g.shown.equals(before) || g.index!=13) throw new Exception("pan");
        g.keyPressed(javax.microedition.lcdui.Canvas.KEY_NUM0);
        shows(g,size+" 1 1 0 0");
        // The server has forgotten the list.
        field(g,"token","00000000");
        g.keyPressed(right);
        shows(g," 10"+size+" 1 1 0 0");
        if("00000000".equals(field(g,"token",null))) throw new Exception("renewed list");
        g.draw(javax.microedition.lcdui.Image.createImage(240,320).getGraphics(),240,320);
        g.commandAction(leave,g);
        if(g.full) throw new Exception("back to grid");
        shows(g," 9 ");
        // Left key: options with uploading first. Afterwards the list is read again.
        g.commandAction((javax.microedition.lcdui.Command)field(g,"options",null),g);
        javax.microedition.lcdui.List list=(javax.microedition.lcdui.List)await(display,javax.microedition.lcdui.List.class);
        if(!list.getString(0).startsWith("Neue hochladen") || !list.getString(1).equals("Speicher freigeben") || list.size()!=3) throw new Exception("options");
        new java.io.File("build/card/e/DCIM/100MSDCF/NEW.JPG").delete();
        java.lang.reflect.Field heard=javax.microedition.lcdui.Displayable.class.getDeclaredField("listener");
        heard.setAccessible(true);
        ((javax.microedition.lcdui.CommandListener)heard.get(list)).commandAction(javax.microedition.lcdui.List.SELECT_COMMAND,list);
        javax.microedition.lcdui.Form form=(javax.microedition.lcdui.Form)await(display,javax.microedition.lcdui.Form.class);
        PhotoSync sync=(PhotoSync)heard.get(form);
        sync.commandAction((javax.microedition.lcdui.Command)field(sync,"back",null),form);
        await(display,Gallery.class);
        for(int i=0;i<250 && g.total!=14;i++) Thread.sleep(20);
        if(g.total!=14) throw new Exception("after uploading "+g.total);
        shows(g,"page ");
        g.commandAction(leave,g);
        for(int i=0;i<100 && display.getCurrent()!=home;i++) Thread.sleep(20);
        if(display.getCurrent()!=home) throw new Exception("gallery home");
        DeviceLink dead=new DeviceLink("http://127.0.0.1:1","0000100002000030000400005000060000700008");
        // Free memory: only what Google has. Everything else stays, and keeping changes nothing.
        // Known photos are not opened again, not even when a new one has arrived.
        java.io.File late=new java.io.File("build/card/e/DCIM/100MSDCF/LATE.JPG");
        System.setProperty("test.opened","0");
        search();
        if(Integer.getInteger("test.opened").intValue()!=0) throw new Exception("opened again "+System.getProperty("test.opened"));
        java.nio.file.Files.write(late.toPath(),new byte[]{-1,-40,3});
        if(search().lines.size()!=5 || Integer.getInteger("test.opened").intValue()!=1) throw new Exception("one new "+System.getProperty("test.opened"));
        // A changed file is noticed before it is sent.
        Camera changed=search();
        java.nio.file.Files.write(late.toPath(),new byte[]{-1,-40,3,4,5,6});
        int row=changed.urls.indexOf("file:///e:/DCIM/100MSDCF/LATE.JPG");
        if(((String)changed.lines.elementAt(row)).indexOf("\t3\t")<0 || changed.current(row).indexOf("\t6\t")<0) throw new Exception("changed");
        late.delete();
        // Interrupted searches keep their results.
        javax.microedition.rms.RecordStore.deleteRecordStore("rh-camera");
        final int[] rounds={0};
        Camera cut=new Camera(new Camera.Owner() {
            public boolean stopped() { return rounds[0]++>2; }
            public void progress(String text,int percent) {}
        });
        cut.find(true);
        int part=cut.lines.size();
        System.setProperty("test.opened","0");
        if(part<1 || part>3 || search().lines.size()!=4 || Integer.getInteger("test.opened").intValue()!=4-part) throw new Exception("interrupted "+part+" "+System.getProperty("test.opened"));
        PhotoSync free=new PhotoSync(display,home,home,link);
        for(int round=0;round<2;round++) {
            free.release();
            String asks=wait("Das macht 1,");
            if(asks.indexOf("2 weitere Fotos bleiben")<0 || asks.indexOf("2 Fotos liegen nachweislich bei Google. Jetzt endgültig vom Handy löschen?")<0) throw new Exception("free "+asks);
            if(!new java.io.File("build/card/e/DCIM/100MSDCF/C3.JPG").isFile()) throw new Exception("deleted without asking");
            free.commandAction((javax.microedition.lcdui.Command)field(free,round==0?"retain":"erase",null),display.getCurrent());
            if(round==0) Thread.sleep(200);
        }
        wait("2 Fotos vom Handy gelöscht");
        if(new java.io.File("build/card/e/DCIM/100MSDCF/C3.JPG").exists() || !new java.io.File("build/card/e/DCIM/100MSDCF/ö 2.jpg").isFile()
            || new java.io.File("build/card/c/pictures/camera_semc/OLD.JPG").exists()) throw new Exception("freed wrong photos");
        free.release();
        wait("Nichts zu löschen. Keines der 2 Fotos");
        free.commandAction((javax.microedition.lcdui.Command)field(free,"back",null),display.getCurrent());
        // Without the server the photos on the phone stay visible. Without permission those at Google.
        // The stored overview opens at once and leaves the server alone as long as nothing has changed.
        g=new Gallery(display,home,link);
        g.begin();
        shows(g,"page ");
        quiet(g);
        int all=g.total;
        g.commandAction(leave=(javax.microedition.lcdui.Command)field(g,"back",null),g);
        g=new Gallery(display,home,dead);
        g.begin();
        for(int i=0;i<250 && g.total<0;i++) Thread.sleep(20);
        quiet(g);
        if(g.total!=all || g.alone!=null || !"".equals(field(g,"place",null))) throw new Exception("stored "+g.total+" "+field(g,"place",null));
        // A new photo comes to the top even if the server does not answer. Vanished ones go.
        java.nio.file.Files.write(late.toPath(),new byte[]{-1,-40,3});
        late.setLastModified(System.currentTimeMillis()+5000);
        new java.io.File("build/card/e/DCIM/101MSDCF/NEU.JPG").renameTo(new java.io.File("build/card/away"));
        java.lang.reflect.Method check=Gallery.class.getDeclaredMethod("refresh",new Class[]{boolean.class});
        check.setAccessible(true);
        check.invoke(g,new Object[]{Boolean.FALSE});
        for(int i=0;i<250 && String.valueOf(field(g,"place",null)).length()==0;i++) Thread.sleep(20);
        quiet(g);
        if(g.total!=all || g.cloud[0]>=0 || !((String)((Camera)field(g,"camera",null)).urls.elementAt(g.local[0])).endsWith("LATE.JPG")
            || !String.valueOf(field(g,"place",null)).startsWith("Nicht aktualisiert")) throw new Exception("patched "+g.total+" "+field(g,"place",null));
        // The server fails before the new state has reached the screen: the hint must survive.
        java.lang.reflect.Method offer=null, trouble=Gallery.class.getDeclaredMethod("trouble",new Class[]{String.class});
        java.lang.reflect.Method[] all2=Gallery.class.getDeclaredMethods();
        for(int i=0;i<all2.length;i++) if(all2[i].getName().equals("offer")) offer=all2[i];
        offer.setAccessible(true); trouble.setAccessible(true);
        synchronized(g) {
            offer.invoke(g,new Object[]{field(g,"latest",null),field(g,"epoch",null)});
            trouble.invoke(g,new Object[]{"Probe"});
        }
        for(int i=0;i<250 && field(g,"pending",null)!=null;i++) Thread.sleep(20);
        if(!"Nicht aktualisiert: Probe".equals(field(g,"place",null))) throw new Exception("hint lost "+field(g,"place",null));
        g.commandAction(leave=(javax.microedition.lcdui.Command)field(g,"back",null),g);
        late.delete();
        new java.io.File("build/card/away").renameTo(new java.io.File("build/card/e/DCIM/101MSDCF/NEU.JPG"));
        // Uploading marks the stored overview as old.
        java.lang.reflect.Method old=Gallery.class.getDeclaredMethod("old",new Class[0]);
        old.setAccessible(true);
        if(((Boolean)old.invoke(null,new Object[0])).booleanValue()) throw new Exception("old too early");
        Gallery.outdated();
        if(!((Boolean)old.invoke(null,new Object[0])).booleanValue()) throw new Exception("not outdated");
        g=new Gallery(display,home,link);
        g.begin();
        for(int i=0;i<250 && ((Boolean)old.invoke(null,new Object[0])).booleanValue();i++) Thread.sleep(20);
        quiet(g);
        if(((Boolean)old.invoke(null,new Object[0])).booleanValue() || g.total!=all) throw new Exception("not refreshed");
        g.commandAction(leave=(javax.microedition.lcdui.Command)field(g,"back",null),g);
        Gallery.forget();
        g=new Gallery(display,home,dead);
        g.begin();
        shows(g,"page ");
        if(g.total!=2 || g.alone==null) throw new Exception("alone "+g.total);
        g.commandAction(leave=(javax.microedition.lcdui.Command)field(g,"back",null),g);
        Gallery.forget();
        System.setProperty("test.denied","1");
        g=new Gallery(display,home,link);
        g.begin();
        shows(g,"page ");
        System.clearProperty("test.denied");
        if(g.total!=11 || String.valueOf(field(g,"place",null)).indexOf("nicht erlaubt")<0) throw new Exception("denied "+g.total);
        g.commandAction((javax.microedition.lcdui.Command)field(g,"back",null),g);
    }

    private void photos(DeviceLink link) throws Exception {
        String[] good={"192.168.178.1","10.0.0.138","172.31.0.1"}, bad={"8.8.8.8","172.32.0.1","192.168.1","192.168.1.256","fritz.box",""};
        for(int i=0;i<good.length;i++) if(!PhotoSync.local(good[i])) throw new Exception(good[i]);
        for(int i=0;i<bad.length;i++) if(PhotoSync.local(bad[i])) throw new Exception(bad[i]);
        javax.microedition.lcdui.Display display=javax.microedition.lcdui.Display.getDisplay(this);
        javax.microedition.lcdui.Displayable home=new javax.microedition.lcdui.Form("Menü");
        System.setProperty("microedition.io.file.FileConnection.version","1.0");
        System.setProperty("fileconn.dir.photos","file:///c:/pictures/");
        PhotoSync p=new PhotoSync(display,home,home,link);
        javax.microedition.lcdui.Command start=(javax.microedition.lcdui.Command)field(p,"start",null);
        field(p,"askOwn",Boolean.FALSE);
        field(p,"gateway","127.0.0.1:18772");
        p.begin();
        if(wait("Kein WLAN erkannt").indexOf("127.0.0.1:18772: ConnectException")<0) throw new Exception("details");
        // A private address of the phone itself decides without a router. Here it is whatever this machine has.
        field(p,"askOwn",Boolean.TRUE);
        java.lang.reflect.Method own=PhotoSync.class.getDeclaredMethod("own",new Class[]{boolean.class});
        own.setAccessible(true);
        Object address=own.invoke(p,new Object[]{Boolean.TRUE});
        System.out.println("OWN "+address+" "+field(p,"details",null));
        field(p,"askOwn",Boolean.FALSE);
        if(String.valueOf(field(p,"details",null)).indexOf("Eigene Adresse: "+java.net.InetAddress.getLocalHost().getHostAddress())<0) throw new Exception("own address");
        field(p,"gateway","127.0.0.1:18771");
        System.setProperty("test.denied","1");
        p.begin();
        wait("Zugriff auf die Fotos wurde nicht");
        System.clearProperty("test.denied");
        p.begin();
        wait("3 neue Fotos von 4, zusammen 0,2 MB");
        p.commandAction(start,display.getCurrent());
        // Google confirms two of the three, the third one must survive.
        String asks=wait("Fertig. 2 Fotos hochgeladen. 1 übersprungen");
        if(asks.indexOf("2 Fotos liegen nachweislich bei Google. Jetzt endgültig vom Handy löschen?")<0) throw new Exception("offer "+asks);
        java.io.File[] card=new java.io.File[4];
        String[] names={"e/DCIM/100MSDCF/DSC00001.JPG","e/DCIM/101MSDCF/COPY.JPG","e/DCIM/100MSDCF/ö 2.jpg","c/pictures/camera_semc/OLD.JPG"};
        for(int i=0;i<4;i++) { card[i]=new java.io.File("build/card/"+names[i]); if(!card[i].isFile()) throw new Exception("deleted without asking "+i); }
        p.commandAction((javax.microedition.lcdui.Command)field(p,"erase",null),display.getCurrent());
        wait("2 Fotos vom Handy gelöscht");
        for(int i=0;i<4;i++) if(card[i].isFile()!=(i>1)) throw new Exception("deleted "+i);
        p.begin();
        wait("1 neues Foto von 2");  // The one Google does not confirm.
        // The network disappears between check and upload.
        new java.io.File("build/card/e/DCIM/101MSDCF/NEU.JPG").delete();
        java.nio.file.Files.write(java.nio.file.Paths.get("build/card/e/DCIM/101MSDCF/NEU.JPG"),new byte[]{-1,-40,3,4,5});
        p.begin();
        wait("2 neue Fotos von 3");
        field(p,"wifi","127.0.0.1:18772");
        p.commandAction(start,display.getCurrent());
        wait("WLAN verloren");
        p.commandAction((javax.microedition.lcdui.Command)field(p,"back",null),display.getCurrent());
        Thread.sleep(80);
        if(display.getCurrent()!=home) throw new Exception("photos home");
        gallery(display,home,link);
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
            java.lang.reflect.Field baseField=RetroHub.class.getDeclaredField("base");
            java.lang.reflect.Field menuField=RetroHub.class.getDeclaredField("menu");
            baseField.setAccessible(true);
            menuField.setAccessible(true);
            baseField.set(this,host);
            javax.microedition.lcdui.List menu=(javax.microedition.lcdui.List)menuField.get(this);
            java.lang.reflect.Method fetch=RetroHub.class.getDeclaredMethod("fetchMenu",DeviceLink.class,String.class,int.class,boolean.class);
            fetch.setAccessible(true);
            fetch.invoke(this,link,host,0,false);
            for(int i=0;i<30 && menu.size()!=3;i++) Thread.sleep(50);
            Thread.sleep(80);
            if(menu.size()!=3 || !"Podcasts".equals(menu.getString(0))) throw new Exception("encrypted menu");
            java.lang.reflect.Method restore=RetroHub.class.getDeclaredMethod("restoreMenu");
            restore.setAccessible(true);
            baseField.set(this,host+"/test");
            restore.invoke(this);
            if(menu.size()!=9) throw new Exception("menu host");
            baseField.set(this,host);
            restore.invoke(this);
            if(menu.size()!=3 || !"Kalender".equals(menu.getString(2))) throw new Exception("offline menu");
            byte[] sky=loadWeather(host,link);
            String[] places=places(new String(sky,"UTF-8"));
            if(places.length!=3 || !places[0].startsWith("Köln\n") || !places[1].equals("Bonn\n") || !places[2].startsWith("Wien\n")) throw new Exception("weather");
            WeatherCanvas view=new WeatherCanvas(places,"Stand",7);
            int right=view.getKeyCode(javax.microedition.lcdui.Canvas.RIGHT), left=view.getKeyCode(javax.microedition.lcdui.Canvas.LEFT);
            int[] keys={right,right,right,left}, pages={1,2,0,2};
            javax.microedition.lcdui.Graphics paper=javax.microedition.lcdui.Image.createImage(240,260).getGraphics();
            for(int i=0;i<4;i++) {
                view.keyPressed(keys[i]);
                view.keyPressed(view.getKeyCode(javax.microedition.lcdui.Canvas.DOWN));
                view.draw(paper,240,260);
                if(view.page()!=pages[i]) throw new Exception("place "+i);
            }
            // A forecast saved by an older app has no mark.
            if(places(places[0]).length!=1) throw new Exception("old forecast");
            String[] broken={"W2 Köln\n","W1 a\nb\n","W0 \n","W0 Bonn"};
            for(int i=0;i<broken.length;i++) {
                boolean refused=false;
                try { places(broken[i]); } catch(java.io.IOException expected) { refused=true; }
                if(!refused) throw new Exception("broken "+i);
            }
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
            contacts(link,host);
            chat(link,host);
            photos(link);
            podcasts(link);
            maps(link);
            if(!link.send("close").equals("OK")) throw new Exception("close");
            System.out.println("SYNC_OK");
        } catch(Throwable ex) { ex.printStackTrace(); }
        notifyDestroyed();
    }
}
