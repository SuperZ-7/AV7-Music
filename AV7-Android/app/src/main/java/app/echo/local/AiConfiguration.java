package app.echo.local;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONObject;
import org.json.JSONArray;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/** Provider credentials are encrypted and excluded from music ZIP backups. */
public final class AiConfiguration {
    public static final String TOOL_URL="https://github.com/JunkFood02/youtubedl-android";
    private static final String ALIAS="echo.ai.local.v1";
    private final SharedPreferences prefs;
    public AiConfiguration(Context context){prefs=context.getSharedPreferences("ai_connections",Context.MODE_PRIVATE);}
    public String selected(){String value=prefs.getString("selected","deepseek");return value.equals("openai")?"deepseek":value;}
    private String provider(String id){return prefs.getString(id+".provider",id.equals("kimi")||id.equals("deepseek")?id:"custom");}
    public JSONArray connections() throws Exception {
        java.util.LinkedHashSet<String> ids=new java.util.LinkedHashSet<>();
        for(String legacy:new String[]{"deepseek","kimi","custom"})if(prefs.contains(legacy+".endpoint")||prefs.contains(legacy+".cipher")||prefs.contains(legacy+".model"))ids.add(legacy);
        java.util.TreeSet<String> created=new java.util.TreeSet<>();for(String key:prefs.getAll().keySet())if(key.endsWith(".provider"))created.add(key.substring(0,key.length()-9));ids.addAll(created);
        if(ids.isEmpty())ids.add("deepseek");JSONArray result=new JSONArray();for(String id:ids)result.put(profile(id).put("id",id));return result;
    }
    public void select(String id) throws Exception {boolean exists=false;JSONArray list=connections();for(int i=0;i<list.length();i++)if(id.equals(list.getJSONObject(i).getString("id")))exists=true;if(!exists)throw new java.io.IOException("请先保存这套 API 配置");if(!prefs.edit().putString("selected",id).commit())throw new java.io.IOException("选择保存失败");}
    public JSONObject profile(String id) throws Exception {
        String provider=provider(id);
        String fallback=provider.equals("deepseek")?"https://api.deepseek.com":provider.equals("kimi")?"https://api.moonshot.cn/v1":"";
        return new JSONObject().put("provider",provider).put("name",prefs.getString(id+".name",provider.equals("kimi")?"Kimi":provider.equals("deepseek")?"DeepSeek":"自定义 API"))
            .put("endpoint",prefs.getString(id+".endpoint",fallback))
            .put("model",prefs.getString(id+".model",""))
            .put("format",prefs.getString(id+".format","chat"))
            .put("hasKey",prefs.contains(id+".cipher")&&prefs.contains(id+".iv"));
    }
    public void save(String provider,String endpoint,String model,String format,String newKey) throws Exception {
        JSONObject existing=profile(provider);saveConnection(provider,existing.optString("name"),existing.optString("provider"),endpoint,model,format,newKey);
    }
    public void saveConnection(String id,String name,String provider,String endpoint,String model,String format,String newKey) throws Exception {
        if(!id.matches("deepseek|kimi|custom|api-[a-f0-9-]{36}")||!provider.equals("kimi")&&!provider.equals("deepseek")&&!provider.equals("custom"))throw new IllegalArgumentException("服务商或配置编号无效");
        if(name.trim().isEmpty())throw new IllegalArgumentException("请填写配置名称，例如 API1");
        URI uri=new URI(endpoint.trim());
        if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null||uri.getQuery()!=null||uri.getFragment()!=null)throw new IllegalArgumentException("请填写 HTTPS API 基础地址，不含密钥、查询参数或片段");
        if(!format.equals("chat")&&!format.equals("responses"))throw new IllegalArgumentException("接口格式无效");
        String url=uri.toASCIIString().replaceAll("/+$","");
        if(prefs.contains(id+".cipher")&&(!prefs.getString(id+".endpoint","").equals(url)||!provider(id).equals(provider))&&newKey.trim().isEmpty())
            throw new java.io.IOException("更换 API 地址时请重新填写密钥；原配置与密钥已保留");
        SharedPreferences.Editor edit=prefs.edit().putString("selected",id).putString(id+".name",name.trim()).putString(id+".provider",provider).putString(id+".endpoint",url).putString(id+".model",model.trim()).putString(id+".format",format);
        if(!prefs.getString(id+".endpoint","").equals(url)||!provider(id).equals(provider))edit.remove(id+".cipher").remove(id+".iv");
        if(!newKey.trim().isEmpty()) {
            KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
            if(!store.containsAlias(ALIAS)) {
                KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
                generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());generator.generateKey();
            }
            SecretKey key=(SecretKey)store.getKey(ALIAS,null);Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key);
            cipher.updateAAD((id+"|"+url).getBytes(StandardCharsets.UTF_8));
            byte[] encrypted=cipher.doFinal(newKey.trim().getBytes(StandardCharsets.UTF_8));
            edit.putString(id+".cipher",Base64.encodeToString(encrypted,Base64.NO_WRAP)).putString(id+".iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP));
        }
        if(!edit.commit())throw new java.io.IOException("配置保存失败");
    }
    public void clearKey(String provider){prefs.edit().remove(provider+".cipher").remove(provider+".iv").apply();}
    String key(String provider) throws Exception {
        if(!prefs.contains(provider+".cipher"))throw new java.io.IOException("请先配置 API 密钥");
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        SecretKey key=(SecretKey)store.getKey(ALIAS,null);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key,new javax.crypto.spec.GCMParameterSpec(128,Base64.decode(prefs.getString(provider+".iv",""),Base64.NO_WRAP)));
        cipher.updateAAD((provider+"|"+profile(provider).getString("endpoint")).getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(Base64.decode(prefs.getString(provider+".cipher",""),Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
    public String source(){return prefs.getString("lastSource","");}
    public void source(String value) throws Exception {
        URI uri=new URI(value.trim());if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null)throw new IllegalArgumentException("请填写 HTTPS 音乐来源地址");
        prefs.edit().putString("lastSource",uri.toASCIIString()).apply();
    }
}
