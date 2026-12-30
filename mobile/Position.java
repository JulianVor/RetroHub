/** One look for the own position by mobile network cell. */
final class Position implements Runnable {
    private final PhonePlanner owner;
    private final DeviceLink link;

    Position(PhonePlanner owner,DeviceLink link) { this.owner=owner; this.link=link; }

    public void run() {
        String place=null,error=null;
        try {
            String cell=Cell.command();
            if(cell==null) error=Cell.NONE;
            else {
                String reply=link.send(cell);
                int[] at=Cell.spot(reply);
                if(at==null) error=Cell.refusal(reply);
                else place=at[0]+" "+at[1]+" "+at[2];
            }
        } catch(Throwable ex) { error="Keine Verbindung zum Server. Bitte erneut versuchen."; }
        owner.located(this,place,error);
    }
}
