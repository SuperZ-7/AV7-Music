package app.echo.local;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import androidx.core.content.FileProvider;
import org.json.JSONObject;
import java.io.*;
import java.util.UUID;

/** Copies one chosen audio into a dedicated cache; never exposes the library or credentials. */
final class MusicSharing {
    static File prepare(Context context,String songId)throws Exception {
        LibraryStore store=new LibraryStore(context);JSONObject song=store.find(songId);
        if(song==null)throw new IOException("歌曲已不存在，请刷新音乐库");
        File source=store.file(song.getString("file")).getCanonicalFile();
        if(!store.root().getCanonicalFile().equals(source.getParentFile())||!source.isFile())throw new IOException("音频文件不存在或位置无效");
        File folder=new File(context.getCacheDir(),"share-audio");if(!folder.exists()&&!folder.mkdirs())throw new IOException("无法准备分享目录");
        cleanOld(folder);
        String extension=AudioContainer.extension(source,song.optString("sourceName",source.getName()));
        if(extension.isEmpty())throw new IOException("无法识别音频文件格式，请重新导入原音频后分享");
        String title=song.optString("title","音乐").replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|]","_").trim();
        if(title.length()>80)title=title.substring(0,80);if(title.isEmpty()||title.equals(".")||title.equals(".."))title="音乐";
        File task=new File(folder,UUID.randomUUID().toString());if(!task.mkdir())throw new IOException("无法创建分享文件");
        File target=new File(task,title+"."+extension);
        try(InputStream in=new FileInputStream(source);FileOutputStream out=new FileOutputStream(target)){
            Streams.copy(in,out,2L*1024*1024*1024);out.getFD().sync();
        }catch(Exception e){target.delete();task.delete();throw e;}
        return target;
    }
    static Intent intent(Context context,File file)throws Exception {
        File base=new File(context.getCacheDir(),"share-audio").getCanonicalFile(),actual=file.getCanonicalFile();
        File parent=actual.getParentFile();
        if(parent==null||!base.equals(parent.getParentFile())||!parent.getName().matches("[0-9a-f-]{36}")||!actual.isFile())throw new IOException("分享文件位置无效");
        Uri uri=FileProvider.getUriForFile(context,context.getPackageName()+".sharing",actual);
        // Send as a file so WeChat offers an attachment rather than requiring audio playback support.
        Intent share=new Intent(Intent.ACTION_SEND).setType("application/octet-stream")
            .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        share.setClipData(android.content.ClipData.newRawUri("AV7 音乐文件",uri));return share;
    }
    private static void cleanOld(File base)throws IOException {
        File[] tasks=base.listFiles();if(tasks==null)return;long cutoff=System.currentTimeMillis()-48L*60*60*1000;
        for(File task:tasks){
            if(!task.isDirectory()||task.lastModified()>=cutoff||!task.getName().matches("[0-9a-f-]{36}")||!base.getCanonicalFile().equals(task.getCanonicalFile().getParentFile()))continue;
            File[] files=task.listFiles();if(files!=null)for(File file:files)if(file.isFile()&&task.getCanonicalFile().equals(file.getCanonicalFile().getParentFile()))file.delete();
            task.delete();
        }
    }
}
