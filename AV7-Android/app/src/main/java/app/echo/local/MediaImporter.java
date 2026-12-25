package app.echo.local;

import android.content.Context;
import android.graphics.*;
import android.media.*;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import org.json.JSONObject;
import java.io.*;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.UUID;

public final class MediaImporter {
    private final Context context; private final LibraryStore store;
    public MediaImporter(Context context) { this.context=context; store=new LibraryStore(context); }
    private void copy(Uri uri, File target, long maxBytes) throws Exception {
        try (InputStream input=context.getContentResolver().openInputStream(uri); OutputStream output=new FileOutputStream(target)) {
            if(input==null) throw new IOException("无法读取文件"); byte[] buffer=new byte[65536]; long total=0; int count;
            while((count=input.read(buffer))!=-1) {total+=count; if(total>maxBytes) throw new IOException("文件超过首版大小限制"); output.write(buffer,0,count);}
        }
    }
    public JSONObject importMedia(Uri uri) throws Exception {
        String id=UUID.randomUUID().toString(); String name="未命名";
        if("file".equals(uri.getScheme()))name=new File(uri.getPath()).getName();
        else try(Cursor cursor=context.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)) {
            if(cursor!=null&&cursor.moveToFirst()) name=cursor.getString(0);
        }catch(Exception ignored){} // Some document providers allow reading but not querying names.
        if(name==null||name.trim().isEmpty())name="未命名";
        File source=store.file(id+".source"), audio=null; boolean saved=false;
        try {
            copy(uri,source,2L*1024*1024*1024);
            MediaMetadataRetriever metadata=new MediaMetadataRetriever();
            String title,artist,album; long duration;
            try {
                metadata.setDataSource(source.getPath());
                title=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
                artist=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
                album=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
                String value=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                duration=value==null?0:Long.parseLong(value);
            } finally {metadata.release();}
            if(duration<=0) throw new IOException("无法读取音频时长");
            String mime=context.getContentResolver().getType(uri);
            if((mime!=null&&mime.startsWith("video/"))||name.toLowerCase(java.util.Locale.ROOT).matches(".*\\.(mp4|mov|mkv|webm)$")) {
                audio=store.file(id+".m4a"); extract(source,audio);
            } else {String extension=AudioContainer.extension(source,name);audio=store.file(id+"."+(extension.isEmpty()?"audio":extension)); if(!source.renameTo(audio)) throw new IOException("保存音频失败");}
            String hash=hash(audio);
            JSONObject song=new JSONObject().put("id",id).put("file",audio.getName()).put("hash",hash)
                .put("title",title==null||title.trim().isEmpty()?name.replaceFirst("\\.[^.]+$",""):title)
                .put("artist",artist==null?"未知艺术家":artist).put("album",album==null?"":album)
                .put("durationMs",duration).put("sourceName",name).put("addedAt",System.currentTimeMillis());
            store.add(song); saved=true; return song;
        } finally {source.delete(); if(!saved&&audio!=null) audio.delete();}
    }
    static String hash(File file) throws Exception {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(InputStream input=new FileInputStream(file)) {byte[] buffer=new byte[65536]; int n; while((n=input.read(buffer))!=-1) digest.update(buffer,0,n);}
        StringBuilder value=new StringBuilder(); for(byte b:digest.digest())value.append(String.format("%02x",b&255));return value.toString();
    }
    private static void extract(File source,File output) throws Exception {
        MediaExtractor extractor=new MediaExtractor(); MediaMuxer muxer=null; boolean started=false;
        try {
            extractor.setDataSource(source.getPath()); int track=-1; MediaFormat format=null;
            for(int i=0;i<extractor.getTrackCount();i++) {MediaFormat f=extractor.getTrackFormat(i); String mime=f.getString(MediaFormat.KEY_MIME); if(mime!=null&&mime.startsWith("audio/")){track=i;format=f;break;}}
            if(track<0) throw new IOException("视频中没有音轨");
            if(!"audio/mp4a-latm".equals(format.getString(MediaFormat.KEY_MIME))) throw new IOException("首版视频提取仅支持 AAC 音轨；请先转换为 AAC 视频或导入音频");
            extractor.selectTrack(track); muxer=new MediaMuxer(output.getPath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int target=muxer.addTrack(format); muxer.start(); started=true;
            int size=format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)?format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE):1024*1024;
            ByteBuffer buffer=ByteBuffer.allocate(Math.max(1024*1024,size)); MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            while(true) {buffer.clear(); int count=extractor.readSampleData(buffer,0);if(count<0)break;info.set(0,count,extractor.getSampleTime(),0);muxer.writeSampleData(target,buffer,info);extractor.advance();}
        } finally {extractor.release();if(muxer!=null){try{if(started)muxer.stop();}finally{muxer.release();}}}
    }
    public String importImage(Uri uri) throws Exception {
        File staged=store.file(UUID.randomUUID()+".image-temp"), result=store.file(UUID.randomUUID()+".jpg");boolean saved=false;
        try {
            copy(uri,staged,30L*1024*1024); BitmapFactory.Options bounds=new BitmapFactory.Options(); bounds.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(staged.getPath(),bounds);if(bounds.outWidth<=0||bounds.outHeight<=0)throw new IOException("不支持此图片");
            BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=1;
            while(Math.max(bounds.outWidth,bounds.outHeight)/options.inSampleSize>1600)options.inSampleSize*=2;
            Bitmap bitmap=BitmapFactory.decodeFile(staged.getPath(),options);if(bitmap==null)throw new IOException("图片读取失败");
            try(OutputStream output=new FileOutputStream(result)){if(!bitmap.compress(Bitmap.CompressFormat.JPEG,90,output))throw new IOException("图片保存失败");}finally{bitmap.recycle();}
            saved=true;return result.getName();
        } finally {staged.delete();if(!saved)result.delete();}
    }
}
