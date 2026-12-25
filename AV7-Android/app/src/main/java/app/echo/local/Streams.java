package app.echo.local;

import java.io.*;

/** Avoid newer java.io methods missing on the Android 8 minimum runtime. */
public final class Streams {
    private Streams() {}
    public static byte[] read(InputStream input, long limit) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream(); copy(input,out,limit); return out.toByteArray();
    }
    public static long copy(InputStream input, OutputStream output, long limit) throws IOException {
        if(input==null||output==null)throw new IOException("无法打开文件");
        byte[] buffer=new byte[65536];long total=0;int count;
        while((count=input.read(buffer))!=-1){total+=count;if(total>limit)throw new IOException("文件超过大小限制");output.write(buffer,0,count);}
        return total;
    }
}
