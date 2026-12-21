package cn.liuying.player;

import android.app.*;
import android.content.SharedPreferences;
import android.net.*;
import android.text.format.Formatter;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;
import java.util.regex.Pattern;

final class SettingsPanel {
    final Main a;
    final SharedPreferences prefs;
    final LinearLayout body;
    AlertDialog panel;
    SettingsPanel(Main a){
        this.a=a;prefs=a.prefs;body=a.box(true);body.setPadding(a.dp(12),0,a.dp(12),0);
    }
    void section(String name){
        TextView label=a.label(name,13,a.mint);
        label.setPadding(a.dp(12),a.dp(14),0,a.dp(6));body.addView(label,-1,-2);
    }
    void row(String title,String value,Runnable open){
        LinearLayout row=a.box(false);row.setBackground(a.pressBackground());
        row.setPadding(a.dp(12),a.dp(6),a.dp(10),a.dp(6));row.setMinimumHeight(a.dp(48));
        TextView name=a.label(title,16,0xffeff5fa);
        row.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        TextView detail=a.label(value,13,a.muted);detail.setGravity(Gravity.END);
        detail.setMaxWidth(a.dp(148));detail.setCompoundDrawablePadding(a.dp(6));
        android.graphics.drawable.Drawable arrow=a.getDrawable(R.drawable.ic_next).mutate();
        arrow.setTint(a.muted);arrow.setBounds(0,0,a.dp(17),a.dp(17));
        detail.setCompoundDrawablesRelative(null,null,arrow,null);
        row.addView(detail);row.setOnClickListener(v->{panel.dismiss();open.run();});body.addView(row,-1,-2);
    }
    void show(){
        section("播放");
        float rate=prefs.getFloat("defaultRate",1f);
        row("默认倍速",PlayerOptions.rate(rate),()->PlayerOptions.speed(a,rate,i->{
            prefs.edit().putFloat("defaultRate",PlayerOptions.RATES[i]).apply();a.settings();
        }));
        boolean auto=prefs.getBoolean("autoNext",true),soft=prefs.getBoolean("software",false);
        row("播完后",auto?"连续播放":"单集停止",()->PlayerOptions.choose(a,"播完后",new String[]{"连续播放","单集停止"},auto?0:1,i->{
            prefs.edit().putBoolean("autoNext",i==0).apply();a.settings();
        }));
        row("画面比例",PlayerOptions.RATIOS[PlayerOptions.aspect(prefs)],()->choose("画面比例","aspect",PlayerOptions.RATIOS,PlayerOptions.aspect(prefs)));
        row("默认解码",soft?"软件解码":"硬件优先",()->PlayerOptions.choose(a,"默认解码",new String[]{"硬件优先 · 推荐","软件解码 · 更耗电"},soft?1:0,i->{
            prefs.edit().putBoolean("software",i==1).apply();a.settings();
        }));
        row("播放缓冲",PlayerOptions.BUFFERS[PlayerOptions.buffer(prefs)],()->choose("缓冲越长，跳转可能越慢","buffer",PlayerOptions.BUFFERS,PlayerOptions.buffer(prefs)));
        boolean early=prefs.getBoolean("progressive",false);
        row("分片视频",early?"边播边建":"完整索引后播放",()->PlayerOptions.choose(a,"首次打开较慢的 SMB 分片视频",
            new String[]{"完整索引后播放 · 推荐","边播边建 · 先播已读片段，索引完成后短暂切换"},early?1:0,i->{
                prefs.edit().putBoolean("progressive",i==1).apply();a.settings();
            }));
        section("视频库");
        row("搜索与历史","范围和记录",a.discovery::menu);
        row("目录索引","查看与更新",a::indexSummary);
        row("存储空间","缓存和修复副本",this::storage);
        row("使用说明","流影 "+a.getAppVersion(),a::help);
        ScrollView scroll=new ScrollView(a);scroll.addView(body);
        panel=new AlertDialog.Builder(a).setTitle("设置").setView(scroll).setNegativeButton("完成",null).show();
    }
    void choose(String name,String key,String[] options,int index){
        PlayerOptions.choose(a,name,options,index,i->{prefs.edit().putInt(key,i).apply();a.settings();});
    }
    static final String UUID_PATTERN="[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    enum Cache {
        THUMBS("缩略图","",UUID_PATTERN+"\\.jpg","再次浏览时会按需生成预览图。"),
        HEADERS("普通 MP4 索引","mp4",UUID_PATTERN+"\\.moov","再次打开时会按需读取文件头。"),
        FRAGMENTS("分片播放索引","flat4",UUID_PATTERN,"下次打开分片视频时需要重新建立索引。"),
        COPIES("修复副本","","(verified3-)?"+UUID_PATTERN+"\\.mp4","副本将永久删除，再次播放会使用原片。如有需要，可重新生成。");
        final String title,folder,description;
        final Pattern pattern;
        Cache(String title,String folder,String pattern,String description){
            this.title=title;this.folder=folder;this.pattern=Pattern.compile(pattern);this.description=description;
        }
        File[] files(File root){
            File dir=folder.isEmpty()?root:new File(root,folder);
            File[] files=dir.listFiles(f->f.isFile()&&pattern.matcher(f.getName()).matches());
            return files==null?new File[0]:files;
        }
    }
    void storage(){
        AlertDialog wait=new AlertDialog.Builder(a).setMessage("正在统计本机缓存…").setNegativeButton("取消",null).show();
        a.remux.execute(()->{
            File dir=a.getCacheDir();
            Cache[] groups=Cache.values();String[] lines=new String[groups.length];
            File[][] entries=new File[groups.length][];
            for(Cache group:groups){
                int n=group.ordinal();long bytes=0;
                entries[n]=group.files(dir);
                for(File f:entries[n])bytes+=f.length();
                lines[n]=group.title+"    "+Formatter.formatFileSize(a,bytes)+"  ·  "+entries[n].length+" 项";
            }
            String free=Formatter.formatFileSize(a,dir.getUsableSpace());
            a.runOnUiThread(()->{
                if(a.isDestroyed()||!wait.isShowing())return;
                wait.dismiss();
                new AlertDialog.Builder(a).setTitle("可用空间  "+free).setItems(lines,(d,i)->{
                    if(entries[i].length==0){a.toast("此项已为空");return;}
                    Cache group=groups[i];
                    new AlertDialog.Builder(a).setTitle("清除"+group.title+"？").setMessage(lines[i]+"\n\n"+group.description+
                        "\n\n会保留原片、来源、目录索引、收藏和播放进度。").setNegativeButton("取消",null)
                        .setPositiveButton("确认清除",(dialog,n)->clear(group,entries[i])).show();
                }).setNegativeButton("关闭",null).show();
            });
        });
    }
    void clear(Cache group,File[] files){
        if(a.playing!=null||a.currentRepair!=null&&group==Cache.COPIES){a.toast("请先关闭播放或等待修复结束");return;}
        if(group==Cache.THUMBS)a.photos.getQueue().clear();
        (group==Cache.THUMBS?a.photos:a.remux).execute(()->{
            if(group==Cache.THUMBS){a.cache.evictAll();a.failedPhotos.evictAll();}
            int errors=0;
            for(File file:files)if(!file.delete()&&file.exists())errors++;
            String message=errors>0?errors+" 项未能清除":"已清除"+group.title;
            a.runOnUiThread(()->{if(!a.isDestroyed())a.toast(message);});
        });
    }
    static String network(Main app){
        try{
            ConnectivityManager cm=app.getSystemService(ConnectivityManager.class);
            NetworkCapabilities cap=cm.getNetworkCapabilities(cm.getActiveNetwork());
            if(cap==null)return "\n当前没有可用网络，请连接家庭 Wi-Fi。";
            if(cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN))return "\n当前使用 VPN，请确认允许访问局域网。";
            if(cap.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)&&!cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
                return "\n当前默认网络是移动数据，请连接共享设备所在的 Wi-Fi。";
        }catch(RuntimeException ignored){}
        return "";
    }
}
