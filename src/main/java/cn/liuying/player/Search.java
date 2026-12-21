package cn.liuying.player;

import java.text.Normalizer;
import java.util.Locale;
import java.util.function.Function;

/** Precompute filename and relative directory keys off the UI thread. */
final class Search {
    private static String fold(String text){
        return Normalizer.normalize(text,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }
    private static String compact(String s){
        StringBuilder key=new StringBuilder();
        for(int i=0;i<s.length();){
            int cp=s.codePointAt(i);i+=Character.charCount(cp);
            if(Character.isLetterOrDigit(cp))key.appendCodePoint(cp);
        }
        return key.toString();
    }
    // Word pronunciations override single-character transliteration, including on old cached titles.
    static final java.util.Map<String,String> PHRASES=new java.util.HashMap<>();
    static {
        for(String s:new String[]{"重庆 chong qing","重复 chong fu","重生 chong sheng","重逢 chong feng","重来 chong lai",
                "重新 chong xin","重返 chong fan","重启 chong qi","重温 chong wen","重构 chong gou","重现 chong xian",
                "长安 chang an","长沙 chang sha","长江 chang jiang","长城 chang cheng","长春 chang chun",
                "长夜 chang ye","长歌 chang ge","长大 zhang da","成长 cheng zhang","队长 dui zhang","校长 xiao zhang",
                "银行 yin hang","行业 hang ye","行长 hang zhang","行家 hang jia","行星 xing xing",
                "音乐 yin yue","乐队 yue dui","乐器 yue qi","乐章 yue zhang","快乐 kuai le","欢乐 huan le",
                "厦门 xia men","朝阳 zhao yang","朝代 chao dai","朝鲜 chao xian","单于 chan yu","角色 jue se"}){
            String[] parts=s.split(" ");PHRASES.put(parts[0],parts[1]+" "+parts[2]);
        }
    }
    static boolean corrected(String value){
        for(int i=0;i+1<value.length();i++)
            if(PHRASES.containsKey(value.substring(i,i+2)))return true;
        return false;
    }
    static final class Text {
        final String raw,joined,spell,initial;
        final int extensionLength;
        Text(String text,Function<String,String> han,String savedSpell,String savedInitial){
            this(text,han,savedSpell,savedInitial,false);
        }
        Text(String text,Function<String,String> han,String savedSpell,String savedInitial,boolean video){
            raw=fold(text);joined=compact(raw);
            int dot=video?raw.lastIndexOf('.'):-1;
            extensionLength=dot<0?0:raw.length()-dot-1;
            if(savedSpell!=null&&savedInitial!=null&&!corrected(joined)){
                spell=fold(savedSpell);initial=fold(savedInitial);return;
            }
            StringBuilder full=new StringBuilder(),shorter=new StringBuilder();
            for(int i=0;i<joined.length();){
                int cp=joined.codePointAt(i);i+=Character.charCount(cp);
                if(Character.UnicodeScript.of(cp)==Character.UnicodeScript.HAN){
                    if(i<joined.length()&&cp<=65535){
                        String pair=PHRASES.get(joined.substring(i-1,i+1));
                        if(pair!=null){
                            int space=pair.indexOf(' ');
                            full.append(pair,0,space).append(pair,space+1,pair.length());
                            shorter.append(pair.charAt(0)).append(pair.charAt(space+1));i++;continue;
                        }
                    }
                    String part=han.apply(new String(Character.toChars(cp)));
                    if(!part.isEmpty()){full.append(part);shorter.appendCodePoint(part.codePointAt(0));}
                }else{
                    full.appendCodePoint(cp);shorter.appendCodePoint(cp);
                }
            }
            spell=full.toString();initial=shorter.toString();
        }
        // "4" should find episode 4, not every .mp4. Full extensions still work.
        boolean includes(String value,String term){
            int i=value.indexOf(term);
            return i>=0&&(i<value.length()-extensionLength||term.length()==extensionLength);
        }
        boolean contains(String literal,String key){
            return includes(raw,literal)||(!key.isEmpty()&&
                (includes(joined,key)||includes(spell,key)||includes(initial,key)));
        }
    }
    final String[] words,keys;
    Search(String input){
        String value=fold(input).trim();
        words=value.isEmpty()?new String[0]:value.split("\\s+");
        keys=new String[words.length];
        for(int i=0;i<words.length;i++)keys[i]=compact(words[i]);
    }
    boolean empty(){return words.length==0;}
    boolean matches(Text name,Text folder){
        for(int i=0;i<words.length;i++){
            if(!name.contains(words[i],keys[i])&&!folder.contains(words[i],keys[i]))return false;
        }
        return true;
    }
}
