package app.echo.local;

/** Tier0: 3 RPM, 1 concurrent request; 25 seconds includes local safety margin. */
final class KimiPacing {
    static final java.util.concurrent.Semaphore SINGLE=new java.util.concurrent.Semaphore(1);
    static final long INTERVAL=25000;
    static long delay(long previous,long now){
        if(previous<=0)return 0;
        if(now<previous)return INTERVAL;
        long elapsed=now-previous;
        return elapsed>=INTERVAL?0:INTERVAL-elapsed;
    }
    static boolean applies(String provider,String host){
        return provider.equals("kimi")||host.equals("api.moonshot.cn")||host.equals("api.moonshot.ai");
    }
}
