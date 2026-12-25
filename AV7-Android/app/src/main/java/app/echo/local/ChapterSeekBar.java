package app.echo.local;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.widget.SeekBar;
import android.view.MotionEvent;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** Chapter marks follow the seek track; the full chapter list supplies accessible actions. */
public final class ChapterSeekBar extends SeekBar {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private JSONArray chapters;
    private long duration;
    private float downX;
    private boolean dragged;
    private Consumer<Long> onChapter;
    public ChapterSeekBar(Context context) { super(context); }
    public void setChapters(JSONArray value, long length, int color) {
        chapters=value; duration=length; paint.setColor(color); invalidate();
    }
    public void setOnChapter(Consumer<Long> listener) { onChapter=listener; }
    @Override public boolean performClick() { super.performClick(); return true; }
    @Override public boolean onTouchEvent(MotionEvent event) {
        if(event.getAction()==MotionEvent.ACTION_DOWN){downX=event.getX();dragged=false;}
        if(Math.abs(event.getX()-downX)>8*getResources().getDisplayMetrics().density)dragged=true;
        boolean result=super.onTouchEvent(event);
        if(event.getAction()==MotionEvent.ACTION_UP && !dragged && chapters!=null && duration>0 && onChapter!=null){
            float left=getPaddingLeft(),width=getWidth()-left-getPaddingRight(),closest=14*getResources().getDisplayMetrics().density;long chosen=-1;
            for(int i=0;i<chapters.length();i++){JSONObject t=chapters.optJSONObject(i);if(t==null)continue;long start=t.optLong("startMs",-1);if(start<0||start>duration)continue;float dist=Math.abs(event.getX()-(left+width*start/duration));if(dist<closest){closest=dist;chosen=start;}}
            if(chosen>=0){performClick();onChapter.accept(chosen);}
        }
        return result;
    }
    @Override protected synchronized void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if(chapters==null || duration<=0) return;
        float left=getPaddingLeft(), width=getWidth()-left-getPaddingRight();
        float y=getHeight()/2f, h=5*getResources().getDisplayMetrics().density;
        paint.setStrokeWidth(2*getResources().getDisplayMetrics().density);
        for(int i=0;i<chapters.length();i++) {
            JSONObject t=chapters.optJSONObject(i); if(t==null) continue;
            long start=t.optLong("startMs",-1); if(start<0 || start>duration) continue;
            float x=left+width*start/duration;
            canvas.drawLine(x,y-h,x,y+h,paint);
        }
    }
}
