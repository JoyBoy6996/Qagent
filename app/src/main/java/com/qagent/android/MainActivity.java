package com.qagent.android;
import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.widget.*;
public class MainActivity extends Activity {
    private EditText key; private TextView status; private Button start;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout content=new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); content.setGravity(Gravity.CENTER_HORIZONTAL); content.setPadding(dp(24),dp(36),dp(24),dp(24));
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true); scroll.addView(content); setContentView(scroll);
        TextView title=new TextView(this); title.setText("QAgent"); title.setTextSize(36); title.setTextColor(Color.WHITE); content.addView(title);
        TextView desc=new TextView(this); desc.setText("Live voice control"); desc.setTextSize(16); content.addView(desc);
        key=new EditText(this); key.setHint("Gemini API key"); key.setSingleLine(true); key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        content.addView(key,new LinearLayout.LayoutParams(-1,-2)); try{ if(!KeyStoreBox.load(this).isEmpty())key.setHint("API key saved — leave blank to keep"); }catch(Exception e){key.setHint("Enter API key again");}
        button(content,"Enable accessibility",()->startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        button(content,"Allow floating overlay",()->startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName()))));
        button(content,"Allow microphone / notifications",()->requestPermissions(Build.VERSION.SDK_INT>=33?new String[]{Manifest.permission.RECORD_AUDIO,Manifest.permission.POST_NOTIFICATIONS}:new String[]{Manifest.permission.RECORD_AUDIO},11));
        status=new TextView(this); status.setPadding(0,dp(12),0,dp(12)); content.addView(status);
        TextView privacy=new TextView(this); privacy.setText("While enabled, screen frames and microphone audio are sent to Google Gemini. Do not open sensitive screens. Use a free-tier project with billing disabled. Stop from the overlay or notification."); content.addView(privacy);
        start=button(content,"Enable assistant",this::activate);
        button(content,"Stop assistant",()->stopService(new Intent(this,AgentService.class)));
    }
    private Button button(LinearLayout parent,String text,Runnable run){Button b=new Button(this); b.setAllCaps(false); b.setText(text); b.setOnClickListener(v->run.run()); parent.addView(b,new LinearLayout.LayoutParams(-1,-2));return b;}
    @Override protected void onResume(){super.onResume(); refresh();}
    private void refresh(){if(status==null)return; status.setText("Accessibility: "+(PhoneAccess.current!=null?"Ready":"Required")+"\nOverlay: "+(Settings.canDrawOverlays(this)?"Ready":"Required")+"\nMicrophone: "+(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED?"Ready":"Required")); start.setEnabled(!AgentService.running);}
    private void activate(){
        if(AgentService.running)return;
        if(PhoneAccess.current==null||!Settings.canDrawOverlays(this)||checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED||(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)){toast("Grant all permissions first");return;}
        try{String entered=key.getText().toString().trim();if(!entered.isEmpty()){if(!entered.matches("[A-Za-z0-9_-]{20,200}")){toast("Invalid API key format");return;}KeyStoreBox.save(this,entered);key.setText("");} if(KeyStoreBox.load(this).isEmpty()){toast("Enter a Gemini API key");return;}}
        catch(Exception e){toast("Key storage unavailable; re-enter key");return;}
        MediaProjectionManager m=getSystemService(MediaProjectionManager.class);
        Intent consent=Build.VERSION.SDK_INT>=34?m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()):m.createScreenCaptureIntent();
        startActivityForResult(consent,12);
    }
    @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(req==12&&result==RESULT_OK&&data!=null){try{startForegroundService(new Intent(this,AgentService.class).putExtra("result",result).putExtra("projection",data));moveTaskToBack(true);}catch(Exception e){toast("Could not start assistant");}}}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
}
