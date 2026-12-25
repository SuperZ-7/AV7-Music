package app.echo.local;

import android.content.Context;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Organizes existing music by stable audio hashes; groups never move or delete audio. */
final class MusicCollections {
    private static final Object LOCK=new Object();private final AtomicFile file;
    MusicCollections(Context context){this(context,"collections.json");}
    MusicCollections(Context context,String name){file=new AtomicFile(new File(context.getFilesDir(),name));}
    JSONArray all()throws Exception{synchronized(LOCK){try(InputStream in=file.openRead()){return new JSONArray(new String(Streams.read(in,1024*1024),StandardCharsets.UTF_8));}catch(FileNotFoundException e){if(!file.getBaseFile().exists())return new JSONArray();throw e;}}}
    private void write(JSONArray groups)throws Exception{
        byte[] bytes=groups.toString().getBytes(StandardCharsets.UTF_8);if(bytes.length>1024*1024||groups.length()>500)throw new IOException("分组超过当前容量限制");FileOutputStream output=null;
        try{output=file.startWrite();output.write(bytes);file.finishWrite(output);}catch(Exception e){if(output!=null)file.failWrite(output);throw e;}
    }
    static JSONObject valid(JSONObject group)throws Exception {
        String name=group.optString("name").trim(),kind=group.optString("kind");if(name.isEmpty()||name.length()>80||!(kind.equals("playlist")||kind.equals("album")))throw new IOException("请填写 80 字以内的分组名称");
        LinkedHashSet<String> unique=new LinkedHashSet<>();JSONArray hashes=group.optJSONArray("hashes");if(hashes!=null)for(int i=0;i<hashes.length();i++){String hash=hashes.getString(i);if(!hash.matches("[a-f0-9]{64}"))throw new IOException("分组歌曲标识无效");unique.add(hash);}
        if(unique.size()>5000)throw new IOException("单个分组最多 5000 首音乐");String id=group.optString("id");if(!id.matches("[a-f0-9-]{36}"))throw new IOException("分组编号无效");
        return new JSONObject().put("id",id).put("name",name).put("kind",kind).put("hashes",new JSONArray(unique));
    }
    String save(String id,String name,String kind,JSONArray hashes)throws Exception {synchronized(LOCK){if(id==null||id.isEmpty())id=UUID.randomUUID().toString();JSONObject group=valid(new JSONObject().put("id",id).put("name",name).put("kind",kind).put("hashes",hashes));JSONArray all=all(),next=new JSONArray();boolean replaced=false;for(int i=0;i<all.length();i++){JSONObject row=all.getJSONObject(i);if(row.optString("id").equals(id)){next.put(group);replaced=true;}else next.put(row);}if(!replaced)next.put(group);write(next);return id;}}
    JSONObject find(String id)throws Exception{JSONArray groups=all();for(int i=0;i<groups.length();i++)if(groups.getJSONObject(i).optString("id").equals(id))return groups.getJSONObject(i);return null;}
    void remove(String id)throws Exception{synchronized(LOCK){JSONArray next=new JSONArray(),all=all();for(int i=0;i<all.length();i++)if(!all.getJSONObject(i).optString("id").equals(id))next.put(all.getJSONObject(i));write(next);}}
    void removeHash(String hash)throws Exception{synchronized(LOCK){JSONArray groups=all();boolean changed=false;for(int i=0;i<groups.length();i++){JSONObject group=groups.getJSONObject(i);JSONArray current=group.getJSONArray("hashes"),next=new JSONArray();for(int j=0;j<current.length();j++){if(hash.equals(current.optString(j)))changed=true;else next.put(current.get(j));}group.put("hashes",next);}if(changed)write(groups);}}
    void merge(JSONArray restored)throws Exception{synchronized(LOCK){JSONArray groups=all();for(int i=0;i<restored.length();i++){JSONObject incoming=valid(restored.getJSONObject(i));boolean found=false;for(int j=0;j<groups.length();j++){JSONObject current=groups.getJSONObject(j);if(current.optString("id").equals(incoming.getString("id"))){JSONArray merged=new JSONArray(current.getJSONArray("hashes").toString());for(int k=0;k<incoming.getJSONArray("hashes").length();k++)merged.put(incoming.getJSONArray("hashes").get(k));current.put("hashes",valid(new JSONObject(current.toString()).put("hashes",merged)).getJSONArray("hashes"));found=true;break;}}if(!found)groups.put(incoming);}write(groups);}}
}
