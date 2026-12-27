package com.qagent.android;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.function.Consumer;
public final class PhoneAccess extends AccessibilityService {
    public static volatile PhoneAccess current;
    @Override protected void onServiceConnected(){current=this;}
    @Override public void onAccessibilityEvent(AccessibilityEvent e){}
    @Override public void onInterrupt(){}
    @Override public void onDestroy(){if(current==this)current=null;super.onDestroy();}
    boolean privateScreen(){
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(root==null)return true;
        try{
            String pkg=String.valueOf(root.getPackageName()).toLowerCase(java.util.Locale.ROOT);
            if(pkg.equals(getPackageName())||pkg.contains("bank")||pkg.contains("phonepe")||pkg.contains("paytm")||pkg.contains("wallet")||pkg.contains("password")||pkg.contains("authenticator")||pkg.contains("google.android.apps.nbu.paisa"))return true;
            return hasPassword(root,0,new int[]{0});
        }finally{root.recycle();}
    }
    private boolean hasPassword(AccessibilityNodeInfo node,int depth,int[] count){
        if(depth>35||++count[0]>1500)return true;
        if(node.isPassword())return true;
        for(int i=0;i<node.getChildCount();i++){AccessibilityNodeInfo child=node.getChild(i);if(child!=null){try{if(hasPassword(child,depth+1,count))return true;}finally{child.recycle();}}}
        return false;
    }
    String packageName(){AccessibilityNodeInfo n=getRootInActiveWindow();if(n==null)return "";try{return String.valueOf(n.getPackageName());}finally{n.recycle();}}
    String labelAt(int x,int y){
        AccessibilityNodeInfo root=getRootInActiveWindow();if(root==null)return "";
        try{return label(root,x,y,0,new int[]{0});}finally{root.recycle();}
    }
    private String label(AccessibilityNodeInfo n,int x,int y,int depth,int[] count){
        if(depth>35||++count[0]>1500)return "";Rect b=new Rect();n.getBoundsInScreen(b);if(!b.contains(x,y)||!n.isVisibleToUser())return "";
        for(int i=n.getChildCount()-1;i>=0;i--){AccessibilityNodeInfo c=n.getChild(i);if(c!=null){try{String result=label(c,x,y,depth+1,count);if(!result.isEmpty())return result;}finally{c.recycle();}}}
        CharSequence text=n.getText()!=null?n.getText():n.getContentDescription();return text==null?"":text.toString();
    }
    boolean type(String text){
        AccessibilityNodeInfo root=getRootInActiveWindow();if(root==null)return false;
        try{AccessibilityNodeInfo focus=root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);if(focus==null)return false;
            try{if(!focus.isEditable()||focus.isPassword())return false;Bundle b=new Bundle(); b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text);return focus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,b);}finally{focus.recycle();}
        }finally{root.recycle();}
    }
    void gesture(float x,float y,float x2,float y2,long ms,Consumer<Boolean> result){
        Path p=new Path();p.moveTo(x,y);if(x!=x2||y!=y2)p.lineTo(x2,y2);
        GestureDescription g=new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p,0,ms)).build();
        if(!dispatchGesture(g,new GestureResultCallback(){@Override public void onCompleted(GestureDescription d){result.accept(true);}@Override public void onCancelled(GestureDescription d){result.accept(false);}},null))result.accept(false);
    }
}
