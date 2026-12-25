package app.echo.local;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import androidx.core.content.FileProvider;
import java.io.*;

/** Shares the installed APK only. App data, keys and music never enter this file. */
final class AppSharing {
    static File prepare(Context context)throws Exception {
        if(context.getApplicationInfo().splitSourceDirs!=null&&context.getApplicationInfo().splitSourceDirs.length>0)throw new IOException("当前版本是分包安装，请使用完整 AV7 安装包分享");
        String version=context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName;
        if(version==null||!version.matches("[A-Za-z0-9._-]+"))throw new IOException("安装包版本无效");
        File folder=new File(context.getCacheDir(),"share-apk");if(!folder.exists()&&!folder.mkdirs())throw new IOException("无法准备安装包");
        File target=new File(folder,"AV7-"+version+".apk"),staged=new File(folder,"installer.tmp");
        try {
            try(InputStream in=new FileInputStream(context.getApplicationInfo().sourceDir);FileOutputStream out=new FileOutputStream(staged)){
                Streams.copy(in,out,256L*1024*1024);out.getFD().sync();
            }
            if(!staged.renameTo(target))throw new IOException("无法保存分享安装包");
            return target;
        }finally{staged.delete();}
    }
    static Intent intent(Context context,File file)throws Exception {
        File folder=new File(context.getCacheDir(),"share-apk").getCanonicalFile();
        if(!folder.equals(file.getCanonicalFile().getParentFile())||!file.getName().matches("AV7-[A-Za-z0-9._-]+\\.apk")||!file.isFile())throw new IOException("安装包位置无效");
        Uri uri=FileProvider.getUriForFile(context,context.getPackageName()+".sharing",file);
        Intent share=new Intent(Intent.ACTION_SEND).setType("application/vnd.android.package-archive")
            .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        share.setClipData(android.content.ClipData.newRawUri("AV7 安装包",uri));return share;
    }
}
