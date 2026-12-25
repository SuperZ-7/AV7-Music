package app.echo.local;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Loopback CONNECT transport: resolve inside ECHO, retain end-to-end website TLS. */
public final class AppNetwork {
    private static AppNetwork instance;
    private static volatile Context context;
    public static void configure(Context value){context=value.getApplicationContext();}
    private static Network vpn() {
        Context current=context;if(current==null)return null;
        try{ConnectivityManager manager=(ConnectivityManager)current.getSystemService(Context.CONNECTIVITY_SERVICE);
            for(Network network:manager.getAllNetworks()){NetworkCapabilities capabilities=manager.getNetworkCapabilities(network);if(capabilities!=null&&capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)&&capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))return network;}
        }catch(Exception ignored){}return null;
    }
    static InetAddress[] systemAddresses(String host) throws UnknownHostException {Network network=vpn();if(network!=null)try{return network.getAllByName(host);}catch(UnknownHostException ignored){}return InetAddress.getAllByName(host);}
    private static Socket upstreamSocket(boolean explicitVpn) throws IOException {Network network=explicitVpn?vpn():null;if(network!=null)return network.getSocketFactory().createSocket();return new Socket();}
    private static boolean domesticHost(String host) {
        String lower=host.toLowerCase(Locale.ROOT);
        for(String suffix:new String[]{"bilibili.com","b23.tv","bilivideo.com","bilivideo.cn","bilivideo.net","hdslb.com","biliapi.net","biliapi.com"})if(lower.equals(suffix)||lower.endsWith("."+suffix))return true;
        return false;
    }
    private static Network directNetwork() {
        Context current=context;if(current==null)return null;
        try{ConnectivityManager manager=(ConnectivityManager)current.getSystemService(Context.CONNECTIVITY_SERVICE);Network fallback=null;
            for(Network network:manager.getAllNetworks()){NetworkCapabilities caps=manager.getNetworkCapabilities(network);
                if(caps==null||caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)||!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))continue;
                if(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))return network;fallback=network;
            }return fallback;
        }catch(Exception ignored){return null;}
    }
    private final ServerSocket listener;
    private final Set<String> hosts=ConcurrentHashMap.newKeySet();
    private final ExecutorService workers=Executors.newCachedThreadPool(r->{Thread t=new Thread(r,"echo-network");t.setDaemon(true);return t;});
    private final Semaphore active=new Semaphore(8);
    private AppNetwork() throws IOException {
        listener=new ServerSocket();listener.bind(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}),0));
        workers.execute(()->{while(!listener.isClosed())try{
            Socket peer=listener.accept();if(!active.tryAcquire()){peer.close();continue;}
            workers.execute(()->{try{handle(peer);}finally{active.release();}});
        }catch(IOException ignored){}});
    }
    private static synchronized AppNetwork get() throws IOException {if(instance==null)instance=new AppNetwork();return instance;}
    public static Proxy proxy(String host) throws IOException {AppNetwork network=get();network.hosts.add(host.toLowerCase(Locale.ROOT));return new Proxy(Proxy.Type.HTTP,new InetSocketAddress("127.0.0.1",network.listener.getLocalPort()));}
    public static String soundCloudProxy() throws IOException {AppNetwork network=get();return "http://127.0.0.1:"+network.listener.getLocalPort();}
    public static String audioProxy() throws IOException {return soundCloudProxy();}
    static boolean soundCloudHost(String host){String lower=host.toLowerCase(Locale.ROOT);return lower.equals("soundcloud.com")||lower.endsWith(".soundcloud.com")||lower.equals("sndcdn.com")||lower.endsWith(".sndcdn.com")||lower.equals("soundcloud.cloud")||lower.endsWith(".soundcloud.cloud");}
    private boolean permitted(String host){return hosts.contains(host.toLowerCase(Locale.ROOT))||AudioLink.mediaHost(host);}
    private static String line(InputStream in,int[] count) throws IOException {
        ByteArrayOutputStream value=new ByteArrayOutputStream();int b;
        while((b=in.read())!=-1){if(++count[0]>32768)throw new IOException("Header limit");if(b=='\n')return value.toString("US-ASCII").replace("\r","");value.write(b);}
        throw new EOFException();
    }
    private void handle(Socket peer) {
        try(Socket client=peer){
            client.setSoTimeout(10000);InputStream input=client.getInputStream();int[] count={0};String[] request=line(input,count).split(" ");
            while(!line(input,count).isEmpty()){}
            if(request.length!=3){reply(client,405);return;}
            if(request[0].equals("GET")||request[0].equals("HEAD")){
                URI target=new URI(request[1]);String host=target.getHost();
                if(!"http".equals(target.getScheme())||host==null||!AudioLink.mediaHost(host)||target.getUserInfo()!=null||(target.getPort()!=-1&&target.getPort()!=80)){reply(client,403);return;}
                PublicDns.resolve(host);
                URI secure=new URI("https",null,host,-1,target.getPath(),target.getQuery(),null);
                client.getOutputStream().write(("HTTP/1.1 307 Temporary Redirect\r\nLocation: "+secure.toASCIIString()+"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));return;
            }
            if(!request[0].equals("CONNECT")){reply(client,405);return;}
            int colon=request[1].lastIndexOf(':');if(colon<=0||!request[1].substring(colon+1).equals("443")){reply(client,403);return;}
            String host=request[1].substring(0,colon);if(!permitted(host)){reply(client,403);return;}
            Socket upstream=null;
            List<InetAddress> addresses=PublicDns.resolve(host);
            // Domestic media sites may reject overseas proxy egress. Try an app-scoped
            // underlying network first; never change or bind the phone's global network.
            Network direct=domesticHost(host)?directNetwork():null;
            if(direct!=null){
                List<InetAddress> local=new ArrayList<>();try{for(InetAddress ip:direct.getAllByName(host))if(PublicDns.allowed(ip))local.add(ip);}catch(Exception ignored){}
                if(local.isEmpty())local=addresses;
                for(InetAddress address:local){Socket candidate=direct.getSocketFactory().createSocket();try{candidate.connect(new InetSocketAddress(address,443),6000);upstream=candidate;break;}catch(IOException e){candidate.close();}}
            }
            for(boolean explicitVpn:new boolean[]{false,true}){
                if(upstream!=null)break;
                for(InetAddress address:addresses){
                    Socket candidate=upstreamSocket(explicitVpn);try{candidate.connect(new InetSocketAddress(address,443),6000);upstream=candidate;break;}catch(IOException e){candidate.close();}
                }
                if(upstream!=null||vpn()==null)break;
            }
            if(upstream==null){reply(client,502);return;}
            try(Socket remote=upstream){
                remote.setSoTimeout(65000);client.setSoTimeout(65000);
                client.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.US_ASCII));client.getOutputStream().flush();
                Future<?> reverse=workers.submit(()->{try{copy(remote.getInputStream(),client.getOutputStream());}catch(IOException ignored){}finally{try{client.shutdownOutput();}catch(IOException ignored){}}});
                try{copy(input,remote.getOutputStream());remote.shutdownOutput();reverse.get(65,TimeUnit.SECONDS);}finally{reverse.cancel(true);}
            }
        }catch(Exception ignored){}
    }
    private static void copy(InputStream input,OutputStream output) throws IOException {byte[] buffer=new byte[32768];int n;while((n=input.read(buffer))!=-1){output.write(buffer,0,n);output.flush();}}
    private static void reply(Socket client,int status) throws IOException {client.getOutputStream().write(("HTTP/1.1 "+status+" Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));client.getOutputStream().flush();}
}
