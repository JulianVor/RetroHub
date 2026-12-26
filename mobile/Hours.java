import java.util.*;

/** Opening hours prepared by the server: Monday to Sunday and holiday, ranges in minutes. */
final class Hours {
    static final int UNKNOWN=-1, CLOSED=0, OPEN=1, SOON=2;
    private static final String[] DAY={"Mo","Di","Mi","Do","Fr","Sa","So","Feiertag"};
    int state=UNKNOWN;
    String text;

    /** Eight entries of ranges, or null when the hours are missing or only readable by people. */
    private static String[] week(String hours) {
        if(hours.length()==0 || hours.charAt(0)=='!') return null;
        String[] w=PhonePlanner.split(hours,',');
        if(w.length!=8) return null;
        for(int i=1;i<8;i++) if(w[i].equals("=")) w[i]=w[i-1];
        return w;
    }

    private static int[] ranges(String day) {
        if(day.length()==0 || day.equals("?")) return new int[0];
        String[] parts=PhonePlanner.split(day,'+');
        int[] out=new int[2*parts.length];
        for(int i=0;i<parts.length;i++) {
            int line=parts[i].indexOf('-');
            out[2*i]=Integer.parseInt(parts[i].substring(0,line));
            out[2*i+1]=Integer.parseInt(parts[i].substring(line+1));
        }
        return out;
    }

    static String clock(int minutes) {
        minutes%=1440;
        return (minutes<600?"0":"")+minutes/60+":"+(minutes%60<10?"0":"")+minutes%60;
    }

    private static Calendar day(Date now,int offset) {
        Calendar c=Calendar.getInstance();
        c.setTime(now);
        // Noon, so that a change of summer time never skips a day.
        c.set(Calendar.HOUR_OF_DAY,12);
        c.setTime(new Date(c.getTime().getTime()+offset*86400000L));
        return c;
    }

    static boolean holiday(Date now,int offset,String holidays) {
        Calendar c=day(now,offset);
        int n=c.get(Calendar.YEAR)*10000+(c.get(Calendar.MONTH)+1)*100+c.get(Calendar.DAY_OF_MONTH);
        return holidays.indexOf(""+n)>=0;
    }

    private static int weekday(Date now,int offset) { return (day(now,offset).get(Calendar.DAY_OF_WEEK)+5)%7; }

    private static String on(String[] week,Date now,int offset,String holidays) {
        return week[holiday(now,offset,holidays)?7:weekday(now,offset)];
    }

    Hours(String hours,Date now,String holidays) {
        String[] week=week(hours);
        if(week==null) { text=hours.length()==0?"Zeiten unbekannt":"Zeiten in den Details"; return; }
        Calendar c=Calendar.getInstance();
        c.setTime(now);
        int minute=c.get(Calendar.HOUR_OF_DAY)*60+c.get(Calendar.MINUTE),end=-1;
        for(int back=1;back>=0;back--) {
            int[] r=ranges(on(week,now,-back,holidays));
            for(int i=0;i<r.length;i+=2)
                if(r[i]-back*1440<=minute && minute<r[i+1]-back*1440) end=Math.max(end,r[i+1]-back*1440);
        }
        if(end>=0) {
            // Follow hours that go on after midnight.
            int days=0;
            while(end==1440*(days+1) && days<7) {
                int[] r=ranges(on(week,now,++days,holidays));
                int on=-1;
                for(int i=0;i<r.length;i+=2) if(r[i]==0) on=r[i+1];
                if(on<0) break;
                end=days*1440+on;
            }
            state=end-minute<=30?SOON:OPEN;
            text=days>=7?"rund um die Uhr offen":end-minute<=30?"schließt um "+clock(end)
                :end-minute>1440?"offen":"offen bis "+(end%1440==0?"24:00":clock(end));
            return;
        }
        if(on(week,now,0,holidays).equals("?")) { text="Feiertag, Zeiten unsicher"; return; }
        state=CLOSED;
        text="geschlossen";
        for(int d=0;d<8;d++) {
            int[] r=ranges(on(week,now,d,holidays));
            int start=9999;
            for(int i=0;i<r.length;i+=2) if((d>0 || r[i]>minute) && r[i]<start) start=r[i];
            if(start==9999) continue;
            text="zu, öffnet "+(d==0?"":d==1?"morgen ":DAY[weekday(now,d)]+" ")+clock(start);
            return;
        }
    }

    /** The whole week for the details. */
    static String table(String hours) {
        if(hours.length()==0) return "Keine Öffnungszeiten eingetragen.";
        String[] w=week(hours);
        if(w==null) return hours.substring(1);
        StringBuffer out=new StringBuffer();
        for(int i=0;i<8;) {
            int to=i;
            while(i<7 && to<6 && w[to+1].equals(w[i])) to++;
            if(i>0) out.append('\n');
            out.append(DAY[i]);
            if(to>i) out.append(to==i+1?", ":"–").append(DAY[to]);
            out.append(": ");
            int[] r=ranges(w[i]);
            if(w[i].equals("?")) out.append("nicht angegeben");
            else if(r.length==0) out.append("geschlossen");
            else for(int k=0;k<r.length;k+=2) {
                if(k>0) out.append(", ");
                out.append(r[k]==0 && r[k+1]==1440?"24 Stunden":clock(r[k])+"–"+(r[k+1]==1440?"24:00":clock(r[k+1])));
            }
            i=to+1;
        }
        return out.toString();
    }
}
