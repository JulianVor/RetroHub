import javax.microedition.lcdui.*;

public class MenuSmoke extends RetroHub implements Runnable {
    private Object field(Object obj,Class cls,String key) throws Exception {
        java.lang.reflect.Field f=cls.getDeclaredField(key);
        f.setAccessible(true);
        return f.get(obj);
    }
    private void check(List list,String[] names) {
        if(list.size()!=names.length) throw new AssertionError();
        for(int i=0;i<names.length;i++)
            if(!names[i].equals(list.getString(i))) throw new AssertionError(names[i]);
    }
    public void startApp() {
        super.startApp();
        new Thread(this).start();
    }
    public void run() {
        try {
            Thread.sleep(150);
            Display display=Display.getDisplay(this);
            List menu=(List)field(this,RetroHub.class,"menu");
            List options=(List)field(this,RetroHub.class,"options");
            Command back=(Command)field(this,RetroHub.class,"back");
            check(menu,new String[]{"Wetter","Kalender","Aufgaben","Abfahrten","Kontakte","ChatGPT","Fotos","Podcasts","Karten"});
            check(options,new String[]{"W995 koppeln","Verbindung testen","Server einstellen","Geräteinfo","Statistik","Startabruf: Ein","Hauptmenü","Menüvorschau","App-Menü laden","Download-Center"});
            Command open=(Command)field(this,RetroHub.class,"openOptions");
            if(open.getCommandType()!=Command.SCREEN || !"Optionen".equals(open.getLabel()))
                throw new AssertionError("options command");
            Command middle=(Command)field(this,RetroHub.class,"openApp"),left=(Command)field(this,RetroHub.class,"homeOptions");
            if(middle.getCommandType()!=Command.SCREEN || !"Öffnen".equals(middle.getLabel())
                    || left.getCommandType()!=Command.OK || !"Optionen".equals(left.getLabel()))
                throw new AssertionError("home keys");
            HomeScreen screen=(HomeScreen)field(this,RetroHub.class,"home");
            List layouts=(List)field(this,RetroHub.class,"layouts");
            if(display.getCurrent()!=screen || screen.style!=0) throw new AssertionError("grid default");
            commandAction(left,screen);
            options.setSelectedIndex(9,true);
            commandAction(List.SELECT_COMMAND,options);
            Thread.sleep(100);
            Displayable center=display.getCurrent();
            if(!(center instanceof Canvas) || center==screen) throw new AssertionError("download center");
            ((CommandListener)center).commandAction((Command)field(center,center.getClass(),"back"),center);
            Thread.sleep(80);
            if(display.getCurrent()!=options) throw new AssertionError("back from downloads");
            commandAction(back,options);
            Thread.sleep(80);
            screen.keyPressed(screen.getKeyCode(Canvas.RIGHT));
            if(screen.index!=1) throw new AssertionError("grid navigation");
            java.lang.reflect.Method read=RetroHub.class.getDeclaredMethod("preference",boolean.class);
            read.setAccessible(true);
            Displayable current=screen;
            for(int choice:new int[]{1,2,3,4,0}) {
                commandAction(current==menu?open:left,current);
                options.setSelectedIndex(6,true);
                commandAction(List.SELECT_COMMAND,options);
                layouts.setSelectedIndex(choice,true);
                commandAction(List.SELECT_COMMAND,layouts);
                Thread.sleep(80);
                current=display.getCurrent();
                if(current!=(choice==4?menu:screen) || screen.index!=1 || screen.style!=choice)
                    throw new AssertionError("switch "+choice);
                screen.style=-1;
                read.invoke(this,false);
                if(screen.style!=choice) throw new AssertionError("saved layout");
                screen.select(choice,1);
                if(choice!=4) {
                    screen.keyPressed(screen.getKeyCode(Canvas.RIGHT));
                    if(screen.index!=2) throw new AssertionError("right "+choice);
                    screen.keyPressed(screen.getKeyCode(Canvas.LEFT));
                }
            }
            Image canvas=Image.createImage(240,226);
            for(String order:new String[]{"701","7","40","35602","870123456","8"}) {
                screen.arrange(order,menu,false);
                if(menu.size()!=order.length() || !menu.getString(0).equals(order.startsWith("8")?"Karten":order.startsWith("7")?"Podcasts":
                        order.startsWith("4")?"Kontakte":"Abfahrten")) throw new AssertionError("mapped menu");
                for(int layout=0;layout<4;layout++) {
                    screen.select(layout,screen.appAt(0));
                    for(int i=0;i<order.length();i++) {
                        screen.draw(canvas.getGraphics(),240,226);
                        if(screen.index!=order.charAt(i)-'0') throw new AssertionError("order");
                        screen.keyPressed(screen.getKeyCode(Canvas.RIGHT));
                    }
                    screen.keyPressed(screen.getKeyCode(Canvas.UP));
                    screen.keyPressed(screen.getKeyCode(Canvas.DOWN));
                    if(screen.slot()!=0) throw new AssertionError("wrap");
                }
            }
            screen.select(0,0);
            screen.arrange("701",menu,false);
            screen.keyPressed(Canvas.KEY_NUM8);
            if(screen.index!=7) throw new AssertionError("hidden shortcut");
            screen.keyPressed(Canvas.KEY_NUM2);
            Thread.sleep(100);
            if(screen.index!=0 || display.getCurrent()==screen) throw new AssertionError("mapped shortcut");
            commandAction(back,display.getCurrent());
            screen.arrange("00",menu,false);
            if(menu.size()!=3 || HomeScreen.validOrder("9") || HomeScreen.validOrder("")) throw new AssertionError("invalid");
            screen.arrange(HomeScreen.DEFAULT,menu,false);
            screen.select(0,1);
            screen.summary("B\t15:30\nH\tHbf\tok\n9\t15:31\t1\tX\tCity\nS3\t15:36\t6\tP\tStade");
            // Only the stop closest to home counts, although another one is earlier.
            screen.summary("B\t15:30\tabc\t1\nH\tHbf\tok\n9\t15:31\t1\tP\tCity\nH\tDorf\tok\n7\t15:40\t10\tP\tMarkt\n7\t15:50\t20\tP\tMarkt");
            java.lang.reflect.Field infos=HomeScreen.class.getDeclaredField("info");
            infos.setAccessible(true);
            if(!"7  15:40  Markt".equals(((String[])infos.get(screen))[3])) throw new Exception("home stop "+((String[])infos.get(screen))[3]);
            screen.summary("B\t15:30\nH\tHbf\tok\n9\t15:31\t1\tX\tCity\nS3\t15:36\t6\tP\tStade");
            screen.summary("T\t0\t12\tEinkauf");
            screen.summary("M\t202612\t1\t1\n1\tff4433\tff4433\tGanztägig Test");
            String[] hints=(String[])field(screen,HomeScreen.class,"info");
            if(!hints[1].endsWith("Test") || !hints[2].startsWith("12 offen") || !hints[3].startsWith("S3"))
                throw new AssertionError("summaries");
            screen.keyPressed(Canvas.KEY_NUM1);
            Thread.sleep(80);
            if(display.getCurrent()==screen) throw new AssertionError("shortcut");
            commandAction(back,display.getCurrent());
            screen.select(0,1);
            commandAction(middle,screen);
            Thread.sleep(100);
            if(display.getCurrent()==screen || display.getCurrent()==options) throw new AssertionError("open");
            Displayable calendar=display.getCurrent();
            PhonePlanner opened=(PhonePlanner)field(this,RetroHub.class,"planner");
            opened.commandAction((Command)field(opened,PhonePlanner.class,"back"),calendar);
            Thread.sleep(100);
            if(display.getCurrent()!=screen) throw new AssertionError("back home");
            commandAction(left,screen);
            Thread.sleep(100);
            if(display.getCurrent()!=options) throw new AssertionError("options");
            for(int i:new int[]{0,2,3,4}) {
                options.setSelectedIndex(i,true);
                commandAction(List.SELECT_COMMAND,options);
                Thread.sleep(100);
                Displayable child=display.getCurrent();
                if(child==options || child==menu) throw new AssertionError("child "+i);
                if(i==0) {
                    PhonePlanner p=(PhonePlanner)field(this,RetroHub.class,"planner");
                    p.commandAction((Command)field(p,PhonePlanner.class,"back"),child);
                } else commandAction(back,child);
                Thread.sleep(100);
                if(display.getCurrent()!=options) throw new AssertionError("return "+i);
            }
            commandAction(back,options);
            Thread.sleep(100);
            if(display.getCurrent()!=screen || screen.index!=1) throw new AssertionError("home");
            PhonePlanner planner=new PhonePlanner(display);
            java.lang.reflect.Field service=PhonePlanner.class.getDeclaredField("service");
            service.setAccessible(true);
            service.set(planner,"tasks");
            java.lang.reflect.Field command=PhonePlanner.class.getDeclaredField("command");
            command.setAccessible(true);
            command.set(planner,"open tasks");
            java.lang.reflect.Field expiry=PhonePlanner.class.getDeclaredField("expiry");
            expiry.setAccessible(true);
            expiry.setLong(planner,Long.MAX_VALUE);
            java.lang.reflect.Method result=PhonePlanner.class.getDeclaredMethod("result",String.class);
            result.setAccessible(true);
            result.invoke(planner,"T\t0\t2\tEinkauf\na\t\tBirnen\nb\t\tBrot");
            Thread.sleep(100);
            Agenda tasks=(Agenda)display.getCurrent();
            tasks.keyPressed(tasks.getKeyCode(javax.microedition.lcdui.Canvas.DOWN));
            Command details=(Command)field(planner,PhonePlanner.class,"details");
            planner.commandAction(details,tasks);
            Thread.sleep(100);
            Form card=(Form)display.getCurrent();
            if(!"Brot".equals(((StringItem)card.get(0)).getText())) throw new AssertionError("details");
            planner.commandAction((Command)field(planner,PhonePlanner.class,"back"),card);
            Thread.sleep(100);
            if(display.getCurrent()!=tasks || tasks.selection()!=1) throw new AssertionError("task return");
            service.set(planner,"calendar");
            command.set(planner,"month 0");
            String monthData="M\t202612\t1\t24";
            for(int i=1;i<=31;i++) monthData+=i==25?"\n1\tff4433\tff4433\tTest":"\n0\t";
            result.invoke(planner,monthData);
            Thread.sleep(100);
            MonthView month=(MonthView)display.getCurrent();
            month.keyPressed(month.getKeyCode(Canvas.RIGHT));
            Command appointments=(Command)field(planner,PhonePlanner.class,"appointments");
            if(appointments.getCommandType()!=Command.OK || !"Termine".equals(appointments.getLabel()))
                throw new AssertionError("calendar command");
            // Opening gets the middle key: lower priority number than the month.
            int monthly=((Command)field(planner,PhonePlanner.class,"calendarMonth")).getPriority();
            if(((Command)field(planner,PhonePlanner.class,"openList")).getPriority()>=monthly || details.getPriority()>=monthly
                    || appointments.getPriority()>=((Command)field(planner,PhonePlanner.class,"agenda")).getPriority())
                throw new AssertionError("calendar middle key");
            // No device link in this fixture. Check the request, then supply the day locally.
            java.lang.reflect.Field home=PhonePlanner.class.getDeclaredField("home");
            home.setAccessible(true);
            home.set(planner,menu);
            planner.commandAction(appointments,month);
            Thread.sleep(100);
            if(!"day 25".equals(command.get(planner))) throw new AssertionError("selected day");
            result.invoke(planner,"D\t0\t1\t25.12.\na\t09:00\tTest\tff4433");
            Thread.sleep(100);
            planner.commandAction((Command)field(planner,PhonePlanner.class,"back"),display.getCurrent());
            Thread.sleep(100);
            if(display.getCurrent()!=month || !Integer.valueOf(25).equals(field(month,MonthView.class,"day")))
                throw new AssertionError("day return");
            planner.commandAction((Command)field(planner,PhonePlanner.class,"agenda"),month);
            Thread.sleep(100);
            result.invoke(planner,"C\t0\t2\tPrivat\na\t09:00\tTest\nb\t11:00\tBesprechung");
            Thread.sleep(100);
            Agenda week=(Agenda)display.getCurrent();
            week.keyPressed(week.getKeyCode(Canvas.DOWN));
            planner.commandAction(details,week);
            Thread.sleep(100);
            Form event=(Form)display.getCurrent();
            if(!"Besprechung".equals(((StringItem)event.get(0)).getText())) throw new AssertionError("event");
            planner.commandAction((Command)field(planner,PhonePlanner.class,"back"),event);
            Thread.sleep(100);
            if(display.getCurrent()!=week || week.selection()!=1) throw new AssertionError("agenda return");
            planner.commandAction((Command)field(planner,PhonePlanner.class,"calendarMonth"),week);
            if(!"month 0".equals(command.get(planner))) throw new AssertionError("agenda month");
            Thread.sleep(300);  // Let the pending month request fail first.
            service.set(planner,"bus");
            command.set(planner,"bus");
            result.invoke(planner,"E\tEinrichten");
            Thread.sleep(100);
            if(!(display.getCurrent() instanceof Form)) throw new AssertionError("bus message");
            String data="B\t16:27\nH\tAnger\tok\n9\t16:31\t4\tL1\tNord\nH\tHbf\terror";
            result.invoke(planner,data);
            Thread.sleep(100);
            Departures board=(Departures)display.getCurrent();
            board.keyPressed(board.getKeyCode(Canvas.RIGHT));
            result.invoke(planner,data);
            Thread.sleep(100);
            Departures fresh=(Departures)display.getCurrent();
            if(fresh==board || fresh.page()!=1) throw new AssertionError("bus page");
            result.invoke(planner,"E\tOffline");
            Thread.sleep(100);
            if(display.getCurrent()!=fresh) throw new AssertionError("bus keeps board");
            // Leaving during a refresh stays in the menu when the answer arrives.
            java.lang.reflect.Field busy=PhonePlanner.class.getDeclaredField("busy");
            busy.setAccessible(true);
            busy.setBoolean(planner,true);
            planner.commandAction((Command)field(planner,PhonePlanner.class,"back"),fresh);
            result.invoke(planner,data);
            Thread.sleep(100);
            if(display.getCurrent()!=menu) throw new AssertionError("bus back");
            System.out.println("MENU_OK");
        } catch(Throwable ex) { ex.printStackTrace(); }
        notifyDestroyed();
    }
}
