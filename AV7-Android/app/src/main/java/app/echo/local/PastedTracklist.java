package app.echo.local;

import org.json.*;
import java.io.IOException;
import java.util.regex.*;

/** Parses user-supplied chapter text locally; no network or model calls. */
final class PastedTracklist {
    private static final Pattern LINE=Pattern.compile("^\\s*(?:[-*•>]\\s*)?(?:\\d{1,3}[.)、]\\s+)?\\[?(?:(\\d{1,3}):)?(\\d{1,3}):([0-5]\\d)\\]?\\s*(?:[-–—|]\\s*)?(.+?)\\s*$");
    static JSONObject parse(String input,long duration)throws Exception {
        if(input==null||input.trim().isEmpty())throw new IOException("请先粘贴带时间的曲目表");
        if(input.length()>100000)throw new IOException("曲目表过长，请限制在 10 万字以内");
        JSONArray tracks=new JSONArray(),ignored=new JSONArray();int row=0;
        for(String raw:input.replace('\uFF1A',':').replace("\r","").replace("\uFEFF","").split("\n")){
            row++;String line=raw.trim();if(line.isEmpty()||line.startsWith("```")||line.equalsIgnoreCase("plaintext"))continue;
            if(line.startsWith("|")&&line.endsWith("|")){
                String[] cells=line.substring(1,line.length()-1).split("\\|");String timestamp="";StringBuilder name=new StringBuilder();
                for(String cell:cells){String value=cell.trim();if(value.matches("\\[?\\d{1,3}:\\d{2}(?::\\d{2})?\\]?"))timestamp=value;else if(!value.isEmpty()&&!value.matches("\\d+")){if(name.length()>0)name.append(" - ");name.append(value);}}
                if(!timestamp.isEmpty())line=timestamp+" "+name;
            }
            Matcher match=LINE.matcher(line);
            if(!match.matches()){
                if(line.matches(".*\\d{1,3}:\\d{2}.*"))throw new IOException("第 "+row+" 行时间格式无效，请使用 06:45 歌名或 01:01:00 歌名");
                if(!line.matches("[| :\\-]+")&&!line.contains("开始时间")&&!line.equals("时间 歌名"))ignored.put(new JSONObject().put("line",row).put("text",ResearchText.limit(line,160)));
                continue;
            }
            long hours=match.group(1)==null?0:Long.parseLong(match.group(1)),minutes=Long.parseLong(match.group(2)),seconds=Long.parseLong(match.group(3));
            if(match.group(1)!=null&&minutes>=60)throw new IOException("第 "+row+" 行小时格式的分钟必须小于 60");
            long start=(hours*3600+minutes*60+seconds)*1000;
            if(start>=duration||start<0)throw new IOException("第 "+row+" 行时间超出音乐时长，未应用任何更改");
            String name=match.group(4).replaceAll("^\\*\\*|\\*\\*$","").trim();
            if(name.isEmpty()||name.length()>600)throw new IOException("第 "+row+" 行缺少有效歌名");
            String artist="",title=name;int separator=name.indexOf(" - ");if(separator>0){artist=name.substring(0,separator).trim();title=name.substring(separator+3).trim();}
            if(title.isEmpty())throw new IOException("第 "+row+" 行缺少歌名");
            tracks.put(new JSONObject().put("title",title).put("artist",artist).put("startMs",start).put("timingStatus","用户粘贴的曲目表").put("timingSource","用户粘贴").put("originalText",name));
            if(tracks.length()>150)throw new IOException("首版最多支持 150 个时间点");
        }
        if(tracks.length()==0)throw new IOException("没有识别到带时间的曲目，请使用例如：00:00 Avicii - Levels");
        return new JSONObject().put("tracks",TimelineReview.validate(tracks,duration)).put("ignoredLines",ignored).put("originalText",input);
    }
    static JSONObject patch(JSONObject parsed)throws Exception {
        return new JSONObject().put("mixTracks",parsed.getJSONArray("tracks")).put("mixTracksEdited",true)
            .put("mixTimingNote","来自用户粘贴的曲目表。开始时间按输入保存，结束时间取下一曲起点；可在编辑资料中调整。")
            .put("timelineCandidates",new JSONArray()).put("pastedTracklist",parsed.getString("originalText"));
    }
}
