package app.echo.local;

import org.json.*;
import java.time.*;
import java.util.Iterator;

/** Assigns actual listening wall-time to local calendar days, including midnight splits. */
final class ListeningDays {
    static void add(JSONObject days,long milliseconds,long end,ZoneId zone)throws JSONException {
        if(milliseconds<=0)return;long start=end-milliseconds;
        while(start<end){LocalDate date=Instant.ofEpochMilli(start).atZone(zone).toLocalDate();long boundary=date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();long until=Math.min(end,boundary);long part=until-start;if(part<=0)break;String key=date.toString();days.put(key,Math.max(0,days.optLong(key))+part);start=until;}
    }
    static long sum(JSONObject days,LocalDate from,LocalDate to){
        if(days==null)return 0;long total=0;for(Iterator<String> keys=days.keys();keys.hasNext();){String key=keys.next();try{LocalDate date=LocalDate.parse(key);if(!date.isBefore(from)&&!date.isAfter(to))total+=Math.max(0,days.optLong(key));}catch(Exception ignored){}}return total;
    }
}
