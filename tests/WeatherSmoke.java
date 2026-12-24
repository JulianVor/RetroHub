public class WeatherSmoke extends RetroHub {
    public void startApp() {
        super.startApp();
        try {
            byte[] data=loadWeather("http://127.0.0.1:18769");
            String text=decode(data);
            if(!text.startsWith("Berlin\n")) throw new Exception();
            System.out.println("WEATHER_OK "+data.length);
        } catch(Exception e) { e.printStackTrace(); }
        notifyDestroyed();
    }
}
