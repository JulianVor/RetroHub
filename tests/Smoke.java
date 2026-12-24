public class Smoke extends RetroHub {
    public void startApp() {
        super.startApp();
        try {
            if (valid("RH2 OK 1700000000 21C\n".getBytes())) throw new Exception();
            if (probe("http://127.0.0.1:18766")!=22) throw new Exception();
            try {
                probe("http://127.0.0.1:18766");
                throw new Exception();
            } catch(java.io.IOException expected) {}
            System.out.println("RH_SMOKE_OK");
        } catch(Exception ex) { ex.printStackTrace(); }
        notifyDestroyed();
    }
}
