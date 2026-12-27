package com.qagent.android;
final class ActionRules {
    static boolean coordinate(double n){return Double.isFinite(n)&&n>=0&&n<=1000;}
    static boolean text(String s){return s!=null&&!s.trim().isEmpty()&&s.length()<=2000&&s.chars().noneMatch(c->c<32&&c!='\n'&&c!='\t');}
    static boolean fresh(long now,long frame){return frame>0&&now>=frame&&now-frame<=4000;}
    static boolean safeNavigation(String label){
        if(label==null)return false;
        return switch(label.trim().toLowerCase(java.util.Locale.ROOT)){
            case "search","back","home","settings","battery","storage","display","notifications","next page","previous page","open menu" -> true;
            default -> false;
        };
    }
}
