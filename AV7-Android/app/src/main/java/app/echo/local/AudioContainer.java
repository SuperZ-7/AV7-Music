package app.echo.local;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Detect the container bytes, not the private storage suffix or a provider's generic MIME. */
final class AudioContainer {
    static String extension(File file,String originalName)throws IOException {
        byte[] bytes=new byte[4096];int count=0;
        try(InputStream in=new FileInputStream(file)){int n;while(count<bytes.length&&(n=in.read(bytes,count,bytes.length-count))!=-1)count+=n;}
        String detected=detect(bytes,count);if(!detected.isEmpty())return detected;
        String name=originalName==null?"":originalName;int dot=name.lastIndexOf('.');
        String suffix=dot<0?"":name.substring(dot+1).toLowerCase(Locale.ROOT);
        return suffix.matches("mp3|m4a|aac|flac|wav|ogg|opus|webm|mp4|aiff|aif|wma|amr|3gp|mka")?suffix:"";
    }
    static String detect(byte[] b,int n) {
        if(at(b,n,0,"fLaC"))return "flac";
        if(at(b,n,0,"RIFF")&&at(b,n,8,"WAVE"))return "wav";
        if(at(b,n,0,"FORM")&&(at(b,n,8,"AIFF")||at(b,n,8,"AIFC")))return "aiff";
        if(at(b,n,4,"ftyp"))return "m4a";
        if(at(b,n,0,"OggS"))return new String(b,0,n,StandardCharsets.ISO_8859_1).contains("OpusHead")?"opus":"ogg";
        if(at(b,n,0,"#!AMR"))return "amr";
        if(n>=4&&(b[0]&255)==0x1a&&(b[1]&255)==0x45&&(b[2]&255)==0xdf&&(b[3]&255)==0xa3)
            return new String(b,0,n,StandardCharsets.ISO_8859_1).contains("webm")?"webm":"mka";
        if(n>=16&&(b[0]&255)==0x30&&(b[1]&255)==0x26&&(b[2]&255)==0xb2&&(b[3]&255)==0x75)return "wma";
        if(n>=2&&(b[0]&255)==255&&((b[1]&255)&0xf6)==0xf0)return "aac";
        if(at(b,n,0,"ID3")||(n>=3&&(b[0]&255)==255&&((b[1]&255)&0xe0)==0xe0&&((b[1]&255)&0x18)!=0x08&&((b[1]&255)&6)==2))return "mp3";
        return "";
    }
    private static boolean at(byte[] b,int n,int offset,String text){
        if(n<offset+text.length())return false;for(int i=0;i<text.length();i++)if((b[offset+i]&255)!=text.charAt(i))return false;return true;
    }
}
