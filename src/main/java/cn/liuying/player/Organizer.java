package cn.liuying.player;

import android.app.*;
import android.content.*;
import android.widget.*;
import java.util.*;
import org.json.JSONArray;
import cn.liuying.player.Library.Item;

/** Only IDs are persisted. Playback always resolves them through the open, authorized catalog. */
final class Organizer {
    final Main app;
    String active="";
    Organizer(Main a){app=a;}
    String scope(){
        String source=app.root.startsWith("smb:")?VideoFiles.share(app.root):app.root;
        return Playback.key(source+"\n"+app.user);
    }
    SharedPreferences store(){return app.getSharedPreferences("sets-"+scope(),0);}
    boolean ready(){
        if(app.busy||app.root.isEmpty()||app.root.startsWith("smb:")&&app.root.equals(Folders.server(app.root))){
            app.toast("请先打开视频目录");return false;
        }
        return true;
    }
    String title(){return active.isEmpty()?"片单":active.substring(1);}
    void menu(List<Item> add){
        if(!ready())return;
        new AlertDialog.Builder(app).setTitle(add==null?"我的片单":"添加 "+add.size()+" 个视频到…")
            .setItems(new String[]{"收藏夹","播放列表"},(d,i)->choose(i==1,add)).setNegativeButton("取消",null).show();
    }
    void browse(boolean queue){if(ready())choose(queue,null);}
    static ArrayList<String> parse(String text){
        ArrayList<String> list=new ArrayList<>();
        try{JSONArray a=new JSONArray(text);for(int i=0;i<a.length();i++)list.add(a.getString(i));}
        catch(Exception ignored){}
        return list;
    }
    List<String> ids(String key){return parse(store().getString(key,"[]"));}
    void save(String key,List<String> list){store().edit().putString(key,new JSONArray(list).toString()).apply();}
    void choose(boolean queue,List<Item> add){
        String prefix=queue?"P":"F",name=queue?"播放列表":"收藏夹";
        List<String> keys=new ArrayList<>();
        for(String k:store().getAll().keySet())if(k.startsWith(prefix))keys.add(k);
        Collections.sort(keys,Natural::compare);
        String[] options=new String[keys.size()+1];options[0]="＋  新建"+name;
        for(int i=0;i<keys.size();i++)options[i+1]=keys.get(i).substring(1)+"    ·    "+ids(keys.get(i)).size();
        AlertDialog dialog=new AlertDialog.Builder(app)
            .setTitle(name+(add==null?"  ·  长按管理":""))
            .setItems(options,(d,i)->{
                if(i==0)name(prefix,null,add);
                else select(keys.get(i-1),add);
            }).setNegativeButton("取消",null).create();
        dialog.getListView().setOnItemLongClickListener((parent,v,index,id)->{
            if(index==0||add!=null)return false;
            dialog.dismiss();manage(keys.get(index-1));return true;
        });
        dialog.show();
    }
    void name(String prefix,String old,List<Item> add){
        EditText input=app.field("输入名称",old==null?"":old.substring(1));
        input.selectAll();
        AlertDialog dialog=new AlertDialog.Builder(app).setTitle(old==null?"新建"+(prefix.equals("P")?"播放列表":"收藏夹"):"改名")
            .setView(input).setNegativeButton("取消",null).setPositiveButton("保存",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            String title=input.getText().toString().trim(),key=prefix+title;
            if(title.isEmpty()||title.length()>40||store().contains(key)){input.setError("请输入 1 至 40 个字，名称不能重复");return;}
            dialog.dismiss();
            if(old==null){save(key,new ArrayList<>());select(key,add);}
            else{
                store().edit().putString(key,store().getString(old,"[]")).remove(old).apply();
                if(active.equals(old)){active=key;app.showCount();}
            }
        });
    }
    void manage(String key){
        new AlertDialog.Builder(app).setTitle(key.substring(1)).setItems(new String[]{"改名","删除片单"},(d,i)->{
            if(i==0)name(key.substring(0,1),key,null);
            else new AlertDialog.Builder(app).setTitle("删除「"+key.substring(1)+"」？")
                .setMessage("仅移除片单，保留原文件和星标。").setNegativeButton("取消",null)
                .setPositiveButton("删除片单",(q,n)->{
                    store().edit().remove(key).apply();
                    if(active.equals(key)&&app.shelf==Shelf.GROUP)app.chooseShelf(Shelf.BROWSE);
                }).show();
        }).show();
    }
    void select(String key,List<Item> add){
        if(add!=null){
            LinkedHashSet<String> contents=new LinkedHashSet<>(ids(key));
            int old=contents.size();
            SharedPreferences.Editor stars=app.progress.edit();
            for(Item a:add){
                contents.add(a.id);
                if(key.startsWith("F"))stars.putBoolean("star:"+a.id,true);
            }
            save(key,new ArrayList<>(contents));stars.apply();
            app.files.exit();app.reloadMarks();
            app.toast("已加入「"+key.substring(1)+"」 · 新增 "+(contents.size()-old)+" 个");
            return;
        }
        active=key;
        app.files.exit();app.clearSearch();
        if(app.shelf!=Shelf.GROUP)app.chooseShelf(Shelf.GROUP);
        else {app.tools.reset();app.paintTabs();app.filter();}
    }
    void order(List<Item> entries){
        Map<String,Item> map=new HashMap<>();
        for(Item item:entries)map.put(item.id,item);
        entries.clear();
        for(String id:ids(active)){
            Item item=map.get(id);
            if(item!=null)entries.add(item);
        }
    }
    void editOrder(){
        if(app.visible.isEmpty()){menu(null);return;}
        List<Item> items=new ArrayList<>(app.visible);
        String[] options=new String[items.size()];
        for(int i=0;i<items.size();i++)options[i]=(i+1)+"   "+items.get(i).name;
        new AlertDialog.Builder(app).setTitle("调整「"+title()+"」")
            .setItems(options,(d,i)->arrange(items.get(i))).setNegativeButton("关闭",null).show();
    }
    void arrange(Item item){
        new AlertDialog.Builder(app).setTitle(item.name)
            .setItems(new String[]{"移至第一位","上移一位","下移一位","移至末尾","移出片单，保留文件"},(d,op)->{
                List<String> list=ids(active);
                if(!list.remove(item.id))return;
                int index=app.visible.indexOf(item);
                if(index<0)return;
                if(op==0)list.add(0,item.id);
                else if(op==3)list.add(item.id);
                else if(op!=4){
                    int peer=index+(op==1?-1:1);
                    if(peer<0||peer>=app.visible.size())return;
                    int pos=list.indexOf(app.visible.get(peer).id);
                    if(pos<0)return;
                    list.add(pos+(op==2?1:0),item.id);
                }
                save(active,list);app.refilterHere();
            }).show();
    }
    // One pass over the lists for a whole batch of file operations.
    static void migrate(SharedPreferences prefs,Map<String,String> changed){
        if(changed.isEmpty())return;
        SharedPreferences.Editor e=prefs.edit();
        for(Map.Entry<String,?> pair:prefs.getAll().entrySet()){
            List<String> before=parse((String)pair.getValue());
            LinkedHashSet<String> after=new LinkedHashSet<>();
            for(String id:before){
                String next=changed.getOrDefault(id,id);
                if(next!=null)after.add(next);
            }
            e.putString(pair.getKey(),new JSONArray(after).toString());
        }
        e.apply();
    }
}
