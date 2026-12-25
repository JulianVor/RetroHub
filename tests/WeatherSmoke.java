public class WeatherSmoke extends RetroHub {
    public void startApp() {
        super.startApp();
        try {
            byte[] data=loadWeather("http://127.0.0.1:18769");
            String text=places(new String(data,"UTF-8"))[0];
            if(data[1]!=50 || !text.startsWith("Berlin\n") || WeatherCanvas.trend(text)[0].length!=24) throw new Exception();
            System.out.println("WEATHER_OK "+data.length);
        } catch(Exception e) { e.printStackTrace(); }
        notifyDestroyed();
    }
}
