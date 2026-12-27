package cn.liuying.player;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;
import jcifs.CIFSContext;
import jcifs.smb.SmbFile;

final class WatchTools {
    static final int PICK=171;
    final Watch a;
    final SharedPreferences progress,settings;
    final TextView text;
    long until,offset,heartbeat,seen;
    boolean endAfter,pipEntering;
    SubtitleTrack track;
    int subtitleVersion;
    final Runnable alarm=this::checkAlarm;
    final Runnable caption=this::render;
    WatchTools(Watch app,FrameLayout root){
        a=app;progress=a.getSharedPreferences("progress",0);settings=a.getSharedPreferences("settings",0);
        until=a.getIntent().getLongExtra("timer",0);
        text=new TextView(a);text.setGravity(Gravity.CENTER);text.setTextColor(Color.WHITE);
        text.setMaxLines(4);text.setShadowLayer(6,1,2,Color.BLACK);text.setBackgroundColor(0x72000000);
        text.setPadding(a.dp(8),a.dp(2),a.dp(8),a.dp(2));text.setVisibility(View.GONE);
        root.addView(text,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER_HORIZONTAL|Gravity.BOTTOM));
        position();if(until>0)a.ui.post(alarm);
    }
    // Same-process playback restart. Keep parsed captions out of the Intent byte payload.
    static final class Captions extends Binder {
        final SubtitleTrack cues;
        Captions(SubtitleTrack cues){this.cues=cues;}
    }
    void saveOptions(Intent result){
        Bundle values=new Bundle();
        values.putBoolean("endAfter",endAfter);
        if(track!=null){values.putBinder("captions",new Captions(track));values.putLong("offset",offset);}
        values.putInt("audio",a.video.getAudioTrack());values.putInt("sub",a.video.getSpuTrack());
        values.putLong("audioDelay",a.video.getAudioDelay());values.putLong("subDelay",a.video.getSpuDelay());
        result.putExtra("options",values);
    }
    void restoreOptions(){
        Bundle values=a.getIntent().getBundleExtra("options");
        if(values==null)return;
        endAfter=values.getBoolean("endAfter");
        int audio=values.getInt("audio"),sub=values.getInt("sub");
        if(audio>=0&&a.video.getAudioTrack()!=audio)a.video.setAudioTrack(audio);
        if(sub>=-1&&a.video.getSpuTrack()!=sub)a.video.setSpuTrack(sub);
        a.video.setAudioDelay(values.getLong("audioDelay"));a.video.setSpuDelay(values.getLong("subDelay"));
        IBinder captions=values.getBinder("captions");
        if(captions instanceof Captions){display(((Captions)captions).cues);offset=values.getLong("offset");}
        a.getIntent().removeExtra("options");
    }
    void position(){
        boolean pip=a.isInPictureInPictureMode();
        text.setTextSize(pip?10:settings.getInt("captionSize",19));
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)text.getLayoutParams();
        int bottom=pip?6:a.controls!=null&&a.controls.getVisibility()==View.VISIBLE?154:32;
        FrameLayout.LayoutParams picture=(FrameLayout.LayoutParams)a.picture.getLayoutParams();
        lp.setMargins(a.dp(8),0,a.dp(8)+picture.rightMargin,a.dp(bottom)+picture.bottomMargin);
        text.setLayoutParams(lp);
    }
    void menu(){
        a.stopCountdown();
        String timer=endAfter?"本集结束":until<=0?"未开启":Playback.stamp(until-SystemClock.elapsedRealtime());
        new AlertDialog.Builder(a).setTitle("播放工具").setItems(new String[]{
            "添加书签   ·   "+Playback.stamp(now()),"我的书签   ·   "+notes().length(),"外挂字幕",
            "定时关闭   ·   "+timer,"画中画","手势说明","切换音轨","内嵌字幕","音轨同步","内嵌字幕同步",
            a.vr.active()?"VR 观看设置":"画面比例   ·   "+PlayerOptions.RATIOS[PlayerOptions.aspect(settings)],
            "解码方式   ·   "+(a.software?"软件解码":"硬件优先")},(d,i)->{
                switch(i){
                    case 0:editNote(-1,now(),"");break;
                    case 1:showNotes();break;
                    case 2:subtitles();break;
                    case 3:sleep();break;
                    case 4:mini();break;
                    case 5:a.help();break;
                    case 6:PlayerOptions.tracks(a,true);break;
                    case 7:PlayerOptions.tracks(a,false);break;
                    case 8:PlayerOptions.delay(a,true);break;
                    case 9:PlayerOptions.delay(a,false);break;
                    case 10:if(a.vr.active())a.vr.button.performClick();else PlayerOptions.showAspect(a);break;
                    case 11:PlayerOptions.decoder(a);break;
                }
            }).show();
    }
    long now(){
        if(a.ended)return Math.max(0,a.duration-1);
        return a.pending>=0?a.pending:Math.max(0,a.video.getTime());
    }
    void notice(String s){Toast.makeText(a,s,Toast.LENGTH_SHORT).show();}
    JSONArray notes(){
        try{return new JSONArray(progress.getString("notes:"+a.key,"[]"));}catch(Exception e){return new JSONArray();}
    }
    void save(JSONArray notes){progress.edit().putString("notes:"+a.key,notes.toString()).apply();}
    void note(int index,long time,String label){
        JSONArray list=notes();
        try{
            JSONArray entry=new JSONArray().put(time).put(label);
            if(index<0)list.put(entry);else list.put(index,entry);
            save(list);
        }catch(JSONException e){notice("保存失败");}
    }
    void editNote(int index,long time,String label){
        if(!a.started){notice("请等视频开始播放");return;}
        EditText field=new EditText(a);field.setHint("备注（可选）");field.setText(label);
        field.setSingleLine();field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(160)});
        AlertDialog.Builder dialog=new AlertDialog.Builder(a).setTitle("书签   "+Playback.stamp(time)).setView(field)
            .setNegativeButton("取消",null).setPositiveButton("保存",(d,i)->{note(index,time,field.getText().toString().trim());notice("书签已保存");});
        if(index>=0)dialog.setNeutralButton("删除",(d,i)->{JSONArray list=notes();list.remove(index);save(list);});
        dialog.show();
    }
    void showNotes(){
        JSONArray items=notes();
        if(items.length()==0){notice("在播放工具中添加第一个书签");return;}
        String[] labels=new String[items.length()];
        for(int i=0;i<labels.length;i++){
            JSONArray entry=items.optJSONArray(i);
            labels[i]=Playback.stamp(entry.optLong(0))+"    "+entry.optString(1);
        }
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("书签 · 长按可编辑").setItems(labels,(d,i)->{
            jumpNote(items.optJSONArray(i).optLong(0));
        }).setNegativeButton("关闭",null).create();
        dialog.getListView().setOnItemLongClickListener((p,v,i,id)->{
            dialog.dismiss();JSONArray entry=items.optJSONArray(i);editNote(i,entry.optLong(0),entry.optString(1));return true;
        });
        dialog.show();
    }
    void jumpNote(long time){
        if(a.ended){a.bookmarkStart=time;a.change(0);}else {a.jump(time);a.show();}
    }
    void sleep(){
        int[] minutes={0,-1,10,20,30,45,60,90,120};
        String[] names={"关闭定时","播完本集退出","10 分钟","20 分钟","30 分钟","45 分钟","60 分钟","90 分钟","120 分钟"};
        new AlertDialog.Builder(a).setTitle("定时退出播放").setItems(names,(d,i)->{
            endAfter=minutes[i]<0;
            schedule(minutes[i]>0?SystemClock.elapsedRealtime()+minutes[i]*60000L:0);
            notice(names[i]);if(endAfter&&a.ended)a.finish();
        }).show();
    }
    void schedule(long deadline){until=deadline;a.ui.removeCallbacks(alarm);checkAlarm();}
    void checkAlarm(){
        a.ui.removeCallbacks(alarm);
        if(until<=0||a.isFinishing())return;
        long left=until-SystemClock.elapsedRealtime();
        if(left<=0){a.finish();return;}
        a.ui.postDelayed(alarm,Math.min(left,30000));
    }
    void meter(){
        long clock=SystemClock.elapsedRealtime();
        if(a.foreground&&a.started&&!a.dragging&&!a.ended&&a.video!=null&&a.video.isPlaying()){
            if(heartbeat>0)seen+=Math.min(1200,clock-heartbeat);
            heartbeat=clock;
        }else heartbeat=0;
    }
    void flush(SharedPreferences.Editor editor){
        if(seen<=0)return;
        String key="watched:"+a.key;
        editor.putLong(key,progress.getLong(key,0)+seen);seen=0;
    }
    void mini(){
        if(a.partialPlayback){notice("请等分片索引完成后再开启小窗");return;}
        if(!a.started||a.ended||!a.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)){
            notice("请在支持画中画的设备上播放时开启");return;
        }
        a.gestures.cancel();a.hideControls();
        pipEntering=true;
        try{
            org.videolan.libvlc.interfaces.IMedia.VideoTrack current=a.video.getCurrentVideoTrack();
            float ratio=16/9f;
            if(current!=null&&current.width>0&&current.height>0){
                ratio=current.width/(float)current.height;
                if(current.orientation>=4)ratio=1f/ratio;
            }
            ratio=Playback.clamp(ratio,0.42f,2.38f);
            PictureInPictureParams.Builder builder=new PictureInPictureParams.Builder()
                .setAspectRatio(new android.util.Rational(Math.round(1000*ratio),1000));
            Rect source=new Rect();
            if(a.picture.getGlobalVisibleRect(source)){
                int dx=Math.max(0,Math.round((source.width()-source.height()*ratio)/2));
                int dy=Math.max(0,Math.round((source.height()-source.width()/ratio)/2));
                source.inset(dx,dy);if(!source.isEmpty())builder.setSourceRectHint(source);
            }
            PictureInPictureParams params=builder.build();
            if(a.enterPictureInPictureMode(params)){
                a.ui.postDelayed(()->{pipEntering=false;if(!a.isInPictureInPictureMode()&&!a.hasWindowFocus())a.leavePlayback();},1200);
                return;
            }
        }catch(RuntimeException ignored){}
        pipEntering=false;a.show();notice("请在系统设置中允许流影使用画中画");
    }
    void subtitles(){
        String[] options={"从本机选择字幕","从视频所在的 SMB 文件夹选择","字号   ·   "+settings.getInt("captionSize",19),
            "时间调整   ·   "+offset+" 毫秒","关闭外挂字幕"};
        new AlertDialog.Builder(a).setTitle("外挂字幕 · SRT / VTT / ASS").setItems(options,(d,i)->{
            switch(i){
                case 0:
                    try{a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),PICK);}
                    catch(ActivityNotFoundException e){notice("没有可用的文件选择器");}break;
                case 1:remote();break;
                case 2:
                    int[] sizes={14,16,19,22,26,30};
                    new AlertDialog.Builder(a).setTitle("字幕字号").setItems(new String[]{"14","16","19","22","26","30"},(x,n)->{
                        settings.edit().putInt("captionSize",sizes[n]).apply();position();
                    }).show();break;
                case 3:delay();break;
                case 4:subtitleVersion++;display(null);break;
            }
        }).show();
    }
    void delay(){
        final long old=offset;
        LinearLayout panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);
        TextView label=new TextView(a);label.setGravity(Gravity.CENTER);panel.addView(label);
        Runnable update=()->label.setText(offset+" 毫秒（正值延后）");update.run();
        LinearLayout row=new LinearLayout(a);panel.addView(row);
        for(int delta:new int[]{-1000,-100,0,100,1000}){
            Button btn=new Button(a);btn.setTextSize(12);btn.setText(delta==0?"归零":delta>0?"+"+delta:""+delta);
            btn.setPadding(0,0,0,0);btn.setOnClickListener(v->{offset=delta==0?0:offset+delta;update.run();});
            row.addView(btn,new LinearLayout.LayoutParams(0,-2,1));
        }
        new AlertDialog.Builder(a).setTitle("调整字幕时间").setView(panel)
            .setPositiveButton("完成",null).setNegativeButton("取消",(d,i)->offset=old).show();
    }
    void remote(){
        String source=a.getIntent().getStringExtra("sourcePath");
        if(source==null||!source.startsWith("smb:")||a.auth==null){notice("当前视频来自本机");return;}
        String folder=VideoFiles.parent(source);
        CIFSContext auth=a.auth;
        AlertDialog dialog=new AlertDialog.Builder(a).setMessage("查找同目录字幕…").setNegativeButton("取消",null).show();
        a.work.execute(()->{
            List<String> names=new ArrayList<>();boolean problem=false;
            try(SmbFile parent=new SmbFile(folder,auth)){
                for(SmbFile file:parent.listFiles())try(SmbFile child=file){
                    String name=child.getName();
                    if(name.matches("(?i).+\\.(srt|vtt|ass|ssa)")&&name.indexOf('/')<0&&VideoFiles.simplePath(name))names.add(name);
                }
            }catch(Exception e){problem=true;}
            boolean failed=problem;
            String stem=source.substring(folder.length());int at=stem.lastIndexOf('.');
            String base=at>0?stem.substring(0,at):stem;
            names.sort(Comparator.comparing((String s)->!s.startsWith(base)).thenComparing(Natural::compare));
            a.runOnUiThread(()->{
                if(a.isFinishing()||a.isDestroyed()||!dialog.isShowing())return;
                dialog.dismiss();
                if(failed||names.isEmpty()){notice(failed?"读取目录失败":"同目录没有支持的字幕");return;}
                new AlertDialog.Builder(a).setTitle("选择字幕").setItems(names.toArray(new String[0]),(d,i)->load(null,folder+names.get(i))).show();
            });
        });
    }
    void load(Uri uri,String path){
        int version=++subtitleVersion;
        CIFSContext auth=a.auth;
        a.work.execute(()->{
            SubtitleTrack cues=null;
            try(SmbFile remote=path==null?null:new SmbFile(path,auth);
                InputStream stream=remote==null?a.getContentResolver().openInputStream(uri):remote.getInputStream()){
                cues=SubtitleTrack.read(stream);
            }catch(Exception ignored){}
            SubtitleTrack result=cues;
            a.runOnUiThread(()->{
                if(version!=subtitleVersion||a.isDestroyed()||a.isFinishing())return;
                if(result==null)notice("字幕读取失败，请选择 4 MB 以内的 SRT、VTT 或 ASS 文件");
                else{display(result);notice("已加载 "+result.lines.size()+" 条字幕");}
            });
        });
    }
    void display(SubtitleTrack value){
        if(value!=null&&a.video!=null&&a.video.getSpuTrack()>=0)a.video.setSpuTrack(-1);
        track=value;offset=0;a.ui.removeCallbacks(caption);text.setVisibility(View.GONE);render();
    }
    void render(){
        if(track==null||a.video==null||a.isFinishing())return;
        String line=a.ended||a.dragging?"":track.at(now()-offset);
        if(!line.contentEquals(text.getText()))text.setText(line);
        text.setVisibility(line.isEmpty()?View.GONE:View.VISIBLE);
        a.ui.postDelayed(caption,100);
    }
}
