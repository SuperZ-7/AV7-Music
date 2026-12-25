package app.echo.local;

import android.content.Context;
import android.content.Intent;
import android.content.pm.*;
import android.net.Uri;
import java.io.IOException;
import java.util.*;

/** Resolve generic HTTPS browsers first so installed video apps cannot capture login links. */
final class BrowserOpening {
    static List<ResolveInfo> browsers(Context context) {
        Intent generic=new Intent(Intent.ACTION_VIEW,Uri.parse("https://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE);
        List<ResolveInfo> result=new ArrayList<>();Set<String> seen=new HashSet<>();
        for(ResolveInfo info:context.getPackageManager().queryIntentActivities(generic,PackageManager.MATCH_DEFAULT_ONLY)){
            if(info.activityInfo!=null&&info.activityInfo.exported&&seen.add(info.activityInfo.packageName)&&!info.activityInfo.packageName.equals("com.google.android.youtube"))result.add(info);
        }
        ResolveInfo preferred=context.getPackageManager().resolveActivity(generic,PackageManager.MATCH_DEFAULT_ONLY);
        if(preferred!=null&&preferred.activityInfo!=null)for(int i=0;i<result.size();i++)if(result.get(i).activityInfo.packageName.equals(preferred.activityInfo.packageName)){Collections.swap(result,0,i);break;}
        return result;
    }
    static Intent intent(String url,String browser)throws IOException {
        Uri uri=Uri.parse(url);
        if(!"https".equals(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null||browser==null||browser.isEmpty()||browser.equals("com.google.android.youtube"))throw new IOException("无法在浏览器中打开此网址");
        return new Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(browser);
    }
}
