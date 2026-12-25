package app.echo.local;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Explicit full backup; restores merge, never replace the existing library. */
public final class BackupManager {
    private static final long MAX_TOTAL=8L*1024*1024*1024,MAX_FILE=2L*1024*1024*1024,MAX_JSON=16L*1024*1024;
    private BackupManager() {}
    public static void exportZip(Context context,Uri uri) throws Exception {
        LibraryStore store=new LibraryStore(context);List<JSONObject> songs=store.all();
        JSONObject data=new JSONObject().put("schema",1).put("songs",new JSONArray(songs));
        SharedPreferences prefs=context.getSharedPreferences("appearance",Context.MODE_PRIVATE);
        JSONObject settings=new JSONObject();Set<String> files=new LinkedHashSet<>();
        for(JSONObject song:songs)for(String key:new String[]{"file","cover","background"}){String name=song.optString(key);if(!name.isEmpty())files.add(name);}
        for(String key:new String[]{"theme","font","palette","globalBackground"})settings.put(key,prefs.getString(key,""));
        settings.put("size",prefs.getFloat("size",1f));settings.put("lyricSize",prefs.getFloat("lyricSize",18f));String background=prefs.getString("globalBackground","");if(!background.isEmpty())files.add(background);
        byte[] indexBytes=data.toString(2).getBytes(StandardCharsets.UTF_8),settingsBytes=settings.toString().getBytes(StandardCharsets.UTF_8);
        if(indexBytes.length>MAX_JSON||settingsBytes.length>MAX_JSON||files.size()+2>20000)throw new IOException("备份超过首版条目或索引限制");
        JSONArray collections=new MusicCollections(context).all();
        long total=indexBytes.length+settingsBytes.length+collections.toString().getBytes(StandardCharsets.UTF_8).length;
        for(String name:files){File file=store.file(name);if(!file.isFile())throw new IOException("缺少文件："+name);if(file.length()>MAX_FILE)throw new IOException("备份中的单文件超过 2 GB");total+=file.length();if(total>MAX_TOTAL)throw new IOException("备份超过首版 8 GB 限制");}
        OutputStream out=context.getContentResolver().openOutputStream(uri,"w");if(out==null)throw new IOException("无法创建备份文件");
        try(ZipOutputStream zip=new ZipOutputStream(out)){
            putText(zip,"library.json",data.toString(2));putText(zip,"appearance.json",settings.toString());putText(zip,"collections.json",collections.toString());
            for(String name:files){File file=store.file(name);if(!file.isFile())throw new IOException("缺少文件："+name);
                zip.putNextEntry(new ZipEntry("library/"+name));try(InputStream in=new FileInputStream(file)){Streams.copy(in,zip,MAX_FILE);}zip.closeEntry();}
        }
    }
    private static void putText(ZipOutputStream zip,String name,String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));zip.write(text.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
    }
    public static int restoreZip(Context context,Uri uri) throws Exception {
        LibraryStore store=new LibraryStore(context);File stage=new File(context.getFilesDir(),"restore-"+UUID.randomUUID());
        if(!stage.mkdirs())throw new IOException("无法创建恢复目录");List<File> created=new ArrayList<>();boolean committed=false;
        try {
            Set<String> entries=new HashSet<>();long total=0;int count=0;
            InputStream raw=context.getContentResolver().openInputStream(uri);if(raw==null)throw new IOException("无法读取备份");
            try(ZipInputStream zip=new ZipInputStream(raw)){
                ZipEntry entry;while((entry=zip.getNextEntry())!=null){String path=entry.getName();
                    if(++count>20000||entry.isDirectory()||!entries.add(path))throw new IOException("备份包含无效或重复条目");
                    boolean json=path.equals("library.json")||path.equals("appearance.json")||path.equals("collections.json");
                    if(!json&&!path.matches("library/[A-Za-z0-9][A-Za-z0-9._-]{0,150}"))throw new IOException("备份文件路径无效");
                    String name=json?path:path.substring(8);
                    if(!json&&(name.equals("library.json")||name.equals("appearance.json")||name.equals("collections.json")))throw new IOException("媒体文件名与备份索引冲突");
                    File target=new File(stage,name);
                    try(OutputStream out=new FileOutputStream(target)){total+=Streams.copy(zip,out,json?MAX_JSON:Math.min(MAX_FILE,MAX_TOTAL-total));}
                    if(total>MAX_TOTAL)throw new IOException("备份超过首版大小限制");zip.closeEntry();}
            }
            File index=new File(stage,"library.json");if(!index.isFile())throw new IOException("缺少音乐库索引");
            JSONObject data;try(InputStream in=new FileInputStream(index)){data=new JSONObject(new String(Streams.read(in,MAX_JSON),StandardCharsets.UTF_8));}
            if(data.getInt("schema")!=1)throw new IOException("不支持的备份版本");JSONArray rows=data.getJSONArray("songs");
            List<JSONObject> restored=new ArrayList<>();Set<String> hashes=new HashSet<>();for(JSONObject existing:store.all())hashes.add(existing.optString("hash"));
            Map<String,String> names=new HashMap<>();
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.getJSONObject(i);String hash=row.getString("hash");if(!hash.matches("[0-9a-f]{64}"))throw new IOException("无效音频校验值");
                File audio=staged(stage,row.getString("file"));if(!hash.equals(hash(audio)))throw new IOException("音频校验失败，请重新导出备份");
                if(!hashes.add(hash))continue;
                row.put("id",UUID.randomUUID().toString());
                for(String key:new String[]{"file","cover","background"}){String value=row.optString(key);if(!value.isEmpty())row.put(key,move(stage,store,value,names,created));}
                restored.add(row);
            }
            JSONObject appearance=new JSONObject();File settings=new File(stage,"appearance.json");
            if(!settings.isFile())throw new IOException("备份缺少外观设置");
            try(InputStream in=new FileInputStream(settings)){appearance=new JSONObject(new String(Streams.read(in,MAX_JSON),StandardCharsets.UTF_8));}
            String background=appearance.optString("globalBackground");if(!background.isEmpty())appearance.put("globalBackground",move(stage,store,background,names,created));
            JSONArray collections=new JSONArray();File groupsFile=new File(stage,"collections.json");
            if(groupsFile.isFile())try(InputStream in=new FileInputStream(groupsFile)){collections=new JSONArray(new String(Streams.read(in,1024*1024),StandardCharsets.UTF_8));}
            if(collections.length()>500)throw new IOException("备份分组数量过多");
            for(int i=0;i<collections.length();i++)MusicCollections.valid(collections.getJSONObject(i));
            int added=store.merge(restored);committed=true;
            new MusicCollections(context).merge(collections);
            SharedPreferences.Editor edit=context.getSharedPreferences("appearance",Context.MODE_PRIVATE).edit();
            if(Arrays.asList("system","light","dark").contains(appearance.optString("theme")))edit.putString("theme",appearance.getString("theme"));
            if(Arrays.asList("system","sans","serif").contains(appearance.optString("font")))edit.putString("font",appearance.getString("font"));
            if(Arrays.asList("forest","ocean","rose").contains(appearance.optString("palette")))edit.putString("palette",appearance.getString("palette"));
            double scale=appearance.optDouble("size",1),lyric=appearance.optDouble("lyricSize",18);
            edit.putFloat("size",Double.isFinite(scale)?Math.max(.85f,Math.min(1.3f,(float)scale)):1f);
            edit.putFloat("lyricSize",Double.isFinite(lyric)?Math.max(14f,Math.min(30f,(float)lyric)):18f);
            edit.putString("globalBackground",appearance.optString("globalBackground"));edit.apply();
            // Another import may have added an identical hash during staging. Remove
            // only files created by this restore that have no library/background reference.
            Set<String> used=new HashSet<>();used.add(appearance.optString("globalBackground"));
            for(JSONObject song:store.all())for(String key:new String[]{"file","cover","background"})used.add(song.optString(key));
            for(File file:created)if(!used.contains(file.getName()))file.delete();
            return added;
        } finally {
            if(!committed)for(File file:created)file.delete();
            File[] files=stage.listFiles();if(files!=null)for(File file:files)file.delete();stage.delete();
        }
    }
    private static File staged(File stage,String name) throws IOException {
        if(name==null||!name.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,150}"))throw new IOException("无效备份文件名");
        File file=new File(stage,name);if(!file.isFile())throw new IOException("备份缺少文件："+name);return file;
    }
    private static String move(File stage,LibraryStore store,String old,Map<String,String> names,List<File> created) throws IOException {
        if(names.containsKey(old))return names.get(old);File source=staged(stage,old);String suffix=old.substring(old.lastIndexOf('.')+1);
        if(!suffix.matches("[A-Za-z0-9]{1,12}"))suffix="bin";
        String name=UUID.randomUUID()+"."+suffix;File destination=store.file(name);
        try(InputStream in=new FileInputStream(source);OutputStream out=new FileOutputStream(destination)){Streams.copy(in,out,MAX_FILE);}catch(IOException e){destination.delete();throw e;}
        created.add(destination);names.put(old,name);return name;
    }
    private static String hash(File file) throws Exception {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(file)){byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1)digest.update(buffer,0,n);}
        StringBuilder result=new StringBuilder();for(byte b:digest.digest())result.append(String.format("%02x",b&255));return result.toString();
    }
}
