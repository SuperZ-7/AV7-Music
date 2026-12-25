package app.echo.local;

import android.text.Html;
import org.json.*;
import org.xmlpull.v1.XmlPullParser;
import android.util.Xml;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Bounded public-web tools. They never receive or forward provider credentials. */
public final class WebEvidence {
    private final LinkedHashMap<String,String> pages=new LinkedHashMap<>();
    private final LinkedHashMap<String,JSONObject> references=new LinkedHashMap<>();
    private final JSONArray failures=new JSONArray();
    private int searches,reads,results;
    public void reference(String url,String title)throws Exception {
        URI value=new URI(url);if(!"https".equalsIgnoreCase(value.getScheme())||value.getHost()==null||value.getUserInfo()!=null)return;
        if(references.size()<50)references.put(url,new JSONObject().put("url",url).put("title",title).put("status","检索引用；尚未读取原网页"));
    }
    public void nativeSearch(int count){searches+=count;}
    public void failure(String action,String url,Exception error)throws Exception {
        String host;try{host=new URI(url).getHost();}catch(Exception ignored){host="搜索工具";}
        String reason=error instanceof java.net.SocketTimeoutException?"连接或读取超时":error instanceof java.net.UnknownHostException?"域名解析失败":error instanceof IOException?error.getMessage():"页面格式无法解析";
        failures.put(new JSONObject().put("action",action).put("host",host==null?"搜索工具":host).put("reason",ResearchText.limit(reason==null?"网页读取失败":reason,200)));
    }
    public JSONObject diagnostics()throws Exception{return new JSONObject().put("searchCalls",searches).put("searchResults",Math.max(results,references.size())).put("pagesRead",reads).put("failures",failures);}
    private static URL publicUrl(String value) throws Exception {
        URI uri=new URI(value);String host=uri.getHost();
        if(!"https".equalsIgnoreCase(uri.getScheme())||host==null||uri.getUserInfo()!=null||(uri.getPort()!=-1&&uri.getPort()!=443))throw new IOException("仅支持公共 HTTPS 网页");
        PublicDns.resolve(host);
        return uri.toURL();
    }
    public static byte[] bytes(String value,int limit) throws Exception {
        return bytes(value,limit,Collections.emptyMap());
    }
    static byte[] bytes(String value,int limit,Map<String,String> headers) throws Exception {
        String current=value;
        for(int i=0;i<5;i++){
            URL url=publicUrl(current);HttpURLConnection c=(HttpURLConnection)url.openConnection(AppNetwork.proxy(url.getHost()));
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(20000);c.setRequestProperty("User-Agent","ECHO/0.2 (personal music library)");
            for(Map.Entry<String,String> header:headers.entrySet())c.setRequestProperty(header.getKey(),header.getValue());
            try{
                int status=c.getResponseCode();
                if(status>=300&&status<400){String location=c.getHeaderField("Location");if(location==null)throw new IOException("网页重定向无效");current=new URL(url,location).toString();continue;}
                if(status!=200)throw new IOException("网页返回 HTTP "+status+"；可能需要登录或验证码");
                try(InputStream in=c.getInputStream()){return Streams.read(in,limit);}
            }finally{c.disconnect();}
        }
        throw new IOException("网页重定向过多");
    }
    public JSONObject read(String url) throws Exception {
        if(pages.containsKey(url)&&!pages.get(url).isEmpty())return new JSONObject().put("url",url).put("text",pages.get(url)).put("status","已缓存网页");
        if(reads>=12)throw new IOException("本次已达到网页读取上限（12 页）");
        String html=new String(bytes(url,1024*1024),StandardCharsets.UTF_8);
        String cleaned=html.replaceAll("(?is)<(script|style|noscript)\\b[^>]*>.*?</\\1>"," ").replaceAll("(?i)<br\\s*/?>|</p>|</div>|</li>","\n");
        String text=Html.fromHtml(cleaned,Html.FROM_HTML_MODE_LEGACY).toString().replaceAll("[\\t ]+"," ").trim();
        if(text.isEmpty())throw new IOException("网页没有可读取的文字；可能由脚本加载");
        reads++;pages.put(url,text);return new JSONObject().put("url",url).put("text",text).put("status","网页文本；可能不包含脚本渲染内容或评论");
    }
    public JSONObject search(String query) throws Exception {
        if(query.isEmpty()||query.length()>300)throw new IOException("搜索词无效");
        searches++;
        try{
            String html=new String(bytes("https://html.duckduckgo.com/html/?q="+URLEncoder.encode(query,"UTF-8"),1024*1024),StandardCharsets.UTF_8);
            JSONArray found=parseSearch(html);if(found.length()==0)throw new IOException("搜索页面没有可读取结果；可能需要验证码");
            results+=found.length();for(int i=0;i<found.length();i++){JSONObject item=found.getJSONObject(i);reference(item.getString("link"),item.optString("title"));}
            return new JSONObject().put("engine","DuckDuckGo").put("results",found).put("note","摘要只用于发现来源，不能据此确认时间；须读取原网页。");
        }catch(Exception e){failure("搜索","https://html.duckduckgo.com",e);}
        String url="https://www.bing.com/search?format=rss&q="+URLEncoder.encode(query,"UTF-8");
        byte[] bytes=bytes(url,512*1024);XmlPullParser parser=Xml.newPullParser();parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,false);
        parser.setInput(new ByteArrayInputStream(bytes),"UTF-8");JSONArray results=new JSONArray();JSONObject item=null;
        for(int event=parser.getEventType();event!=XmlPullParser.END_DOCUMENT;event=parser.next()){
            if(event==XmlPullParser.START_TAG){String name=parser.getName();if(name.equals("item"))item=new JSONObject();else if(item!=null&&(name.equals("title")||name.equals("link")||name.equals("description")))item.put(name,parser.nextText());}
            else if(event==XmlPullParser.END_TAG&&parser.getName().equals("item")&&item!=null){results.put(item);item=null;if(results.length()>=6)break;}
        }
        if(results.length()==0)throw new IOException("搜索接口没有返回结果，不能据此判断网上没有资料");
        this.results+=results.length();for(int i=0;i<results.length();i++){JSONObject found=results.getJSONObject(i);reference(found.optString("link"),found.optString("title"));}
        return new JSONObject().put("engine","Bing RSS 备用").put("results",results).put("note","主搜索失败，备用结果可能相关性较低。摘要仅供发现来源；时间点须读取原网页核查，不可仅凭摘要确认。");
    }
    static JSONArray parseSearch(String html)throws Exception {
        java.util.regex.Pattern anchors=java.util.regex.Pattern.compile("(?is)<a\\b([^>]*)>(.*?)</a>");java.util.regex.Matcher matcher=anchors.matcher(html);JSONArray found=new JSONArray();
        java.util.regex.Pattern href=java.util.regex.Pattern.compile("(?i)href=[\"']([^\"']+)[\"']");
        while(matcher.find()&&found.length()<8){String attributes=matcher.group(1);if(!attributes.contains("result__a"))continue;
            java.util.regex.Matcher link=href.matcher(attributes);if(!link.find())continue;String url=Html.fromHtml(link.group(1),Html.FROM_HTML_MODE_LEGACY).toString();
            if(url.startsWith("//"))url="https:"+url;
            URI target=new URI(url);String query=target.getRawQuery();if(target.getHost()!=null&&(target.getHost().equals("duckduckgo.com")||target.getHost().endsWith(".duckduckgo.com"))&&query!=null){for(String pair:query.split("&"))if(pair.startsWith("uddg=")){url=URLDecoder.decode(pair.substring(5),"UTF-8");break;}}
            target=new URI(url);if(!"https".equalsIgnoreCase(target.getScheme())||target.getHost()==null||target.getUserInfo()!=null)continue;
            String snippet="";java.util.regex.Matcher next=anchors.matcher(html);next.region(matcher.end(),Math.min(html.length(),matcher.end()+15000));while(next.find()){if(next.group(1).contains("result__a"))break;if(next.group(1).contains("result__snippet")){snippet=Html.fromHtml(next.group(2),Html.FROM_HTML_MODE_LEGACY).toString();break;}}
            found.put(new JSONObject().put("title",Html.fromHtml(matcher.group(2),Html.FROM_HTML_MODE_LEGACY).toString()).put("link",url).put("description",snippet));
        }
        return found;
    }
    public void add(String url,String text){pages.put(url,text);}
    public String evidence(String url){return pages.get(url);}
    public JSONArray sources() throws Exception {LinkedHashMap<String,JSONObject> all=new LinkedHashMap<>(references);for(String url:pages.keySet())if(!pages.get(url).isEmpty())all.put(url,new JSONObject().put("url",url).put("status","原文已取得").put("retrievedAt",System.currentTimeMillis()));JSONArray data=new JSONArray();for(JSONObject item:all.values())data.put(item);return data;}
}
