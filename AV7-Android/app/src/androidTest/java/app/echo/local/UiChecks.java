package app.echo.local;

import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import java.io.File;
import java.io.FileOutputStream;

/** Visual checks limited to ECHO screens; no file imports, playback or API requests. */
final class UiChecks {
    static void run(Instrumentation test) throws Exception {
        MainActivity activity=(MainActivity)test.startActivitySync(new Intent(test.getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        java.lang.reflect.Field page=MainActivity.class.getDeclaredField("page");page.setAccessible(true);
        java.lang.reflect.Method render=MainActivity.class.getDeclaredMethod("render");render.setAccessible(true);
        java.lang.reflect.Field chosen=MainActivity.class.getDeclaredField("assistantSongId");chosen.setAccessible(true);
        java.lang.reflect.Field draft=MainActivity.class.getDeclaredField("assistantQuestion");draft.setAccessible(true);
        test.runOnMainSync(()->{try{chosen.set(activity,"c272277d-d53a-475e-9b61-64fecb3d5a61");draft.set(activity,TracklistChecks.SAMPLE);page.set(activity,"资料助手");render.invoke(activity);}catch(Exception e){throw new RuntimeException(e);}});
        test.waitForIdleSync();
        test.runOnMainSync(()->{Button preview=find(activity.getWindow().getDecorView(),"识别并预览曲目表");if(preview==null)throw new AssertionError("Paste tracklist preview button missing");preview.performClick();});
        test.waitForIdleSync();Thread.sleep(350);save(test,activity,"ui-tracklist-preview.png");
        test.getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);test.waitForIdleSync();
        String[] pages={"音乐库","统计","导入","资料助手","设置"};
        for(int i=0;i<pages.length;i++){
            String target=pages[i];test.runOnMainSync(()->{try{page.set(activity,target);render.invoke(activity);}catch(Exception e){throw new RuntimeException(e);}});
            test.waitForIdleSync();Thread.sleep(350);save(test,activity,"ui-"+i+".png");
        }
        test.runOnMainSync(()->{Button config=find(activity.getWindow().getDecorView(),"已保存的 API 配置");if(config==null)throw new AssertionError("Saved API config button missing");config.performClick();});
        test.waitForIdleSync();Thread.sleep(350);save(test,activity,"ui-api.png");
        test.getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);test.waitForIdleSync();
        test.runOnMainSync(()->{Button login=find(activity.getWindow().getDecorView(),"YouTube 登录与验证");if(login==null)throw new AssertionError("YouTube login entry missing");login.performClick();});
        test.waitForIdleSync();Thread.sleep(350);save(test,activity,"ui-youtube-login.png");
        test.getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);test.waitForIdleSync();
        test.runOnMainSync(()->{try{page.set(activity,"音乐库");draft.set(activity,"");render.invoke(activity);}catch(Exception e){throw new RuntimeException(e);}});
    }
    private static Button find(View view,String text){if(view instanceof Button&&text.contentEquals(((Button)view).getText()))return (Button)view;if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){Button found=find(group.getChildAt(i),text);if(found!=null)return found;}}return null;}
    private static void save(Instrumentation test,MainActivity activity,String name)throws Exception{
        Bitmap bitmap=test.getUiAutomation().takeScreenshot();if(bitmap==null)throw new AssertionError("Screenshot unavailable");
        try(FileOutputStream out=new FileOutputStream(new File(activity.getFilesDir(),name))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}finally{bitmap.recycle();}
    }
}
