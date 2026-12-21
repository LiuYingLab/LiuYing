package cn.liuying.player;

import java.util.*;
import java.io.*;
import cn.liuying.player.Library.Item;
import static cn.liuying.player.SearchChecks.*;

public class ShelfChecks {
    static Item video(String path,long size){
        String folder=path.substring(0,path.lastIndexOf('/')+1),name=path.substring(folder.length());
        return new Item("smb://unit/USB/"+path,folder,name,size,10,text(name),text(folder),false);
    }
    public static void main(String[] args)throws Exception{
        Item a=video("A/流影.mp4",106),b=video("B/copy.mp4",106),c=video("C/clip.mp4",900),d=video("new.mp4",0);
        Item old=video("old.mp4",0);
        List<Item> all=List.of(a,b,c,d,old,entry("","sub",true)),out=new ArrayList<>();
        Map<String,Object> marks=new HashMap<>();
        marks.put(a.id,20000L);marks.put("star:"+a.id,true);
        marks.put(b.id,0L);marks.put("length:"+b.id,100000L);
        marks.put(c.id,30000L);marks.put("recent:"+c.id,12345L);
        marks.put("done:"+old.id,true);
        Search empty=new Search("");
        Shelf.CONTINUE.select(all,empty,marks,out);check(out.equals(List.of(c,a)),"continue + migrated");
        Shelf.FAVORITES.select(all,new Search("ly"),marks,out);check(out.equals(List.of(a)),"star + initials");
        Shelf.RECENT.select(all,empty,marks,out);check(out.equals(List.of(c,a,b)),"recent order");
        Shelf.UNPLAYED.select(all,empty,marks,out);check(out.equals(List.of(d)),"unplayed");
        Shelf.FINISHED.select(all,empty,marks,out);check(out.equals(List.of(b,old)),"watched + migrated EOF");
        marks.remove(a.id);Shelf.FAVORITES.select(all,empty,marks,out);check(out.equals(List.of(a)),"reset preserves stars");
        b.added=100;c.added=50;
        Shelf.ADDED.select(all,empty,marks,out);
        check(out.get(0)==b&&out.get(1)==c&&out.size()==5,"first indexed");
        System.out.println("Shelves, legacy progress, completion and additions passed");
    }
}
