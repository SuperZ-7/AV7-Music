package app.echo.local;

import android.content.Context;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Small-library schema. All writes use AtomicFile and a process-wide lock. */
public final class LibraryStore {
    private static final Object LOCK = new Object();
    private final Context context;
    public LibraryStore(Context context) { this.context = context.getApplicationContext(); }
    public File root() { return new File(context.getFilesDir(), "library"); }
    public File file(String name) throws IOException {
        if (name == null || !name.matches("[A-Za-z0-9._-]+") || name.equals(".") || name.equals("..")) throw new IOException("无效文件名");
        File root = root(); if (!root.exists() && !root.mkdirs()) throw new IOException("无法创建音乐目录");
        return new File(root, name);
    }
    private AtomicFile index() { return new AtomicFile(new File(context.getFilesDir(), "library.json")); }
    public List<JSONObject> all() throws IOException {
        synchronized (LOCK) { return read(); }
    }
    private List<JSONObject> read() throws IOException {
        List<JSONObject> result = new ArrayList<>();
        try (InputStream input = index().openRead()) {
            JSONObject data = new JSONObject(new String(Streams.read(input, 16L * 1024 * 1024), StandardCharsets.UTF_8));
            if (data.getInt("schema") != 1) throw new IOException("不支持的音乐库版本");
            JSONArray songs = data.getJSONArray("songs");
            for (int i = 0; i < songs.length(); i++) result.add(songs.getJSONObject(i));
        } catch (FileNotFoundException e) {
            File base=index().getBaseFile();
            if(!base.exists()&&!new File(base.getPath()+".bak").exists())return result;
            throw new IOException("无法读取音乐库",e);
        } catch (JSONException e) { throw new IOException("音乐库损坏，请从备份恢复", e); }
        return result;
    }
    private void write(List<JSONObject> songs) throws IOException {
        AtomicFile target = index(); FileOutputStream output = null;
        try {
            JSONObject data = new JSONObject().put("schema", 1).put("songs", new JSONArray(songs));
            byte[] bytes=data.toString(2).getBytes(StandardCharsets.UTF_8);
            if(bytes.length>16L*1024*1024)throw new IOException("资料库超过首版 16 MB 上限，请减少歌词/在线资料或等待数据库版本升级");
            output = target.startWrite(); output.write(bytes); target.finishWrite(output);
        } catch (Exception e) { if (output != null) target.failWrite(output); throw new IOException("音乐库保存失败", e); }
    }
    public JSONObject find(String id) throws IOException {
        for (JSONObject item : all()) if (item.optString("id").equals(id)) return item;
        return null;
    }
    public void add(JSONObject song) throws IOException {
        synchronized (LOCK) {
            List<JSONObject> songs = read();
            for (JSONObject item : songs) if (item.optString("hash").equals(song.optString("hash"))) throw new IOException("该音频文件已在音乐库中");
            songs.add(song); write(songs);
        }
    }
    public void patch(String id, JSONObject changes) throws IOException {
        synchronized (LOCK) {
            List<JSONObject> songs = read(); boolean found = false;
            try {
                for (JSONObject song : songs) if (song.optString("id").equals(id)) {
                    for (Iterator<String> it = changes.keys(); it.hasNext();) { String key = it.next(); song.put(key, changes.get(key)); }
                    found = true; break;
                }
            } catch (JSONException e) { throw new IOException(e); }
            if (!found) throw new IOException("歌曲不存在"); write(songs);
        }
    }
    /** Remove only this record and unshared files inside the private library directory. */
    public boolean remove(String id) throws IOException {
        synchronized (LOCK) {
            List<JSONObject> songs=read();JSONObject removed=null;
            for(Iterator<JSONObject> it=songs.iterator();it.hasNext();){JSONObject row=it.next();if(row.optString("id").equals(id)){removed=row;it.remove();break;}}
            if(removed==null)throw new IOException("歌曲已不存在");
            Set<String> retained=new HashSet<>();
            retained.add(context.getSharedPreferences("appearance",Context.MODE_PRIVATE).getString("globalBackground",""));
            for(JSONObject row:songs)for(String field:new String[]{"file","cover","background"})retained.add(row.optString(field));
            Set<File> targets=new HashSet<>();File directory=root().getCanonicalFile();
            for(String field:new String[]{"file","cover","background"}){
                String name=removed.optString(field);if(name.isEmpty()||retained.contains(name))continue;
                File target=file(name).getCanonicalFile();
                if(!directory.equals(target.getParentFile()))throw new IOException("文件位置无效，未删除歌曲");
                targets.add(target);
            }
            write(songs);boolean clean=true;
            for(File target:targets)if(target.exists()&&!target.delete())clean=false;
            return clean;
        }
    }
    public void record(String id, long milliseconds, boolean newPlay) throws IOException {
        synchronized (LOCK) {
            JSONObject song = find(id); if (song == null) return;
            try {
                long now = System.currentTimeMillis();
                JSONObject days = song.optJSONObject("listeningByDay");
                if (days == null) days = new JSONObject();
                ListeningDays.add(days, Math.max(0, milliseconds), now, java.time.ZoneId.systemDefault());
                patch(id, new JSONObject().put("listeningMs", song.optLong("listeningMs") + Math.max(0, milliseconds))
                    .put("listeningByDay", days).put("plays", song.optInt("plays") + (newPlay ? 1 : 0)).put("lastPlayed", now));
            }
            catch (JSONException e) { throw new IOException(e); }
        }
    }
    /** Add restored records in one atomic commit; existing audio hashes keep their data. */
    public int merge(List<JSONObject> restored) throws IOException {
        synchronized (LOCK) {
            List<JSONObject> songs=read(); Set<String> hashes=new HashSet<>();
            for(JSONObject song:songs)hashes.add(song.optString("hash"));
            int added=0;
            for(JSONObject song:restored)if(hashes.add(song.optString("hash"))){songs.add(song);added++;}
            write(songs);return added;
        }
    }
}
