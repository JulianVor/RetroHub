import javax.microedition.lcdui.*;

/** Offline interaction preview. Contains no Google connection or credentials. */
public final class PlannerDemo implements CommandListener {
    private final Display display;
    private final Displayable home;
    private final Command back=new Command("Zurück",Command.BACK,1);
    private final Command done=new Command("Abhaken",Command.OK,1);
    private final String[] names={"Einkauf","Privat","Projekte"};
    private final String[][] tasks={{"Brot","Tomaten","Tee"},{"Fahrrad prüfen","Buch abholen"},{"Wetter testen","Fotos sortieren"}};
    private final boolean[][] checked={{false,false,false},{false,false},{false,false}};
    private final String[] events={"09:30   Besprechung","14:00   Paket abholen","18:30   Training"};
    private List groups, items;
    private int group=-1, index;

    public PlannerDemo(Display display,Displayable home) {
        this.display=display;
        this.home=home;
    }

    private void show(Displayable page) {
        page.addCommand(back);
        page.setCommandListener(this);
        display.setCurrent(page);
    }

    public void open(boolean calendar) {
        group=-1;
        if(calendar) {
            items=new List("Demo · Tagesplan",List.IMPLICIT,events,null);
            show(items);
        } else {
            groups=new List("Demo · Aufgaben",List.IMPLICIT);
            for(int i=0;i<names.length;i++) {
                int count=0;
                for(int j=0;j<tasks[i].length;j++) if(!checked[i][j]) count++;
                groups.append(names[i]+" ("+count+")",null);
            }
            show(groups);
        }
    }

    private void listTasks() {
        items=new List("Demo · "+names[group],List.IMPLICIT);
        for(int i=0;i<tasks[group].length;i++)
            items.append((checked[group][i] ? "[x] " : "[ ] ")+tasks[group][i],null);
        items.setSelectedIndex(index,true);
        show(items);
    }

    public void commandAction(Command cmd,Displayable page) {
        if(page==groups) {
            if(cmd==back) display.setCurrent(home);
            else { group=groups.getSelectedIndex(); index=0; listTasks(); }
        } else if(page==items) {
            if(cmd==back) {
                if(group<0) display.setCurrent(home);
                else {
                    int old=group;
                    open(false);
                    groups.setSelectedIndex(old,true);
                }
                return;
            }
            index=items.getSelectedIndex();
            Form card=new Form("Nur Demo");
            if(group<0) card.append(events[index]);
            else {
                card.append(names[group]+"\n"+tasks[group][index]+"\n");
                if(!checked[group][index]) {
                    card.append("In der Demo als erledigt markieren?");
                    card.addCommand(done);
                } else card.append("Erledigt");
            }
            show(card);
        } else if(cmd==done && group>=0) {
            checked[group][index]=true;
            listTasks();
        } else display.setCurrent(items);
    }
}
