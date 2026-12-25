package app.echo.local;

import java.io.IOException;
import java.net.*;
import java.util.*;
import java.util.regex.*;

/** Platform-specific share link parsing. Input is always data, never command options. */
final class AudioLink {
    private static final Pattern URL=Pattern.compile("https?://[^\\s\\p{Z}<>\\\"\\[\\]()【】（）]+",Pattern.CASE_INSENSITIVE);
    final String url,platform;
    private AudioLink(String url,String platform){this.url=url;this.platform=platform;}
    String label(){return platform.equals("youtube")?"YouTube":platform.equals("bilibili")?"B 站":"SoundCloud";}
    static AudioLink parse(String input)throws IOException {
        if(input==null||input.trim().isEmpty())throw new IOException("请粘贴 SoundCloud、YouTube 或 B 站的曲目/视频链接");
        Matcher matcher=URL.matcher(input.replace("&amp;","&").replace("\\&","&").replace("\u200b","").replace("\ufeff",""));
        LinkedHashMap<String,AudioLink> accepted=new LinkedHashMap<>();String error="没有找到支持的链接，请使用 SoundCloud、YouTube 或 B 站的曲目/视频页";
        while(matcher.find())try{
            String text=matcher.group().replaceAll("[。，；！!?、：]+$","");URI uri=new URI(text);String host=uri.getHost();
            if(host==null)continue;host=host.toLowerCase(Locale.ROOT);
            if(uri.getUserInfo()!=null||uri.getPort()!=-1)throw new IOException("链接不能包含账号信息或自定义端口");
            String path=uri.getPath();if(path==null)path="";
            AudioLink found=null;
            if(Arrays.asList("soundcloud.com","www.soundcloud.com","m.soundcloud.com","on.soundcloud.com").contains(host))found=new AudioLink(SoundCloudLink.parse(text),"soundcloud");
            else if(Arrays.asList("youtube.com","www.youtube.com","m.youtube.com","music.youtube.com","youtu.be","www.youtu.be").contains(host)){
                String id="";
                if(host.endsWith("youtu.be"))id=path.replaceFirst("^/","");
                else if(path.equals("/watch"))id=query(uri,"v");
                else {Matcher video=Pattern.compile("^/(?:shorts|embed|live)/([A-Za-z0-9_-]{11})/?$").matcher(path);if(video.matches())id=video.group(1);}
                if(!id.matches("[A-Za-z0-9_-]{11}"))throw new IOException("请使用 YouTube 单个视频链接，暂不导入频道或整个播放列表");
                found=new AudioLink("https://www.youtube.com/watch?v="+id,"youtube");
            }else if(Arrays.asList("bilibili.com","www.bilibili.com","m.bilibili.com","b23.tv","www.b23.tv").contains(host)){
                if(host.endsWith("b23.tv")){
                    if(!path.matches("/[A-Za-z0-9]+/?"))throw new IOException("B 站短链接不完整");
                    found=new AudioLink("https://b23.tv"+path,"bilibili");
                }else{
                    Matcher video=Pattern.compile("^/video/(BV[A-Za-z0-9]{10}|av[0-9]+)/*$",Pattern.CASE_INSENSITIVE).matcher(path);
                    if(!video.matches())throw new IOException("请使用 B 站 BV/av 视频页或 b23.tv 分享链接，暂不支持主页、番剧或直播");
                    String part=query(uri,"p");if(!part.isEmpty()&&!part.matches("[1-9][0-9]{0,3}"))throw new IOException("B 站分 P 参数无效");
                    found=new AudioLink("https://www.bilibili.com/video/"+video.group(1)+"/"+(part.isEmpty()?"":"?p="+part),"bilibili");
                }
            }
            if(found!=null)accepted.put(found.url,found);
        }catch(Exception e){error=e instanceof IOException?e.getMessage():"链接格式无效，请重新复制分享链接";}
        if(accepted.isEmpty())throw new IOException(error);if(accepted.size()>1)throw new IOException("检测到多个不同视频链接，请每次导入一个");return accepted.values().iterator().next();
    }
    static String query(URI uri,String key)throws Exception {String query=uri.getRawQuery();if(query==null)return "";for(String pair:query.split("&")){String[] item=pair.split("=",2);if(URLDecoder.decode(item[0],"UTF-8").equals(key))return item.length==2?URLDecoder.decode(item[1],"UTF-8"):"";}return "";}
    static boolean mediaHost(String host){
        if(host.toLowerCase(Locale.ROOT).matches("upos-[a-z0-9-]+\\.akamaized\\.net"))return true;
        String h=host.toLowerCase(Locale.ROOT);for(String root:new String[]{"soundcloud.com","sndcdn.com","soundcloud.cloud","youtube.com","youtu.be","googlevideo.com","ytimg.com","ggpht.com","youtube-nocookie.com","google.com","googleapis.com","bilibili.com","b23.tv","bilivideo.com","bilivideo.cn","bilivideo.net","hdslb.com","biliapi.net","biliapi.com"})if(h.equals(root)||h.endsWith("."+root))return true;return false;
    }
}
