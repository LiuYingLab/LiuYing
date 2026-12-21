package cn.liuying.player;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import cn.liuying.player.Library.Item;

final class Wall extends LinearLayout {
    final Main app;
    final FrameLayout art;
    final ImageView picture;
    final TextView name,duration,more,badge;
    final ProgressBar progress;
    Wall(Main a){
        super(a);app=a;setOrientation(VERTICAL);
        art=new FrameLayout(a);a.surface(art,0xff203142);art.setClipToOutline(true);addView(art,-1,a.dp(92));
        picture=new ImageView(a);art.addView(picture,-1,-1);
        duration=a.label("",10,Color.WHITE);duration.setPadding(a.dp(4),a.dp(1),a.dp(4),a.dp(1));
        duration.setBackgroundColor(0xb3081018);
        art.addView(duration,new FrameLayout.LayoutParams(-2,-2,Gravity.RIGHT|Gravity.BOTTOM));
        badge=a.label("",13,a.mint);badge.setGravity(Gravity.CENTER);
        art.addView(badge,new FrameLayout.LayoutParams(a.dp(26),a.dp(26),Gravity.LEFT|Gravity.TOP));
        progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);progress.setProgressTintList(android.content.res.ColorStateList.valueOf(a.mint));
        addView(progress,-1,a.dp(5));
        LinearLayout caption=a.box(false);addView(caption,-1,-2);
        name=a.label("",13,0xfff2f7fb);name.setLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setPadding(a.dp(2),0,0,0);caption.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        more=a.label("",12,a.muted);a.symbol(more,R.drawable.ic_more,a.muted);
        more.setGravity(Gravity.CENTER);more.setContentDescription("视频选项");more.setFocusable(false);
        more.setOnClickListener(v->{if(!app.busy)app.manage((Item)getTag());});
        caption.addView(more,a.dp(26),a.dp(36));
    }
    @Override protected void onMeasure(int width,int height){
        art.getLayoutParams().height=Math.max(app.dp(58),MeasureSpec.getSize(width)*9/16);
        super.onMeasure(width,height);
    }
    void updateDuration(Item item){
        long total=app.tools.length(item),pos=Shelf.number(app.marks,item.id);
        duration.setText(item.directory()?"文件夹":Shelf.done(app.marks,item.id)?"已看完":total>0?
            Playback.stamp(total).replaceFirst("^0:",""):pos>0?Playback.stamp(pos):android.text.format.Formatter.formatFileSize(app,item.size));
    }
    void bind(Item item){
        boolean dir=item.directory(),picking=app.files.active(),selected=app.files.selected.containsKey(item.id);
        setTag(item);setPressed(false);
        if(selected)app.surface(this,0xff1e4847);else setBackground(app.pressBackground());
        name.setTextColor(dir?app.mint:0xfff2f7fb);name.setTextSize(app.columns==4?11:13);
        name.setText(item.name);
        more.setVisibility(dir||picking?GONE:VISIBLE);
        boolean done=!dir&&Shelf.done(app.marks,item.id);
        long total=app.tools.length(item),pos=Shelf.number(app.marks,item.id);
        boolean fav=Shelf.favorite(app.marks,item.id);
        badge.setText(dir?"":picking?(selected?"☑":"☐"):fav?"★":"");
        badge.setVisibility(badge.length()>0?VISIBLE:GONE);
        badge.setTextColor(picking?app.mint:0xffffcd66);app.surface(badge,0xbd071621);
        updateDuration(item);
        progress.setVisibility(!dir&&(done||total>0&&pos>0)?VISIBLE:INVISIBLE);
        progress.setProgress(done?1000:total>0?(int)Math.min(1000,1000*pos/total):0);
        picture.setScaleType(dir?ImageView.ScaleType.CENTER_INSIDE:ImageView.ScaleType.CENTER_CROP);
        picture.setImageResource(dir?R.drawable.folder:R.drawable.video);
        app.rows.bindImage(picture,item,!dir);
    }
}
