package cn.liuying.player;

import java.io.*;
import java.nio.charset.*;

public class SubtitleChecks {
    static void verify(boolean ok){if(!ok)throw new AssertionError();}
    static SubtitleTrack track(String input,String encoding)throws IOException{
        return SubtitleTrack.read(new ByteArrayInputStream(input.getBytes(encoding)));
    }
    public static void main(String[] args)throws IOException{
        String input="1\r\n01:02:03,015 --> 01:02:05,001\r\n<i>流影</i>\r\n晚霞\r\n\r\n"+
            "2\r\n01:02:05,001 --> 01:02:09,000\r\n片尾\r\n";
        for(String encoding:new String[]{"UTF-8","GB18030","UTF-16"}){
            SubtitleTrack t=track(input,encoding);
            verify(t.at(3723014).isEmpty());
            verify("流影\n晚霞".equals(t.at(3723015)));
            verify("片尾".equals(t.at(3725001)));
            verify(t.at(3729000).isEmpty());
            verify(t.at(3724000).startsWith("流影"));
        }
        SubtitleTrack vtt=track("WEBVTT\n\n00:02.000 --> 00:03.500 align:start\nA &amp; B\n","UTF-8");
        verify("A & B".equals(vtt.at(2499))&&vtt.at(3500).isEmpty());
        SubtitleTrack ass=track("Dialogue: 0,0:00:01.50,0:00:02.00,Default,,0,0,0,,{\\an8}第一行\\N第二行","UTF-8");
        verify("第一行\n第二行".equals(ass.at(1500))&&ass.at(1499).isEmpty());
        try{track("not a subtitle","UTF-8");throw new AssertionError();}catch(IOException expected){}
        System.out.println("SRT/VTT/ASS, encodings, boundaries, backward seek, invalid input passed");
    }
}
