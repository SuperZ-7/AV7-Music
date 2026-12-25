package app.echo.local;

import android.content.Context;
import android.net.Uri;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import com.yausername.ffmpeg.FFmpeg;
import org.json.*;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Fixed three-platform audio adapter; neither the URL nor model output is shell code. */
public final class LinkAudioTool {
    private final Context context;
    public LinkAudioTool(Context context){this.context=context.getApplicationContext();AppNetwork.configure(context);}
    public static String validate(String value) throws Exception {
        return AudioLink.parse(value).url;
    }
    private void init() throws Exception {YoutubeDL.getInstance().init(context);BundledTool.install(context);FFmpeg.getInstance().init(context);}
    private File infoFile(String url) throws Exception {
        byte[] hash=java.security.MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));StringBuilder name=new StringBuilder("link-info-");
        for(byte b:hash)name.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return new File(context.getCacheDir(),name+".json");
    }
    private JSONObject cached(String url) {
        try(InputStream in=new FileInputStream(infoFile(url))){JSONObject wrapper=new JSONObject(new String(Streams.read(in,4*1024*1024),StandardCharsets.UTF_8));
            if(url.equals(wrapper.optString("source"))&&System.currentTimeMillis()-wrapper.optLong("fetchedAt")<600000)return wrapper.getJSONObject("info");
        }catch(Exception ignored){}return null;
    }
    private void cache(String url,JSONObject info) {
        try{
            File[] old=context.getCacheDir().listFiles((dir,name)->name.matches("link-info-[a-f0-9]{64}\\.json"));
            if(old!=null&&old.length>=8){java.util.Arrays.sort(old,java.util.Comparator.comparingLong(File::lastModified));for(int i=0;i<=old.length-8;i++)old[i].delete();}
            byte[] data=new JSONObject().put("source",url).put("fetchedAt",System.currentTimeMillis()).put("info",info).toString().getBytes(StandardCharsets.UTF_8);
            if(data.length<=4*1024*1024)try(OutputStream out=new FileOutputStream(infoFile(url))){out.write(data);}
        }catch(Exception ignored){}
    }
    private com.yausername.youtubedl_android.YoutubeDLResponse execute(YoutubeDLRequest request,int seconds,Consumer<String> progress,String platform) throws Exception {
        File login=platform.equals("youtube")?new YoutubeLogin(context).temporary():null;
        if(login!=null)request.addOption("--cookies",login.getAbsolutePath());
        String id="echo-link-"+UUID.randomUUID();AtomicBoolean expired=new AtomicBoolean();
        ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
        timer.schedule(()->{expired.set(true);YoutubeDL.getInstance().destroyProcessById(id);},seconds,TimeUnit.SECONDS);
        try {
            return YoutubeDL.getInstance().execute(request,id,(percent,eta,line)->{if(progress!=null)progress.accept("下载音轨 · "+Math.round(percent)+"%");return kotlin.Unit.INSTANCE;});
        }catch(Exception e){if(expired.get())throw new IOException("任务总等待时间已超过上限");throw e;}
        finally{timer.shutdownNow();if(login!=null)login.delete();}
    }
    private static String failureReason(Exception e) {
        String message=String.valueOf(e.getMessage()).toLowerCase(java.util.Locale.ROOT);
        if(message.contains("sign in")||message.contains("login")||message.contains("not a bot")||message.contains("cookies"))return "网站要求登录或验证，当前只支持公开可访问的视频";
        if(message.contains("drm")||message.contains("members-only")||message.contains("private video"))return "视频需要额外授权或不可公开访问";
        if(message.contains("js runtime")||message.contains("challenge solving"))return "YouTube 脚本组件需更新，请更新下载工具后重试";
        if(message.contains("permission denied"))return "下载组件执行权限受限";
        if(message.contains("no module named")||message.contains("can't open file")||message.contains("no such file"))return "下载组件文件缺失";
        if(message.contains("certificate")||message.contains("ssl")||message.contains("tls"))return "HTTPS 证书或连接验证失败";
        if(message.contains("name or service not known")||message.contains("resolve")||message.contains("getaddrinfo"))return "域名解析失败";
        if(message.contains("timed out")||message.contains("timeout"))return "连接超时";
        if(message.contains("总等待时间"))return "任务等待超时";
        if(message.contains("http error 403"))return "网站拒绝访问（HTTP 403）";
        if(message.contains("http error 412"))return "网站拒绝当前网络连接（HTTP 412），可能是代理出口或网站验证限制";
        if(message.contains("http error 429"))return "网站限制请求（HTTP 429）";
        if(message.contains("requested format"))return "当前音轨格式不可用";
        if(message.contains("unsupported url"))return "下载组件不支持此链接";
        if(message.contains("unable to download"))return "无法获取网站资料";
        return "提取器执行未完成";
    }
    private YoutubeDLRequest request(String url) throws Exception {
        YoutubeDLRequest r=new YoutubeDLRequest(validate(url));
        r.addOption("--no-playlist");r.addOption("--no-cache-dir");r.addOption("--ignore-config");
        r.addOption("--force-ipv4");
        r.addOption("--proxy",AppNetwork.audioProxy());
        r.addOption("--socket-timeout",45);r.addOption("--retries",1);r.addOption("--extractor-retries",1);
        AudioLink link=AudioLink.parse(url);
        r.addOption("-f",link.platform.equals("soundcloud")?"bestaudio[protocol=http]/bestaudio":"bestaudio/best");
        if(link.platform.equals("youtube"))r.addOption("--js-runtimes","quickjs:"+new File(context.getApplicationInfo().nativeLibraryDir,"libqjs.so").getAbsolutePath());
        return r;
    }
    public JSONObject inspect(String url) throws Exception {
        AudioLink link=AudioLink.parse(url);
        init();YoutubeDLRequest r=request(url);r.addOption("--skip-download");r.addOption("--dump-single-json");
        JSONObject raw=cached(validate(url));
        if(raw!=null&&link.platform.equals("bilibili")&&!"wbi1".equals(raw.optString("adapterRevision")))raw=null;
        if(raw==null&&link.platform.equals("bilibili")){raw=BilibiliAudio.inspect(url);cache(validate(url),raw);}
        if(raw==null){
            String out;
            try{out=execute(r,120,null,link.platform).getOut();}catch(Exception e){throw new IOException(link.label()+" 解析失败："+failureReason(e)+"。请检查 AV7 网络或更新下载工具",e);}
            if(out.length()>4*1024*1024)throw new IOException("曲目资料过大");raw=new JSONObject(out);
            cache(validate(url),raw);
        }
        if("playlist".equals(raw.optString("_type")))throw new IOException("暂不支持歌单");
        String availability=raw.optString("availability");
        if(availability.equals("premium_only")||availability.equals("subscriber_only")||availability.equals("needs_auth"))throw new IOException("曲目需要额外授权，当前工具不支持");
        JSONObject data=new JSONObject();
        String[] fields={"id","title","uploader","artist","album","description","thumbnail","webpage_url","upload_date","duration","chapters","filesize","filesize_approx","format","ext"};
        for(String field:fields)if(raw.has(field)&&!raw.isNull(field))data.put(field,raw.get(field));
        data.put("sourceUrl",validate(url)).put("platform",link.platform).put("platformLabel",link.label()).put("tool",link.platform.equals("bilibili")?"B 站公开音轨接口":"yt-dlp · "+link.label());return data;
    }
    public JSONObject download(JSONObject info,Consumer<String> progress) throws Exception {
        LibraryStore library=new LibraryStore(context);String trackId=info.optString("id");AudioLink link=AudioLink.parse(info.getString("sourceUrl"));
        if(!trackId.isEmpty())for(JSONObject existing:library.all())if((link.platform.equals(existing.optString("sourcePlatform"))&&trackId.equals(existing.optString("sourceTrackId")))||(link.platform.equals("soundcloud")&&trackId.equals(existing.optString("soundCloudTrackId"))))return existing;
        init();File dir=new File(context.getCacheDir(),"link-"+UUID.randomUUID());
        if(!dir.mkdir())throw new IOException("无法创建下载目录");
        try{
            YoutubeDLRequest r=request(info.getString("sourceUrl"));
            JSONObject resolved=cached(info.getString("sourceUrl"));
            if(resolved!=null){
                File prepared=new File(dir,"resolved.json");try(OutputStream out=new FileOutputStream(prepared)){out.write(resolved.toString().getBytes(StandardCharsets.UTF_8));}
                r.addOption("--load-info-json",prepared.getAbsolutePath());
            }
            r.addOption("--extract-audio");r.addOption("--audio-format","best");
            r.addOption("--max-filesize","2G");r.addOption("--no-mtime");r.addOption("--newline");
            r.addOption("--abort-on-unavailable-fragments");
            r.addOption("-o",new File(dir,"audio.%(ext)s").getAbsolutePath());
            progress.accept("正在下载 "+link.label()+" 音轨…");
            try{if(link.platform.equals("bilibili")){if(resolved==null)resolved=BilibiliAudio.inspect(info.getString("sourceUrl"));BilibiliAudio.download(resolved,new File(dir,"audio.m4a"),progress);}else execute(r,1800,progress,link.platform);}
            catch(Exception e){throw new IOException("音轨下载失败："+failureReason(e)+"。已保留音乐库，可检查网络或更新工具后重试",e);}
            File media=null;File[] files=dir.listFiles();
            if(files!=null)for(File f:files)if(f.isFile()&&f.getName().matches("audio\\.(mp3|m4a|aac|ogg|opus|wav|flac|mp4)")){media=f;break;}
            if(media==null)throw new IOException("工具没有输出可导入的音频");
            progress.accept("正在导入本地音乐库…");
            LibraryStore store=new LibraryStore(context);JSONObject song;
            try{song=new MediaImporter(context).importMedia(Uri.fromFile(media));}
            catch(IOException e){
                if(!"该音频文件已在音乐库中".equals(e.getMessage()))throw e;
                String hash=MediaImporter.hash(media);for(JSONObject existing:store.all())if(hash.equals(existing.optString("hash")))return existing;
                throw e;
            }
            JSONObject patch=new JSONObject().put("title",info.optString("title",song.optString("title")))
                .put("artist",info.optString("artist","未知艺术家")).put("sourceUploader",info.optString("uploader"))
                .put("album",info.optString("album")).put("sourceUrl",info.getString("sourceUrl"))
                .put("sourcePlatform",link.platform).put("sourceTrackId",trackId)
                .put("sourceName",info.optString("tool",link.label())).put("sourceDescription",info.optString("description"))
                .put("importTool",info.optString("tool","yt-dlp · "+link.label()));
            if(link.platform.equals("soundcloud"))patch.put("soundCloudTrackId",trackId);
            String description=info.optString("description");if(description.length()>40000)patch.put("sourceDescription",description.substring(0,40000));
            String thumbnail=info.optString("thumbnail");
            if(!thumbnail.isEmpty())try {
                byte[] image=WebEvidence.bytes(thumbnail,10*1024*1024);
                File temp=new File(dir,"cover.jpg");try(OutputStream output=new FileOutputStream(temp)){output.write(image);}
                patch.put("cover",new MediaImporter(context).importImage(Uri.fromFile(temp)));
            }catch(Exception ignored){patch.put("coverStatus","封面未下载，可在编辑资料中手动更换");}
            JSONArray chapters=info.optJSONArray("chapters");
            if(chapters!=null&&chapters.length()>0)try{JSONArray tracks=new JSONArray();
                for(int i=0;i<chapters.length();i++){JSONObject c=chapters.optJSONObject(i);if(c!=null)tracks.put(new JSONObject().put("title",c.optString("title")).put("artist","").put("startMs",Math.round(c.optDouble("start_time",0)*1000)).put("endMs",Math.round(c.optDouble("end_time",song.optLong("durationMs")/1000d)*1000)).put("timingSource",info.getString("sourceUrl")).put("timingStatus","上传者分段，尚未逐段音频校准"));}
                patch.put("mixTracks",TimelineReview.validate(tracks,song.optLong("durationMs")));
            }catch(Exception ignored){patch.put("mixTimingNote","来源章节无法匹配音轨时长，可粘贴曲目表或手动添加时间点");}
            store.patch(song.getString("id"),patch);
            MixPreset.apply(context,store);return store.find(song.getString("id"));
        }finally{File[] files=dir.listFiles();if(files!=null)for(File f:files)if(f.isFile())f.delete();dir.delete();}
    }
}
