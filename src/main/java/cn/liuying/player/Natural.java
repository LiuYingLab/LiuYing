package cn.liuying.player;

final class Natural {
    static int compare(String a,String b){
        int i=0,j=0;
        while(i<a.length()&&j<b.length()){
            char x=a.charAt(i),y=b.charAt(j);
            if(x>='0'&&x<='9'&&y>='0'&&y<='9'){
                int p=i,q=j;
                while(i<a.length()&&a.charAt(i)>='0'&&a.charAt(i)<='9')i++;
                while(j<b.length()&&b.charAt(j)>='0'&&b.charAt(j)<='9')j++;
                while(p<i&&a.charAt(p)=='0')p++;
                while(q<j&&b.charAt(q)=='0')q++;
                int diff=(i-p)-(j-q);
                if(diff!=0)return diff;
                while(p<i){int d=a.charAt(p++)-b.charAt(q++);if(d!=0)return d;}
            }else{
                if(x!=y)return x-y;
                i++;j++;
            }
        }
        return (a.length()-i)-(b.length()-j);
    }
}
