package app.echo.local;

import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Public-address DNS fallback, scoped to app requests. No system settings change. */
public final class PublicDns {
    private static final Map<String,Entry> cache=new ConcurrentHashMap<>();
    private static final class Entry {final List<InetAddress> addresses;final long time=System.currentTimeMillis();Entry(List<InetAddress> value){addresses=value;}}
    public static boolean allowed(InetAddress ip){byte[] bytes=ip.getAddress();return bytes.length==4&&!ip.isAnyLocalAddress()&&!ip.isLoopbackAddress()&&!ip.isLinkLocalAddress()&&!ip.isSiteLocalAddress()&&!ip.isMulticastAddress()&&(bytes[0]&255)!=0&&(bytes[0]&255)<224&&!((bytes[0]&255)==100&&(bytes[1]&255)>=64&&(bytes[1]&255)<=127);}
    public static List<InetAddress> resolve(String host) throws Exception {
        if(host==null||host.length()>253||!host.matches("[A-Za-z0-9.-]+"))throw new UnknownHostException("Invalid public host");
        host=host.toLowerCase(Locale.ROOT);Entry previous=cache.get(host);if(previous!=null&&System.currentTimeMillis()-previous.time<60000)return previous.addresses;
        List<InetAddress> found=new ArrayList<>();
        try{for(InetAddress ip:AppNetwork.systemAddresses(host))if(allowed(ip))found.add(ip);}catch(UnknownHostException ignored){}
        if(found.isEmpty()){
            HttpURLConnection c=(HttpURLConnection)new URL("https://223.5.5.5/resolve?name="+URLEncoder.encode(host,"UTF-8")+"&type=A").openConnection();
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(10000);c.setRequestProperty("Accept","application/dns-json");
            try{
                if(c.getResponseCode()!=200)throw new UnknownHostException("Public DNS unavailable");
                JSONObject data;try(InputStream in=c.getInputStream()){data=new JSONObject(new String(Streams.read(in,65536),StandardCharsets.UTF_8));}
                JSONArray answers=data.optJSONArray("Answer");
                if(data.optInt("Status",-1)==0&&answers!=null)for(int i=0;i<answers.length();i++){
                    JSONObject answer=answers.optJSONObject(i);if(answer==null||answer.optInt("type")!=1)continue;
                    String address=answer.optString("data");if(!address.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))continue;
                    String[] parts=address.split("\\.");byte[] bytes=new byte[4];boolean valid=true;
                    for(int j=0;j<4;j++){int value=Integer.parseInt(parts[j]);if(value>255){valid=false;break;}bytes[j]=(byte)value;}
                    if(valid){InetAddress ip=InetAddress.getByAddress(bytes);if(allowed(ip))found.add(ip);}
                }
            }finally{c.disconnect();}
        }
        if(found.isEmpty())throw new UnknownHostException("No public IPv4 address");
        if(cache.size()>256)cache.clear();cache.put(host,new Entry(Collections.unmodifiableList(found)));return found;
    }
}
