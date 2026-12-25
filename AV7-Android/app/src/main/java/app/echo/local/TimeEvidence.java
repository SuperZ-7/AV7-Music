package app.echo.local;

import java.util.Locale;
import java.util.regex.*;

/** A quoted page must contain both the proposed title and its actual timestamp. */
public final class TimeEvidence {
    public static boolean supports(String quote,String title,long startMs) {
        String normalizedTitle=fold(title);if(normalizedTitle.isEmpty()||!fold(quote).contains(normalizedTitle))return false;
        Matcher m=Pattern.compile("(?<![0-9:])(?:(\\d{1,3}):)?(\\d{1,3}):(\\d{2})(?![0-9:])").matcher(quote);
        while(m.find()){
            long hours=m.group(1)==null?0:Long.parseLong(m.group(1)),minutes=Long.parseLong(m.group(2)),seconds=Long.parseLong(m.group(3));
            if(seconds>=60||(m.group(1)!=null&&minutes>=60))continue;
            if((hours*3600+minutes*60+seconds)==startMs/1000)return true;
        }
        return false;
    }
    private static String fold(String value){return value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]","");}
}
