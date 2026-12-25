package app.echo.local;

import android.content.Context;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Official, checksum-verified tool updates through the same scoped network as imports. */
final class DownloadToolUpdate {
    static String update(Context context) throws Exception {
        com.yausername.youtubedl_android.YoutubeDL.getInstance().init(context);
        JSONObject release = new JSONObject(new String(WebEvidence.bytes("https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest", 1024*1024), StandardCharsets.UTF_8));
        String tag=release.getString("tag_name");
        if(!tag.matches("[0-9]{4}\\.[0-9]{2}\\.[0-9]{2}"))throw new IOException("官方发布版本无效");
        String url="https://github.com/yt-dlp/yt-dlp/releases/download/"+tag+"/yt-dlp";
        JSONArray assets=release.getJSONArray("assets");String digest="";
        for(int i=0;i<assets.length();i++){JSONObject asset=assets.getJSONObject(i);if(asset.optString("name").equals("yt-dlp")){if(!url.equals(asset.getString("browser_download_url")))throw new IOException("官方资源地址不匹配");digest=asset.optString("digest");break;}}
        if(!digest.matches("sha256:[a-f0-9]{64}")){
            String sums=new String(WebEvidence.bytes("https://github.com/yt-dlp/yt-dlp/releases/download/"+tag+"/SHA2-256SUMS",128*1024),StandardCharsets.UTF_8);
            for(String line:sums.split("\\r?\\n")){String[] pair=line.trim().split("\\s+",2);if(pair.length==2&&pair[1].replaceFirst("^\\*", "").equals("yt-dlp")&&pair[0].matches("[a-f0-9]{64}")){digest="sha256:"+pair[0];break;}}
        }
        if(!digest.matches("sha256:[a-f0-9]{64}"))throw new IOException("官方资源缺少 SHA-256 校验值，旧版本已保留");
        byte[] bytes=WebEvidence.bytes(url,10*1024*1024);
        StringBuilder actual=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))actual.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        if(!digest.equals("sha256:"+actual))throw new IOException("下载校验失败，旧版本已保留");
        File directory=new File(context.getNoBackupFilesDir(),"youtubedl-android/yt-dlp");if(!directory.isDirectory())throw new IOException("下载运行库尚未初始化");
        AtomicFile target=new AtomicFile(new File(directory,"yt-dlp"));FileOutputStream out=null;
        try{out=target.startWrite();out.write(bytes);target.finishWrite(out);}catch(Exception e){if(out!=null)target.failWrite(out);throw e;}
        context.getSharedPreferences("download_tool",Context.MODE_PRIVATE).edit().putString("version",tag).apply();
        return tag;
    }
}
