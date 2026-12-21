package cn.liuying.player;

import android.graphics.*;
import android.view.*;

/** Proportional position even when folders and files restart the alphabet. */
final class FastRail extends View {
    final Main app;
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    int top,count,shown,target;
    boolean held;
    final Runnable reload=()->refreshImages();
    void refreshImages(){
        if(!app.isDestroyed()&&!held&&app.preview&&!app.fastScroll)app.rows.notifyDataSetChanged();
    }
    FastRail(Main a){super(a);app=a;paint.setTextAlign(Paint.Align.CENTER);}
    boolean available(){return count>=24&&count>shown&&shown>0&&getHeight()>app.dp(75);}
    void track(int first,int visible,int total){
        top=first;shown=visible;count=total;
        if(held&&total<24)release();
        invalidate();
    }
    float fraction(){return (held?target:top)/(float)Math.max(1,count-shown);}
    int range(){return Math.max(1,getHeight()-app.dp(46));}
    protected void onDraw(Canvas c){
        if(!available())return;
        int w=getWidth(),d=app.dp(4);
        float y=app.dp(23)+range()*Math.min(1,fraction());
        paint.setColor(held?app.mint:0xb16ba49f);
        c.drawRoundRect(w-(held?2:1)*d,y-5*d,w,y+5*d,d,d,paint);
        if(!held||app.visible.isEmpty())return;
        int index=Math.min(target,app.visible.size()-1);
        String spell=app.visible.get(index).spell;
        String letter=letter(spell);
        boolean alpha=!app.shelf.fixedOrder()&&app.sort<2;
        String label=alpha?letter:Integer.toString(index+1);
        float x=w-app.dp(56);
        paint.setColor(0xf4204849);c.drawRoundRect(x-app.dp(34),y-5*d,x+app.dp(34),y+5*d,app.dp(14),app.dp(14),paint);
        paint.setTextSize(app.dp(alpha?21:15));paint.setColor(app.mint);
        c.drawText(label,x,y-(paint.ascent()+paint.descent())/2,paint);
    }
    static String letter(String spell){
        if(spell.isEmpty())return "#";
        char c=Character.toUpperCase(spell.charAt(0));
        return c>='A'&&c<='Z'?String.valueOf(c):"#";
    }
    void jump(){
        java.util.SortedMap<String,Integer> first=new java.util.TreeMap<>();
        for(int i=0;i<app.visible.size();i++){
            Library.Item v=app.visible.get(i);
            first.putIfAbsent((v.directory()?"文件夹  ·  ":"视频  ·  ")+letter(v.spell),i);
        }
        if(first.isEmpty())return;
        String[] labels=first.keySet().toArray(new String[0]);
        new android.app.AlertDialog.Builder(app).setTitle("首字母定位").setItems(labels,(d,i)->{
            if(!app.busy)app.list.setSelectionFromTop(first.get(labels[i]),0);
        }).setNegativeButton("取消",null).show();
    }
    void release(){
        held=false;app.fastScroll=false;invalidate();
        // A synchronous adapter refresh here would restore the pre-drag first row
        // before GridView gets a chance to lay out the last requested selection.
        removeCallbacks(reload);
        if(app.preview)postDelayed(reload,100);
    }
    public boolean onTouchEvent(MotionEvent event){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            float thumb=app.dp(23)+range()*Math.min(1,fraction());
            int hit=Math.abs(event.getY()-thumb)<=app.dp(26)?16:8;
            if(!available()||event.getX()<getWidth()-app.dp(hit)||app.busy)return false;
            getParent().requestDisallowInterceptTouchEvent(true);held=true;
            removeCallbacks(reload);
            app.photos.getQueue().clear();app.fastScroll=true;
        }
        if(!held)return false;
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)release();
        else{
            float f=Playback.clamp((event.getY()-app.dp(23))/range(),0,1);
            target=Math.round(f*Math.max(0,count-shown));
            app.list.setSelection(f==1?count-1:target);invalidate();
        }
        return true;
    }
}
