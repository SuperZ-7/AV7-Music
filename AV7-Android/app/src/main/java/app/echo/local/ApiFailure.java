package app.echo.local;

import org.json.JSONObject;
import java.util.Locale;

/** Classifies provider errors without exposing raw bodies, credentials or request content. */
final class ApiFailure {
    final String message;
    final boolean retry;
    private ApiFailure(String message,boolean retry){this.message=message;this.retry=retry;}
    static ApiFailure classify(int status,String body){
        String details="";
        try{JSONObject e=new JSONObject(body).optJSONObject("error");if(e!=null)details=(e.optString("code")+" "+e.optString("type")+" "+e.optString("message")).toLowerCase(Locale.ROOT);}catch(Exception ignored){}
        if(status==401)return new ApiFailure("API 密钥验证失败，请核查所选配置；豆包需使用火山方舟 API Key，确认密钥有效且未混用其他平台密钥",false);
        if(details.contains("modelnotopen")||details.contains("servicenotopen"))return new ApiFailure("此账户尚未开通模型服务，请到火山方舟控制台的开通管理启用所填模型",false);
        if(details.contains("modelidaccessdisabled"))return new ApiFailure("此账户不允许直接使用模型 ID，请填写火山方舟控制台中有权限的 ep- 推理接入点 ID",false);
        if(details.contains("accountoverdue")||details.contains("serviceoverdue"))return new ApiFailure("火山方舟账户欠费，请查看官方平台账单",false);
        if(status==404)return new ApiFailure("模型或接口不存在，或当前密钥无权访问；请核查模型 ID、API 基础地址与模型开通状态",false);
        if(status==403)return new ApiFailure("服务商拒绝访问，请检查密钥的模型权限、账户状态和 IP 白名单",false);
        if(status==402||details.contains("exceeded_current_quota_error")||details.contains("insufficient_balance")||details.contains("insufficient_quota")||details.contains("insufficient balance")||details.contains("not enough balance"))return new ApiFailure("服务商返回余额或付费额度不足，请查看所选 API 的账单",false);
        if(status==429){
            if(details.contains("engine_overloaded_error"))return new ApiFailure("服务商节点暂时过载，请稍后重试",true);
            if(details.contains("tpd")||details.contains("tokens per day")||details.contains("daily")||details.contains("每日"))return new ApiFailure("服务商的每日用量额度已达到上限，请等待恢复或在官方平台调整额度",false);
            if(details.contains("restricted")||details.contains("suspended"))return new ApiFailure("服务商限制了此账户，请查看官方平台账户状态",false);
            if(details.contains("tpm")||details.contains("tokens per minute")||details.contains("token rate"))return new ApiFailure("服务商的每分钟 Token 用量达到上限（TPM）",true);
            if(details.contains("rpm")||details.contains("requests per minute"))return new ApiFailure("服务商的每分钟请求数达到上限（RPM）",true);
            if(details.contains("concurrency")||details.contains("concurrent"))return new ApiFailure("服务商的同时请求数量达到上限",true);
            return new ApiFailure("服务商返回临时调用限制（HTTP 429），未明确是请求数还是 Token 用量；请查看官方平台限额",true);
        }
        return new ApiFailure("API 请求失败（HTTP "+status+"），请核查模型、接口和网络",false);
    }
    static long delay(String retryAfter,long now,int attempt){
        if(retryAfter!=null)try{return Math.max(1000,Math.multiplyExact(Long.parseLong(retryAfter.trim()),1000));}catch(Exception ignored){
            try{return Math.max(1000,java.time.ZonedDateTime.parse(retryAfter,java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()-now);}catch(Exception ignoredDate){}
        }
        // Local fallback policy; the provider does not mandate a fixed interval.
        return (2000L << Math.min(5,Math.max(0,attempt)))+java.util.concurrent.ThreadLocalRandom.current().nextLong(501);
    }
}
