package app.echo.local;

import android.content.Context;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Optional pinned override. Otherwise use the runtime supplied by the Android dependency. */
final class BundledTool {
    static synchronized void install(Context context)throws Exception {
        String[] files = context.getAssets().list("download-tool");
        if (files == null || !java.util.Arrays.asList(files).contains("yt-dlp")) return;
        JSONObject manifest;try(InputStream in=context.getAssets().open("download-tool/release.json")){manifest=new JSONObject(new String(Streams.read(in,4096),StandardCharsets.UTF_8));}
        String version=manifest.getString("tag");android.content.SharedPreferences prefs=context.getSharedPreferences("download_tool",Context.MODE_PRIVATE);
        if(version.equals(prefs.getString("bundle","")))return;
        String active=prefs.getString("version","");
        if(active.compareTo(version)>0){prefs.edit().putString("bundle",version).apply();return;}
        byte[] bytes;try(InputStream in=context.getAssets().open("download-tool/yt-dlp")){bytes=Streams.read(in,10*1024*1024);}
        StringBuilder digest=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))digest.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        if(!manifest.getString("digest").equals("sha256:"+digest))throw new IOException("内置下载工具校验失败");
        File directory=new File(context.getNoBackupFilesDir(),"youtubedl-android/yt-dlp");if(!directory.isDirectory())throw new IOException("下载运行库尚未初始化");
        AtomicFile target=new AtomicFile(new File(directory,"yt-dlp"));FileOutputStream out=null;
        try{out=target.startWrite();out.write(bytes);target.finishWrite(out);}catch(Exception e){if(out!=null)target.failWrite(out);throw e;}
        prefs.edit().putString("version",version).putString("bundle",version).apply();
    }
}
