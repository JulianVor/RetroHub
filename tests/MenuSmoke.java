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
            check(menu,new String[]{"Wetter","Kalender","Aufgaben"});
            check(options,new String[]{"W995 koppeln","Verbindung testen","Server einstellen","Geräteinfo","Statistik"});
            Command open=(Command)field(this,RetroHub.class,"openOptions");
            if(open.getCommandType()!=Command.SCREEN || !"Optionen".equals(open.getLabel()))
                throw new AssertionError("options command");
            menu.setSelectedIndex(1,true);
            commandAction(open,menu);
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
            if(display.getCurrent()!=menu || menu.getSelectedIndex()!=1) throw new AssertionError("home");
            System.out.println("MENU_OK");
        } catch(Throwable ex) { ex.printStackTrace(); }
        notifyDestroyed();
    }
}
