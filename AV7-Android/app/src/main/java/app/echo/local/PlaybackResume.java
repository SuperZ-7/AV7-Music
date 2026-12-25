package app.echo.local;

import android.content.*;
import androidx.media3.common.*;
import org.json.*;
import java.util.*;

/** Small per-song checkpoints in private app preferences. Never resumes automatically. */
@androidx.media3.common.util.UnstableApi
final class PlaybackResume {
    private final SharedPreferences prefs;
    PlaybackResume(Context context){this(context,"playback_resume");}
    PlaybackResume(Context context,String name){
        prefs=context.getSharedPreferences(name,Context.MODE_PRIVATE);
        if(!prefs.getBoolean("loop_default_v1",false)){
            SharedPreferences.Editor edit=prefs.edit().putBoolean("loop_default_v1",true);
            if(prefs.getInt("repeat",Player.REPEAT_MODE_OFF)==Player.REPEAT_MODE_OFF)edit.putInt("repeat",Player.REPEAT_MODE_ALL);
            edit.commit();
        }
    }
    boolean enabled(){return prefs.getBoolean("enabled",true);}
    void enabled(boolean value){prefs.edit().putBoolean("enabled",value).apply();}
    static long normalize(long position,long duration){if(position<=0||duration<=0||position>=duration-1000)return 0;return Math.min(position,duration-1000);}
    long position(String id,long duration){return enabled()?normalize(prefs.getLong(id+".position",0),duration):0;}
    String last(){return enabled()?prefs.getString("last",""):"";}
    void remove(String id){
        SharedPreferences.Editor edit=prefs.edit().remove(id+".position");if(id.equals(prefs.getString("last","")))edit.remove("last");
        JSONArray next=new JSONArray();try{JSONArray queue=new JSONArray(prefs.getString("queue","[]"));for(int i=0;i<queue.length();i++)if(!id.equals(queue.optString(i)))next.put(queue.get(i));}catch(Exception ignored){}
        edit.putString("queue",next.toString()).commit();
    }
    void oldPosition(String id,long position){if(id==null||id.isEmpty()||!enabled())return;prefs.edit().putLong(id+".position",Math.max(0,position)).apply();}
    void save(Player player){
        if(!enabled()||player==null||player.getCurrentMediaItem()==null)return;
        String id=player.getCurrentMediaItem().mediaId;JSONArray queue=new JSONArray();for(int i=0;i<Math.min(player.getMediaItemCount(),5000);i++)queue.put(player.getMediaItemAt(i).mediaId);
        prefs.edit().putString("last",id).putLong(id+".position",Math.max(0,player.getCurrentPosition())).putString("queue",queue.toString()).putInt("repeat",player.getRepeatMode()).putBoolean("shuffle",player.getShuffleModeEnabled()).apply();
    }
    static MediaItem mediaItem(LibraryStore store,JSONObject song)throws Exception {
        MediaMetadata.Builder metadata=new MediaMetadata.Builder().setTitle(song.optString("title")).setArtist(song.optString("artist")).setAlbumTitle(song.optString("album"));
        if(!song.optString("cover").isEmpty())metadata.setArtworkUri(android.net.Uri.fromFile(store.file(song.optString("cover"))));
        return new MediaItem.Builder().setMediaId(song.getString("id")).setUri(android.net.Uri.fromFile(store.file(song.getString("file")))).setMediaMetadata(metadata.build()).build();
    }
    void restore(Player player,LibraryStore store)throws Exception {
        String selected=last();if(selected.isEmpty())return;JSONObject song=store.find(selected);if(song==null)return;
        Map<String,JSONObject> songs=new LinkedHashMap<>();for(JSONObject row:store.all())songs.put(row.optString("id"),row);
        JSONArray ids;try{ids=new JSONArray(prefs.getString("queue","[]"));}catch(Exception e){ids=new JSONArray();}
        List<MediaItem> queue=new ArrayList<>();int index=-1;for(int i=0;i<Math.min(ids.length(),5000);i++){JSONObject row=songs.get(ids.optString(i));if(row==null)continue;if(row.optString("id").equals(selected))index=queue.size();queue.add(mediaItem(store,row));}
        if(index<0){queue.clear();queue.add(mediaItem(store,song));index=0;}
        long start=position(selected,song.optLong("durationMs"));int repeat=prefs.getInt("repeat",Player.REPEAT_MODE_ALL);player.setRepeatMode(repeat>=0&&repeat<=2?repeat:Player.REPEAT_MODE_ALL);player.setShuffleModeEnabled(prefs.getBoolean("shuffle",false));
        player.setMediaItems(queue,index,start);player.prepare();player.setPlayWhenReady(false);
    }
}
