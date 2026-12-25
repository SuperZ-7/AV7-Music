package app.echo.local;

import android.content.Context;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/** Small provider-neutral agent. Only explicit, bounded public-web tools are exposed. */
public final class AiResearch {
    private final AiConfiguration config;
    interface Completion { JSONObject run(JSONArray messages,JSONArray tools) throws Exception; }
    private final Completion testCompletion;
    private final android.content.SharedPreferences pacing;
    public AiResearch(Context context){config=new AiConfiguration(context);testCompletion=null;pacing=context.getSharedPreferences("ai_rate_control",Context.MODE_PRIVATE);}
    AiResearch(Completion completion){config=null;testCompletion=completion;pacing=null;}
    public boolean ready(){try{JSONObject p=config.profile(config.selected());return p.optBoolean("hasKey")&&!p.optString("model").isEmpty();}catch(Exception e){return false;}}
    private Consumer<String> progress=message->{};
    private void waitFor(long milliseconds,String reason)throws InterruptedException {
        long until=android.os.SystemClock.elapsedRealtime()+milliseconds;
        while(true){long remaining=until-android.os.SystemClock.elapsedRealtime();if(remaining<=0)break;progress.accept(reason+" · 约 "+((remaining+999)/1000)+" 秒后继续");Thread.sleep(Math.min(5000,remaining));}
    }
    private JSONObject completion(JSONArray messages,JSONArray tools) throws Exception {
        return completion(messages,tools,false,null);
    }
    private JSONObject completion(JSONArray messages,JSONArray tools,boolean probe,String connectionId) throws Exception {
        if(testCompletion!=null)return testCompletion.run(messages,tools);
        String provider=connectionId==null?config.selected():connectionId;JSONObject profile=config.profile(provider);
        if(profile.optString("model").isEmpty())throw new IOException("请先在设置填写模型名");
        if(!profile.optString("format","chat").equals("chat"))throw new IOException("链接资料助手需要 Chat Completions 工具调用格式，请在设置切换");
        String base=profile.getString("endpoint").replaceAll("/+$","");
        JSONObject request=new JSONObject().put("model",profile.getString("model")).put("messages",messages).put("stream",false).put("max_tokens",4096);
        if(new URL(base).getHost().equals("ark.cn-beijing.volces.com")&&profile.getString("model").startsWith("doubao-seed-2-"))request.put("max_tokens",probe?128:12000).put("thinking",new JSONObject().put("type","disabled"));
        if(tools!=null)request.put("tools",tools);
        byte[] data=request.toString().getBytes(StandardCharsets.UTF_8);
        if(data.length>256*1024)throw new IOException("本次资料过多，请减少网页或问题长度");
        boolean paced=KimiPacing.applies(profile.optString("provider"),new URL(base).getHost());
        if(paced&&!KimiPacing.SINGLE.tryAcquire())throw new IOException("Kimi 最低档同时只能进行一次请求，请等待正在进行的请求结束");
        try {
        for(int attempt=0;attempt<(probe?1:3);attempt++){
            if(paced){long delay=KimiPacing.delay(pacing.getLong("kimi.lastAttempt",0),System.currentTimeMillis());if(delay>0)waitFor(delay,"按 Kimi 最低档限速留余量（请求起点间隔 25 秒）");}
            HttpURLConnection connection=(HttpURLConnection)new URL(base+"/chat/completions").openConnection();
            connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(20000);connection.setReadTimeout(120000);
            connection.setRequestMethod("POST");connection.setDoOutput(true);connection.setRequestProperty("Content-Type","application/json");
            connection.setRequestProperty("Authorization","Bearer "+config.key(provider));connection.setFixedLengthStreamingMode(data.length);
            try {
                if(paced&&!pacing.edit().putLong("kimi.lastAttempt",System.currentTimeMillis()).commit())throw new IOException("请求间隔状态保存失败，请稍后重试");
                try(OutputStream out=connection.getOutputStream()){out.write(data);}
                int status=connection.getResponseCode();
                if(status!=200){
                    String body="";InputStream error=connection.getErrorStream();if(error!=null)try(InputStream in=error){body=new String(Streams.read(in,65536),StandardCharsets.UTF_8);}catch(IOException ignored){}
                    ApiFailure failure=ApiFailure.classify(status,body);
                    if(!probe&&failure.retry&&attempt<2){long delay=ApiFailure.delay(connection.getHeaderField("Retry-After"),System.currentTimeMillis(),attempt);connection.disconnect();if(delay>120000)throw new IOException(profile.optString("name")+"："+failure.message+"；平台要求等待约 "+((delay+999)/1000)+" 秒，请稍后重试。音乐资料未修改");waitFor(delay,failure.message+"，自动重试 "+(attempt+1)+"/2");continue;}
                    throw new IOException(profile.optString("name")+"（HTTP "+status+"）："+failure.message+(failure.retry?(probe?"；连接测试只发送一次，请稍后重试":"；已等待并重试两次。请查看所选 API 账户的 RPM、TPM、每日额度和其他应用用量"):"")+"。音乐资料未修改");
                }
                try(InputStream in=connection.getInputStream()){
                    JSONObject response=new JSONObject(new String(Streams.read(in,2*1024*1024),StandardCharsets.UTF_8));
                    JSONObject choice=response.getJSONArray("choices").getJSONObject(0);String reason=choice.optString("finish_reason");
                    if(reason.equals("length")||reason.equals("content_filter"))throw new IOException("AI 回复未完整生成，未修改资料；请重试或更换模型");
                    return choice.getJSONObject("message");
                }
            }catch(IOException e){throw e;}catch(JSONException e){throw new IOException("API 返回格式无法解析，未修改音乐资料");}
            finally{connection.disconnect();}
        }
        throw new IOException("API 暂未恢复，请稍后重试");
        }finally{if(paced)KimiPacing.SINGLE.release();}
    }
    public String test() throws Exception {
        return test(config.selected());
    }
    String test(String connectionId) throws Exception {
        JSONObject message=completion(new JSONArray().put(new JSONObject().put("role","user").put("content","请仅回复：连接成功")),null,true,connectionId);
        String reply=message.optString("content");if(reply.isEmpty())throw new IOException("API 未返回文字");return "已收到模型回复："+reply;
    }
}
