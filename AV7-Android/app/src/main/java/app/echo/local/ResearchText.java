package app.echo.local;

/** Reduces page context while keeping timestamp lines ahead of irrelevant page furniture. */
final class ResearchText {
    static String limit(String value,int max){return value.length()<=max?value:value.substring(0,max);}
    static String page(String value){
        if(value.length()<=6000)return value;
        java.util.regex.Matcher tracklist=java.util.regex.Pattern.compile("(?im)^\\s*(?:Tracklist|Track list|曲目列表|曲目表)\\s*$").matcher(value);
        if(tracklist.find()){String head=value.substring(0,Math.min(350,value.length()));int end=Math.min(value.length(),tracklist.start()+5500);return head+"\n"+value.substring(tracklist.start(),end)+"\n[曲目段落节选；部分内容省略]";}
        StringBuilder selected=new StringBuilder(value.substring(0,Math.min(900,value.length())));
        boolean keptTime=false;
        java.util.regex.Pattern time=java.util.regex.Pattern.compile("(?<!\\d)\\d{1,3}:\\d{2}(?::\\d{2})?(?!\\d)");
        String[] lines=value.split("\\n");
        for(int i=0;i<lines.length;i++)if(time.matcher(lines[i]).find()){
            String part=(i>0?lines[i-1]+"\n":"")+lines[i]+(i+1<lines.length?"\n"+lines[i+1]:"");
            if(selected.length()+part.length()+2<=5900){selected.append("\n\n").append(part);keptTime=true;}
        }
        if(!keptTime)selected=new StringBuilder(value.substring(0,5900));
        return selected.append("\n[已节选网页文字，部分内容省略]").toString();
    }
}
