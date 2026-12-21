package cn.liuying.player;

import android.app.*;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.widget.*;
import org.videolan.libvlc.MediaPlayer;
import java.util.*;
import java.util.function.IntConsumer;

final class PlayerOptions {
    static final float[] RATES={0.25f,0.5f,0.75f,1f,1.25f,1.5f,1.75f,2f,2.5f,3f,3.5f,4f};
    static final String[] BUFFERS={"轻快 · 150 毫秒","均衡 · 280 毫秒","稳定 · 800 毫秒","弱网 · 1.5 秒"};
    static final int[] MILLIS={150,280,800,1500};
    static final String[] RATIOS={"适应屏幕","等比铺满","拉伸填充","16:9","4:3","原始尺寸"};
    static final MediaPlayer.ScaleType[] SCALE={MediaPlayer.ScaleType.SURFACE_BEST_FIT,
        MediaPlayer.ScaleType.SURFACE_FIT_SCREEN,MediaPlayer.ScaleType.SURFACE_FILL,
        MediaPlayer.ScaleType.SURFACE_16_9,MediaPlayer.ScaleType.SURFACE_4_3,MediaPlayer.ScaleType.SURFACE_ORIGINAL};
    static int option(SharedPreferences prefs,String key,int size,int fallback){
        int i=prefs.getInt(key,fallback);
        return i>=0&&i<size?i:fallback;
    }
    static int buffer(SharedPreferences prefs){return option(prefs,"buffer",MILLIS.length,1);}
    static int aspect(SharedPreferences prefs){return option(prefs,"aspect",SCALE.length,0);}
    static String rate(float f){return (f==(int)f?String.valueOf((int)f):Float.toString(f))+"×";}
    static void choose(Activity a,String title,String[] names,int index,IntConsumer select){
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(title).setSingleChoiceItems(names,index,
            (d,i)->{d.dismiss();select.accept(i);}).setNegativeButton("取消",null).show();
        if(index>0)dialog.getListView().setSelection(Math.max(0,index-2));
    }
    static void speed(Activity a,float current,IntConsumer select){
        String[] names=new String[RATES.length];int checked=3;
        for(int i=0;i<RATES.length;i++){names[i]=rate(RATES[i]);if(current==RATES[i])checked=i;}
        choose(a,"播放速度",names,checked,select);
    }
    static void applyAspect(Watch a,int index){
        a.transform(1,0,0);
        a.video.setVideoScale(SCALE[index]);
    }
    static void showAspect(Watch a){
        SharedPreferences prefs=a.tools.settings;
        choose(a,"画面比例",RATIOS,aspect(prefs),i->{
            prefs.edit().putInt("aspect",i).apply();
            if(a.video!=null)applyAspect(a,i);
        });
    }
    static void decoder(Watch a){
        boolean soft=a.software;
        new AlertDialog.Builder(a).setTitle("本片解码方式")
            .setMessage((soft?"当前使用软件解码。":"当前优先使用硬件解码。")+"切换会从当前位置重新打开本片，保留这次选择。软件解码更耗电，适合有声音但黑屏或花屏的视频。")
            .setPositiveButton(soft?"硬件优先":"软件解码",(d,n)->a.switchDecoder(!soft))
            .setNeutralButton("跟随默认",(d,n)->a.switchDecoder(null)).setNegativeButton("取消",null).show();
    }
    static void tracks(Watch a,boolean audio){
        MediaPlayer p=a.video;
        if(p==null||!a.started){a.tools.notice("请等视频开始播放");return;}
        MediaPlayer.TrackDescription[] tracks=audio?p.getAudioTracks():p.getSpuTracks();
        int selected=audio?p.getAudioTrack():p.getSpuTrack();
        List<Integer> ids=new ArrayList<>();List<String> labels=new ArrayList<>();
        if(!audio){ids.add(-1);labels.add("关闭内嵌字幕");}
        if(tracks!=null)for(MediaPlayer.TrackDescription t:tracks){
            if(t==null||t.id<0)continue;
            ids.add(t.id);
            labels.add(t.name==null||t.name.trim().isEmpty()?(audio?"音轨 ":"字幕 ")+ids.size():t.name);
        }
        if(ids.size()==(audio?0:1)){a.tools.notice(audio?"没有可选的音轨":"本片没有内嵌字幕");return;}
        choose(a,audio?"切换音轨":"内嵌字幕",labels.toArray(new String[0]),ids.indexOf(selected),i->{
            if(a.video==null)return;
            int id=ids.get(i);
            if(!(audio?p.setAudioTrack(id):p.setSpuTrack(id))){a.tools.notice("无法切换此轨道");return;}
            if(!audio&&id>=0){a.tools.subtitleVersion++;a.tools.display(null);}
        });
    }
    static void delay(Watch a,boolean audio){
        MediaPlayer p=a.video;
        if(p==null||!a.started)return;
        if(!audio&&p.getSpuTrack()<0){a.tools.notice("请先选择内嵌字幕");return;}
        long old=(audio?p.getAudioDelay():p.getSpuDelay())/1000;
        long[] ms={old};
        LinearLayout panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);
        TextView value=new TextView(a);value.setGravity(Gravity.CENTER);value.setTextColor(a.accent);
        panel.addView(value,-1,a.dp(42));
        Runnable update=()->value.setText(ms[0]+" 毫秒 · 正值延后");update.run();
        LinearLayout row=new LinearLayout(a);panel.addView(row);
        for(int delta:new int[]{-1000,-100,0,100,1000}){
            Button b=new Button(a);b.setTextSize(12);b.setPadding(0,0,0,0);
            b.setText(delta==0?"归零":delta>0?"+"+delta:""+delta);
            b.setOnClickListener(v->{
                ms[0]=delta==0?0:Math.max(-60000,Math.min(60000,ms[0]+delta));update.run();
            });
            row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        }
        new AlertDialog.Builder(a).setTitle(audio?"音轨同步":"内嵌字幕同步").setView(panel)
            .setPositiveButton("应用",(d,i)->{
                if(a.video!=null&&!(audio?p.setAudioDelay(ms[0]*1000):p.setSpuDelay(ms[0]*1000)))a.tools.notice("本片不支持此调整");
            }).setNegativeButton("取消",null).show();
    }
}
