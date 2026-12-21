package cn.liuying.player;

import android.app.*;
import android.widget.TextView;
import java.util.*;
import org.json.JSONArray;

// Explicit search scopes keep normal navigation independent of the off-line index.
final class Discovery {
    final Main app;
    TextView scope;
    boolean direct,global;
    Discovery(Main app){this.app=app;}
    String title(){
        if(app.shelf==Shelf.INDEX)return global?"全来源":"全库";
        if(app.shelf==Shelf.CONTINUE)return "续播";
        if(app.shelf!=Shelf.BROWSE||!app.root.startsWith("smb:"))return "范围";
        return direct?"当前层":"含子目录";
    }
    void update(){
        if(scope==null)return;
        scope.setText(title()+" ▾");
        scope.setContentDescription("搜索范围与历史 · "+title());
        scope.setTextColor(app.shelf.cached()||direct?app.mint:app.muted);
    }
    List<String> history(){
        List<String> values=new ArrayList<>();
        try{
            JSONArray data=new JSONArray(app.prefs.getString("searchHistory","[]"));
            for(int i=0;i<data.length()&&i<12;i++)values.add(data.getString(i));
        }catch(Exception ignored){}
        return values;
    }
    void remember(){
        String term=app.search.getText().toString().trim();
        if(term.isEmpty()||term.length()>128)return;
        List<String> values=history();
        values.removeIf(term::equalsIgnoreCase);
        values.add(0,term);
        if(values.size()>12)values.remove(12);
        app.prefs.edit().putString("searchHistory",new JSONArray(values).toString()).apply();
    }
    void menu(){
        if(app.busy){app.toast("正在打开目录");return;}
        List<String> rows=new ArrayList<>();
        List<Runnable> actions=new ArrayList<>();
        if(!app.root.isEmpty()){
            if(app.root.startsWith("smb:")){
                rows.add("只搜当前层");actions.add(()->folder(true));
                rows.add("当前目录和子目录");actions.add(()->folder(false));
            }
            rows.add("当前视频库 · 已收录");actions.add(()->indexed(false));
        }
        rows.add("所有来源 · 已收录");actions.add(()->indexed(true));
        if(!app.visible.isEmpty()){rows.add("按首字母跳转");actions.add(()->app.rail.jump());}
        List<String> history=history();
        for(String value:history){
            rows.add("↺    "+value);actions.add(()->{
                if(app.root.isEmpty()&&!app.shelf.cached())indexed(true);
                app.search.setText(value);app.search.setSelection(value.length());app.submitSearch();
            });
        }
        AlertDialog.Builder dialog=new AlertDialog.Builder(app).setTitle("搜索范围与历史")
            .setItems(rows.toArray(new String[0]),(d,i)->actions.get(i).run()).setNegativeButton("返回",null);
        if(!history.isEmpty())dialog.setNeutralButton("清空历史",(d,i)->{
            app.prefs.edit().remove("searchHistory").apply();app.toast("已清空搜索历史");
        });
        dialog.show();
    }
    void folder(boolean local){
        direct=local;
        if(app.shelf!=Shelf.BROWSE)app.chooseShelf(Shelf.BROWSE);
        else{
            if(direct&&!app.query.empty())app.cancelSearch(false);
            app.changeQuery();
        }
        update();app.submitSearch();
    }
    void indexed(boolean all){
        global=all;
        if(app.shelf!=Shelf.INDEX)app.chooseShelf(Shelf.INDEX);
        else{app.resume.load();app.applyView(true);}
        app.hideKeyboard();update();
    }
}
