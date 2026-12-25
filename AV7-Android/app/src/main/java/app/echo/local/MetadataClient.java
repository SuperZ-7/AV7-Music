package app.echo.local;

import android.content.Context;
import android.os.SystemClock;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Read-only public metadata. Text search is not audio fingerprint recognition. */
public final class MetadataClient {
    private static final Object RATE_LOCK = new Object();
    private static long lastMusicBrainz;
    private final Context context;
    private final String userAgent;
    private boolean forceRefresh;
    public MetadataClient forceRefresh() { forceRefresh=true; return this; }
    public MetadataClient(Context context, String contact) throws IOException {
        this.context=context.getApplicationContext();
        if(contact==null||contact.length()>160||contact.contains("\r")||contact.contains("\n")
            ||!(contact.contains("@")||contact.startsWith("https://"))) throw new IOException("请在设置中填写真实的 API 联系邮箱或网站");
        this.userAgent="ECHO/0.1.0 ("+contact.trim()+")";
    }
    private static String encode(String value) throws IOException {return URLEncoder.encode(value,"UTF-8");}
    private static String quoted(String value) {return "\""+value.replace("\\","\\\\").replace("\"","\\\"")+"\"";}
    public JSONArray searchRecordings(String title,String artist) throws Exception {
        if(title.trim().isEmpty())throw new IOException("请先填写歌名");
        String query="recording:"+quoted(title);
        if(!artist.trim().isEmpty()&&!artist.equals("未知艺术家"))query+=" AND artist:"+quoted(artist);
        return get("https://musicbrainz.org/ws/2/recording?fmt=json&limit=8&query="+encode(query),86400000L).optJSONArray("recordings");
    }
    public JSONArray searchArtists(String name) throws Exception {
        if(name.trim().isEmpty()||name.equals("未知艺术家"))throw new IOException("请先填写艺术家名称");
        return get("https://musicbrainz.org/ws/2/artist?fmt=json&limit=8&query="+encode("artist:"+quoted(name)),86400000L).optJSONArray("artists");
    }
    public JSONObject artistDetails(String mbid) throws Exception {
        if(!mbid.matches("[0-9a-fA-F-]{36}"))throw new IOException("无效艺术家 ID");
        return get("https://musicbrainz.org/ws/2/artist/"+mbid+"?fmt=json&inc=url-rels",7L*86400000);
    }
    public static String wikidataId(JSONObject artist) {
        JSONArray relations=artist.optJSONArray("relations");if(relations==null)return "";
        for(int i=0;i<relations.length();i++){JSONObject r=relations.optJSONObject(i);if(r==null||!"wikidata".equals(r.optString("type")))continue;
            JSONObject url=r.optJSONObject("url");if(url==null)continue;String value=url.optString("resource");
            if(value.matches("https?://www\\.wikidata\\.org/wiki/Q[0-9]+"))return value.substring(value.lastIndexOf('/')+1);
        }return "";
    }
    /** Only P166 (received). Nomination P1411 is intentionally a separate future feature. */
    public JSONArray awards(String id) throws Exception {
        if(!id.matches("Q[0-9]+"))throw new IOException("无效 Wikidata ID");
        JSONObject entity=get("https://www.wikidata.org/w/api.php?action=wbgetentities&format=json&props=claims&ids="+id,7L*86400000)
            .getJSONObject("entities").getJSONObject(id);
        JSONObject claims=entity.optJSONObject("claims");JSONArray awards=claims==null?null:claims.optJSONArray("P166");
        JSONArray result=new JSONArray();LinkedHashSet<String> labelIds=new LinkedHashSet<>();
        if(awards==null)return result;
        for(int i=0;i<awards.length();i++){
            JSONObject statement=awards.optJSONObject(i);if(statement==null||"deprecated".equals(statement.optString("rank")))continue;
            JSONObject main=statement.optJSONObject("mainsnak"),value=main==null?null:main.optJSONObject("datavalue");
            JSONObject v=value==null?null:value.optJSONObject("value");String award=v==null?"":v.optString("id");if(!award.matches("Q[0-9]+"))continue;
            String year="";JSONObject qualifiers=statement.optJSONObject("qualifiers");JSONArray dates=qualifiers==null?null:qualifiers.optJSONArray("P585");
            if(dates!=null&&dates.length()>0){JSONObject snak=dates.optJSONObject(0),dateValue=snak==null?null:snak.optJSONObject("datavalue");JSONObject date=dateValue==null?null:dateValue.optJSONObject("value");if(date!=null){String time=date.optString("time");if(date.optInt("precision",0)>=9&&time.matches("\\+[0-9]{4}-.*"))year=time.substring(1,5);}}
            JSONArray references=statement.optJSONArray("references"),urls=new JSONArray();
            if(references!=null)for(int n=0;n<references.length();n++){JSONObject ref=references.optJSONObject(n),snaks=ref==null?null:ref.optJSONObject("snaks");JSONArray links=snaks==null?null:snaks.optJSONArray("P854");if(links==null)continue;
                for(int x=0;x<links.length();x++){JSONObject link=links.optJSONObject(x),data=link==null?null:link.optJSONObject("datavalue");if(data!=null){String u=data.optString("value");if(u.startsWith("https://"))urls.put(u);}}}
            result.put(new JSONObject().put("award",award).put("awardId",award).put("year",year).put("status","获奖")
                .put("source","https://www.wikidata.org/wiki/"+id).put("rank",statement.optString("rank"))
                .put("referenceCount",references==null?0:references.length()).put("referenceUrls",urls));labelIds.add(award);
        }
        Map<String,String> labels=new HashMap<>();List<String> all=new ArrayList<>(labelIds);
        for(int start=0;start<all.size();start+=40){String joined=String.join("|",all.subList(start,Math.min(all.size(),start+40)));
            JSONObject entities=get("https://www.wikidata.org/w/api.php?action=wbgetentities&format=json&props=labels&languages=zh%7Cen&ids="+encode(joined),7L*86400000).getJSONObject("entities");
            for(Iterator<String> it=entities.keys();it.hasNext();){String key=it.next();JSONObject names=entities.getJSONObject(key).optJSONObject("labels");if(names==null)continue;JSONObject label=names.optJSONObject("zh");if(label==null)label=names.optJSONObject("en");if(label!=null)labels.put(key,label.optString("value",key));}}
        for(int i=0;i<result.length();i++){JSONObject row=result.getJSONObject(i);row.put("award",labels.getOrDefault(row.getString("awardId"),row.getString("awardId")));}
        return result;
    }
    private JSONObject get(String address,long ttl) throws Exception {
        URL url=new URL(address);if(!"https".equals(url.getProtocol())||!Arrays.asList("musicbrainz.org","www.wikidata.org").contains(url.getHost()))throw new IOException("不支持的数据来源");
        File dir=new File(context.getCacheDir(),"metadata");if(!dir.exists()&&!dir.mkdirs())throw new IOException("无法创建缓存");
        MessageDigest digest=MessageDigest.getInstance("SHA-256");StringBuilder key=new StringBuilder();for(byte b:digest.digest(address.getBytes(StandardCharsets.UTF_8)))key.append(String.format("%02x",b&255));
        AtomicFile cached=new AtomicFile(new File(dir,key+".json"));
        if(!forceRefresh&&cached.getBaseFile().exists()&&System.currentTimeMillis()-cached.getBaseFile().lastModified()<ttl){try(InputStream input=cached.openRead()){return new JSONObject(new String(Streams.read(input,4L*1024*1024),StandardCharsets.UTF_8));}catch(Exception ignored){/* replace bad cache, never library */}}
        JSONObject data;
        if("musicbrainz.org".equals(url.getHost()))synchronized(RATE_LOCK){long wait=1100-(SystemClock.elapsedRealtime()-lastMusicBrainz);if(wait>0)SystemClock.sleep(wait);lastMusicBrainz=SystemClock.elapsedRealtime();data=request(url);}else data=request(url);
        FileOutputStream output=null;
        try{output=cached.startWrite();output.write(data.toString().getBytes(StandardCharsets.UTF_8));cached.finishWrite(output);}catch(IOException e){if(output!=null)cached.failWrite(output);}
        return data;
    }
    private JSONObject request(URL url) throws Exception {
        HttpURLConnection connection=(HttpURLConnection)url.openConnection();connection.setConnectTimeout(12000);connection.setReadTimeout(15000);connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("User-Agent",userAgent);connection.setRequestProperty("Accept","application/json");
        try {int status=connection.getResponseCode();if(status==429||status==503)throw new IOException("数据服务暂时限流，请稍后重试");if(status!=200)throw new IOException("数据服务返回 HTTP "+status);
            try(InputStream input=connection.getInputStream()){return new JSONObject(new String(Streams.read(input,4L*1024*1024),StandardCharsets.UTF_8));}}
        finally{connection.disconnect();}
    }
}
