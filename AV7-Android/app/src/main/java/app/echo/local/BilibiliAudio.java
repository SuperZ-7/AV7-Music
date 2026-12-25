package app.echo.local;

import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;

/** Public Bilibili audio metadata. Uses no account cookies or other apps' files. */
final class BilibiliAudio {
    private static final String AGENT="Mozilla/5.0";
    private static Map<String,String> headers(boolean origin){Map<String,String> headers=new HashMap<>();headers.put("User-Agent",AGENT);headers.put("Referer","https://www.bilibili.com/");if(origin)headers.put("Origin","https://www.bilibili.com");return headers;}
    static String resolve(String value)throws Exception {
        String current=AudioLink.parse(value).url;
        for(int i=0;i<5;i++){
            URI uri=new URI(current);String host=uri.getHost();
            if(host.equals("www.bilibili.com"))return AudioLink.parse(current).url;
            if(!host.equals("b23.tv")&&!host.equals("www.b23.tv"))throw new IOException("B 站短链接重定向无效");
            PublicDns.resolve(host);HttpURLConnection c=(HttpURLConnection)uri.toURL().openConnection(AppNetwork.proxy(host));
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(15000);c.setRequestProperty("User-Agent",AGENT);
            try{int code=c.getResponseCode();if(code<300||code>=400)throw new IOException("B 站短链接返回 HTTP "+code);String location=c.getHeaderField("Location");if(location==null)throw new IOException("B 站短链接缺少目标地址");
                URI next=uri.resolve(location);if(!"https".equals(next.getScheme())||next.getUserInfo()!=null||(next.getPort()!=-1&&next.getPort()!=443))throw new IOException("B 站短链接目标无效");
                current=next.toString();
            }finally{c.disconnect();}
        }throw new IOException("B 站短链接重定向过多");
    }
    private static JSONObject api(String path)throws Exception {
        JSONObject result=new JSONObject(new String(WebEvidence.bytes("https://api.bilibili.com"+path,2*1024*1024,headers(true)),StandardCharsets.UTF_8));
        if(result.optInt("code",-1)!=0)throw new IOException("B 站公开接口返回 "+result.optInt("code")+"："+ResearchText.limit(result.optString("message"),100));
        return result.getJSONObject("data");
    }
    private static JSONObject play(String bvid,long cid)throws Exception {
        JSONObject nav=new JSONObject(new String(WebEvidence.bytes("https://api.bilibili.com/x/web-interface/nav",512*1024,headers(false)),StandardCharsets.UTF_8));
        JSONObject images=nav.getJSONObject("data").getJSONObject("wbi_img");StringBuilder lookup=new StringBuilder();
        for(String key:new String[]{"img_url","sub_url"}){String path=new URI(images.getString(key)).getPath();String name=path.substring(path.lastIndexOf('/')+1);lookup.append(name.substring(0,name.lastIndexOf('.')));}
        if(lookup.length()!=64)throw new IOException("B 站播放接口校验参数无效");
        int[] order={46,47,18,2,53,8,23,32,15,50,10,31,58,3,45,35,27,43,5,49,33,9,42,19,29,28,14,39,12,38,41,13};
        StringBuilder key=new StringBuilder();for(int index:order)key.append(lookup.charAt(index));
        TreeMap<String,String> params=new TreeMap<>();params.put("bvid",bvid);params.put("cid",String.valueOf(cid));params.put("fnval","4048");params.put("wts",String.valueOf(System.currentTimeMillis()/1000));
        StringBuilder query=new StringBuilder();for(Map.Entry<String,String> pair:params.entrySet()){if(query.length()>0)query.append('&');query.append(URLEncoder.encode(pair.getKey(),"UTF-8")).append('=').append(URLEncoder.encode(pair.getValue(),"UTF-8"));}
        byte[] hash=java.security.MessageDigest.getInstance("MD5").digest((query.toString()+key).getBytes(StandardCharsets.UTF_8));StringBuilder signature=new StringBuilder();for(byte b:hash)signature.append(String.format(Locale.ROOT,"%02x",b&255));
        return api("/x/player/wbi/playurl?"+query+"&w_rid="+signature);
    }
    static JSONObject inspect(String value)throws Exception {
        String source=resolve(value);URI uri=new URI(source);String identifier=uri.getPath().split("/")[2];
        String query=identifier.startsWith("BV")?"bvid="+identifier:"aid="+identifier.substring(2);
        JSONObject video=api("/x/web-interface/view?"+query);int part=1;
        if(uri.getRawQuery()!=null)for(String pair:uri.getRawQuery().split("&"))if(pair.startsWith("p="))part=Integer.parseInt(pair.substring(2));
        JSONArray pages=video.getJSONArray("pages");if(part<1||part>pages.length())throw new IOException("该视频没有第 "+part+" P");
        JSONObject page=pages.getJSONObject(part-1);String bvid=video.getString("bvid");long cid=page.getLong("cid");
        JSONObject play=play(bvid,cid);
        if(play.optJSONObject("dash")==null)throw new IOException("此视频未提供可公开下载的独立音轨");
        JSONArray audio=play.getJSONObject("dash").optJSONArray("audio");if(audio==null||audio.length()==0)throw new IOException("此视频未提供公开音轨");
        JSONArray formats=new JSONArray();
        for(int i=0;i<audio.length();i++){
            JSONObject track=audio.getJSONObject(i);String link=track.optString("baseUrl",track.optString("base_url"));if(link.startsWith("http://"))link="https://"+link.substring(7);
            URI remote=new URI(link);if(!"https".equals(remote.getScheme())||remote.getHost()==null||!AudioLink.mediaHost(remote.getHost())||remote.getUserInfo()!=null||(remote.getPort()!=-1&&remote.getPort()!=443))continue;
            JSONArray backups=track.optJSONArray("backupUrl");if(backups==null)backups=track.optJSONArray("backup_url");
            formats.put(new JSONObject().put("url",link).put("backupUrls",backups==null?new JSONArray():backups).put("format_id",String.valueOf(track.optInt("id"))).put("ext","m4a").put("protocol","https").put("vcodec","none").put("acodec",track.optString("codecs","mp4a.40.2")).put("abr",track.optLong("bandwidth")/1000d)
                .put("http_headers",new JSONObject().put("Referer",source).put("User-Agent",AGENT)));
        }
        if(formats.length()==0)throw new IOException("B 站音轨地址无效");
        double duration=play.optDouble("timelength",page.optDouble("duration")*1000)/1000d;
        JSONObject result=new JSONObject().put("id",bvid+"_p"+part).put("title",video.optString("title")+(pages.length()>1?" · "+page.optString("part"):""))
            .put("uploader",video.optJSONObject("owner")==null?"":video.getJSONObject("owner").optString("name")).put("description",video.optString("desc"))
            .put("thumbnail",video.optString("pic").replaceFirst("^http://","https://")).put("duration",duration).put("webpage_url",source)
            .put("extractor","AV7 Bilibili public audio").put("adapterRevision","wbi1").put("extractor_key","BiliBili").put("formats",formats)
            .put("http_headers",new JSONObject().put("Referer",source).put("User-Agent",AGENT));
        long bandwidth=0;for(int i=0;i<audio.length();i++)bandwidth=Math.max(bandwidth,audio.getJSONObject(i).optLong("bandwidth"));
        if(bandwidth>0&&duration>0)result.put("filesize_approx",Math.round(bandwidth*duration/8));
        return result;
    }
    static void download(JSONObject metadata,File destination,Consumer<String> progress)throws Exception {
        JSONArray formats=metadata.getJSONArray("formats");List<JSONObject> ordered=new ArrayList<>();for(int i=0;i<formats.length();i++)ordered.add(formats.getJSONObject(i));
        ordered.sort(Comparator.comparingDouble((JSONObject f)->f.optDouble("abr")).reversed());
        Exception last=null;long deadline=System.currentTimeMillis()+300000;int tried=0;
        for(JSONObject format:ordered){List<String> urls=new ArrayList<>();urls.add(format.getString("url"));JSONArray backups=format.optJSONArray("backupUrls");if(backups!=null)for(int i=0;i<backups.length();i++)urls.add(backups.optString(i));
            for(String candidate:urls){if(++tried>9||System.currentTimeMillis()>deadline)break;HttpURLConnection c=null;
                try{
                    String current=candidate.replaceFirst("^http://","https://");
                    for(int redirect=0;redirect<4;redirect++){
                        URI uri=new URI(current);if(!"https".equals(uri.getScheme())||uri.getHost()==null||!AudioLink.mediaHost(uri.getHost())||uri.getUserInfo()!=null||(uri.getPort()!=-1&&uri.getPort()!=443))throw new IOException("B 站音频地址无效");
                        PublicDns.resolve(uri.getHost());c=(HttpURLConnection)uri.toURL().openConnection(AppNetwork.proxy(uri.getHost()));c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(20000);
                        c.setRequestProperty("User-Agent",AGENT);c.setRequestProperty("Referer","https://www.bilibili.com/");c.setRequestProperty("Origin","https://www.bilibili.com");
                        c.setRequestProperty("Range","bytes=0-");
                        int code=c.getResponseCode();if(code>=300&&code<400){String location=c.getHeaderField("Location");if(location==null)throw new IOException("音轨重定向缺少地址");current=uri.resolve(location).toString();c.disconnect();c=null;continue;}
                        if(code!=200&&code!=206)throw new IOException("B 站音轨服务器返回 HTTP "+code+"（"+uri.getHost()+"）");
                        long size=c.getContentLengthLong();if(size>2L*1024*1024*1024)throw new IOException("音轨超过 2 GB");long total=0,next=0;
                        try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(destination)){byte[] buffer=new byte[65536];int count;
                            while((count=in.read(buffer))!=-1){if(System.currentTimeMillis()>deadline||Thread.currentThread().isInterrupted())throw new IOException("音轨下载超时");total+=count;if(total>2L*1024*1024*1024)throw new IOException("音轨超过 2 GB");out.write(buffer,0,count);
                                if(total>=next){progress.accept(size>0?"下载 B 站音轨 · "+Math.min(100,total*100/size)+"%":"下载 B 站音轨 · "+total/1048576+" MB");next=total+256*1024;}
                            }
                        }
                        if(total<=0||(size>0&&total!=size))throw new IOException("音轨下载不完整");return;
                    }throw new IOException("音轨重定向过多");
                }catch(Exception e){last=e;destination.delete();progress.accept("切换 B 站备用音频地址…");}
                finally{if(c!=null)c.disconnect();}
            }
        }
        throw new IOException("B 站音轨下载失败："+(last==null?"没有可用地址":last.getMessage()),last);
    }
}
