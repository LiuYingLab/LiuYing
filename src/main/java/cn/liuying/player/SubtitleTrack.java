package cn.liuying.player;

import java.io.*;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.*;

final class SubtitleTrack {
    static final class Line {
        final long start,end;
        final String text;
        Line(long from,long to,String value){start=from;end=to;text=value;}
    }
    private static final String TIME="(?:\\d{1,3}:)?\\d{1,2}:\\d{2}[.,]\\d{1,3}";
    private static final Pattern RANGE=Pattern.compile("^\\s*("+TIME+")\\s*-->\\s*("+TIME+").*$");
    private static final Pattern TAG=Pattern.compile("<[^>\\r\\n]{1,160}>|\\{\\\\[^}]{1,300}\\}");
    final List<Line> lines=new ArrayList<>();
    static long millis(String input){
        String[] pair=input.trim().replace(',','.').split("\\.");
        long seconds=0;
        for(String number:pair[0].split(":"))seconds=seconds*60+Integer.parseInt(number);
        return seconds*1000+Integer.parseInt((pair[1]+"000").substring(0,3));
    }
    void add(String start,String end,String value){
        if(lines.size()>=60000||value.length()>4096)return;
        try{
            long from=millis(start),to=millis(end);
            String text=TAG.matcher(value).replaceAll("").replace("&lt;","<").replace("&gt;",">").replace("&amp;","&").trim();
            if(from>=0&&to>from&&!text.isEmpty())lines.add(new Line(from,to,text));
        }catch(RuntimeException ignored){}
    }
    static SubtitleTrack read(InputStream in)throws IOException{
        if(in==null)throw new IOException();
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        byte[] block=new byte[8192];int n;
        while((n=in.read(block))!=-1){
            if(Thread.currentThread().isInterrupted()||buf.size()+n>4*1024*1024)throw new IOException();
            buf.write(block,0,n);
        }
        byte[] bytes=buf.toByteArray();
        String raw=new String(bytes,StandardCharsets.UTF_8);
        if(bytes.length>=2&&((bytes[0]==-1&&bytes[1]==-2)||(bytes[0]==-2&&bytes[1]==-1)))raw=new String(bytes,StandardCharsets.UTF_16);
        else if(raw.indexOf('\ufffd')>=0)raw=new String(bytes,Charset.forName("GB18030"));
        String[] rows=raw.replace("\ufeff","").replace("\r\n","\n").replace('\r','\n').split("\n");
        SubtitleTrack track=new SubtitleTrack();
        for(int i=0;i<rows.length;i++){
            String s=rows[i].trim();
            if(s.startsWith("Dialogue:")){
                String[] parts=s.split(",",10);
                if(parts.length==10)track.add(parts[1],parts[2],parts[9].replace("\\N","\n").replace("\\n","\n"));
                continue;
            }
            Matcher m=RANGE.matcher(s);
            if(!m.matches())continue;
            StringBuilder body=new StringBuilder();
            while(i+1<rows.length&&!rows[i+1].trim().isEmpty()&&!RANGE.matcher(rows[i+1]).matches()){
                i++;if(body.length()<4096)body.append(rows[i]).append('\n');
            }
            track.add(m.group(1),m.group(2),body.toString());
        }
        track.lines.sort(Comparator.comparingLong(line->line.start));
        if(track.lines.isEmpty())throw new IOException();
        return track;
    }
    String at(long t){
        int l=0,r=lines.size();
        while(l<r){
            int mid=(l+r)>>>1;
            if(lines.get(mid).start<=t)l=mid+1;else r=mid;
        }
        for(int i=l-1;i>=Math.max(0,l-8);i--){
            Line cue=lines.get(i);
            if(t<cue.end)return cue.text;
        }
        return "";
    }
}
