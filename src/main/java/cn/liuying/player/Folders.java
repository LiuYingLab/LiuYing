package cn.liuying.player;

final class Folders {
    static String parse(String input){
        String s=input.trim().replace('\\','/').replaceFirst("(?i)^(smb:)?/+","").replaceFirst("/+$","");
        String[] parts=s.split("/");
        if(!parts[0].matches("[a-zA-Z0-9_-]+(\\.[a-zA-Z0-9_-]+)*"))throw new IllegalArgumentException();
        for(String part:parts)if(part.isEmpty()||part.equals(".")||part.equals("..")||part.matches(".*[@?#:].*"))throw new IllegalArgumentException();
        return "smb://"+s+"/";
    }
    static String server(String path){return path.substring(0,path.indexOf('/',6)+1);}
    static java.util.List<String> ancestors(String current,String base){
        java.util.LinkedList<String> paths=new java.util.LinkedList<>();
        for(String path=current;path!=null;path=parent(path,base))paths.addFirst(path);
        return paths;
    }
    static String parent(String current,String base){
        if(!current.startsWith(base)||current.equals(base))return null;
        return current.substring(0,current.lastIndexOf('/',current.length()-2)+1);
    }
}
