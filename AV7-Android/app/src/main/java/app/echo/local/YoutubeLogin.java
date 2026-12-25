package app.echo.local;

import android.content.*;
import android.net.Uri;
import android.security.keystore.*;
import android.util.Base64;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;

/** Explicitly selected YouTube cookies only; encrypted in this app's Android Keystore. */
final class YoutubeLogin {
    private final Context context;private final SharedPreferences prefs;private final String alias;
    YoutubeLogin(Context value){this(value,"youtube_login","av7.youtube.cookies.v1");}
    YoutubeLogin(Context value,String name,String key){context=value.getApplicationContext();prefs=context.getSharedPreferences(name,Context.MODE_PRIVATE);alias=key;}
    boolean saved(){return prefs.contains("cipher")&&prefs.contains("iv");}
    static String filter(String text)throws IOException {
        text=text.replace("\uFEFF","");String[] lines=text.split("\\r?\\n");
        if(lines.length==0||!(lines[0].equals("# Netscape HTTP Cookie File")||lines[0].equals("# HTTP Cookie File")))throw new IOException("请选择 Netscape 格式的 YouTube cookies.txt 登录文件");
        StringBuilder output=new StringBuilder("# Netscape HTTP Cookie File\n");int count=0;
        for(String original:lines){String line=original;if(line.startsWith("#HttpOnly_"))line=line.substring(10);else if(line.isEmpty()||line.startsWith("#"))continue;
            String[] fields=line.split("\\t",-1);if(fields.length!=7)throw new IOException("登录文件格式有误，应有 7 列");
            String host=fields[0].toLowerCase(Locale.ROOT);if(host.startsWith("."))host=host.substring(1);
            if(!(host.equals("youtube.com")||host.endsWith(".youtube.com")))continue;
            if(!fields[1].matches("TRUE|FALSE")||!fields[3].matches("TRUE|FALSE")||!fields[4].matches("[0-9]{1,12}")||!fields[2].startsWith("/")||fields[5].isEmpty())throw new IOException("YouTube 登录文件字段无效");
            long expiry=Long.parseLong(fields[4]);if(expiry!=0&&expiry<System.currentTimeMillis()/1000)continue;
            if(fields[6].length()>20000||++count>1000)throw new IOException("YouTube 登录文件超过容量限制");
            output.append(original).append('\n');
        }
        if(count==0)throw new IOException("文件中没有有效的 YouTube 登录记录，请重新导出 YouTube cookies.txt");
        return output.toString();
    }
    private SecretKey key()throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(!store.containsAlias(alias)){KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");generator.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());generator.generateKey();}
        return (SecretKey)store.getKey(alias,null);
    }
    void importFile(Uri uri)throws Exception {
        String text;try(InputStream in=context.getContentResolver().openInputStream(uri)){text=new String(Streams.read(in,2*1024*1024),StandardCharsets.UTF_8);}
        save(text);
    }
    void save(String text)throws Exception {
        String filtered=filter(text);Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());byte[] encrypted=cipher.doFinal(filtered.getBytes(StandardCharsets.UTF_8));
        if(!prefs.edit().putString("cipher",Base64.encodeToString(encrypted,Base64.NO_WRAP)).putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)).commit())throw new IOException("YouTube 登录保存失败");
    }
    File temporary()throws Exception {
        if(!saved())return null;Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(prefs.getString("iv",""),Base64.NO_WRAP)));
        String text=new String(cipher.doFinal(Base64.decode(prefs.getString("cipher",""),Base64.NO_WRAP)),StandardCharsets.UTF_8);
        File target=File.createTempFile("youtube-auth-",".txt",context.getCacheDir());try(OutputStream out=new FileOutputStream(target)){out.write(filter(text).getBytes(StandardCharsets.UTF_8));}catch(Exception e){target.delete();throw e;}return target;
    }
    void clear()throws Exception {
        if(!prefs.edit().clear().commit())throw new IOException("YouTube 登录清除失败");KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);if(store.containsAlias(alias))store.deleteEntry(alias);
    }
}
