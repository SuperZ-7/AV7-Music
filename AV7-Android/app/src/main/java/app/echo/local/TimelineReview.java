package app.echo.local;

import org.json.*;
import java.io.IOException;
import java.util.*;

/** Preserve uncertain timestamps as candidates, never interpolate missing songs. */
public final class TimelineReview {
    static String metadata(JSONObject object,String name,String fallback){
        Object raw=object.opt(name);if(!(raw instanceof String))return fallback;
        String value=((String)raw).trim();return value.isEmpty()||value.equalsIgnoreCase("null")?fallback:value;
    }
    public static JSONArray validate(JSONArray input,long duration) throws Exception {
        if(duration<=0||input.length()>150)throw new IOException("时间线数量或时长无效");
        List<JSONObject> list=new ArrayList<>();
        for(int i=0;i<input.length();i++){
            JSONObject c=input.getJSONObject(i);Object value=c.opt("startMs");
            if(!(value instanceof Number)||!Double.isFinite(((Number)value).doubleValue())||((Number)value).doubleValue()!=((Number)value).longValue())throw new IOException("开始时间须为整数毫秒");
            long start=((Number)value).longValue();if(start<0||start>=duration||c.optString("title").trim().isEmpty())throw new IOException("时间点超出音频或缺少曲名");
            list.add(new JSONObject(c.toString()));
        }
        list.sort(Comparator.comparingLong(c->c.optLong("startMs")));JSONArray result=new JSONArray();long previous=-1;
        for(int i=0;i<list.size();i++){
            JSONObject c=list.get(i);long start=c.getLong("startMs");if(start<=previous)throw new IOException("曲目开始时间重复");previous=start;
            c.put("endMs",i+1<list.size()?list.get(i+1).getLong("startMs"):duration);result.put(c);
        }
        return result;
    }
    public static JSONObject review(JSONObject proposed,long duration,WebEvidence evidence) throws Exception {
        JSONObject patch=new JSONObject();
        for(String name:new String[]{"title","artist","album","notes"}){String value=metadata(proposed,name,"");if(!value.isEmpty()&&value.length()<=6000)patch.put(name,value);}
        JSONArray candidates=proposed.optJSONArray("chapters"),accepted=new JSONArray(),pending=new JSONArray();
        if(candidates!=null)for(int i=0;i<Math.min(candidates.length(),150);i++){
            JSONObject c=candidates.optJSONObject(i);if(c==null)continue;
            String source=c.optString("sourceUrl"),quote=c.optString("evidence").trim(),text=evidence.evidence(source);
            boolean supported=text!=null&&quote.length()>=5&&quote.length()<=600&&text.contains(quote)&&TimeEvidence.supports(quote,c.optString("title"),c.optLong("startMs",-1));
            try{
                JSONArray one=validate(new JSONArray().put(c),duration);JSONObject chapter=one.getJSONObject(0);
                if(supported&&c.optBoolean("sameRecording",false)){
                    chapter.put("timingSource",source).put("timingStatus","网页参考时间；未逐段音频校准");accepted.put(chapter);
                }else{chapter.put("timingStatus","待核对：缺少已读取来源或无法确认录音版本");pending.put(chapter);}
            }catch(Exception e){if(!metadata(c,"title","").isEmpty())pending.put(new JSONObject().put("title",c.optString("title")).put("artist",metadata(c,"artist","")).put("startMs",JSONObject.NULL).put("evidence",quote).put("timingStatus","待核对：时间无效或未知").put("sourceUrl",source));}
        }
        if(accepted.length()>0)patch.put("mixTracks",validate(accepted,duration)).put("mixTimingNote","时间取自已读取网页，版本匹配由模型判断；仍须试听校准。结束时间取下一段起点，过渡可能重叠。");
        patch.put("timelineCandidates",pending).put("researchSources",evidence.sources()).put("researchStatus","AI 资料草稿，保存前请核对；未进行音频指纹识别");
        return patch;
    }
}
