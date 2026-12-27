package com.qagent.android;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

public final class AgentService extends Service {
    static volatile boolean running;
    private static final String STOP="com.qagent.android.STOP";
    private final Handler main=new Handler(Looper.getMainLooper());
    private HandlerThread captureThread;
    private ImageReader reader;
    private MediaProjection projection;
    private VirtualDisplay virtualDisplay;
    private LiveClient live;
    private WindowManager wm;
    private LinearLayout overlay;
    private WindowManager.LayoutParams overlayParams;
    private TextView state;
    private Button micButton;
    private LinearLayout approval;
    private volatile boolean ended,ready,listening,privateScreen=true,playing;
    private volatile long frameAt;
    private long lastCapture;
    private volatile long lastActive, speechAt;
    private int width,height,capWidth,capHeight,rotation;
    private volatile AudioRecord recorder;
    private volatile AudioTrack track;
    private Thread micThread, playbackThread;
    private final BlockingQueue<byte[]> sound=new ArrayBlockingQueue<>(16);
    private boolean busy;
    private String pendingId,pendingName;
    private long actionGeneration;
    private int steps;
    private final Set<String> seen=new HashSet<>();
    private final Runnable watchdog=new Runnable(){public void run(){
        if(ended)return;
        try{
            PhoneAccess a=PhoneAccess.current;
            if(a==null||!Settings.canDrawOverlays(AgentService.this)){halt("Permission lost");return;}
            KeyguardManager km=getSystemService(KeyguardManager.class);
            if(km.isKeyguardLocked()||!getSystemService(PowerManager.class).isInteractive()){halt("Screen locked");return;}
            if(wm.getDefaultDisplay().getRotation()!=rotation){halt("Screen rotated; restart assistant");return;}
            boolean p=a.privateScreen();
            if(p&&!privateScreen){halt("Sensitive or unavailable screen; sharing stopped");return;}
            privateScreen=p;
            if(!p&&ready&&!busy&&listening&&!playing)label("Listening");
            if(p)label("Waiting for shareable screen");
            if(SystemClock.elapsedRealtime()-lastActive>180000){halt("Session idle; restart to continue");return;}
        }catch(Exception e){halt("Screen unavailable");return;}
        main.postDelayed(this,500);
    }};
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null&&STOP.equals(intent.getAction())){ended=true;invalidate();stopSelf();return START_NOT_STICKY;}
        if(running)return START_NOT_STICKY;
        if(intent==null||intent.getIntExtra("result",Activity.RESULT_CANCELED)!=Activity.RESULT_OK){stopSelf();return START_NOT_STICKY;}
        running=true;
        try{
            NotificationManager nm=getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("session","QAgent active session",NotificationManager.IMPORTANCE_LOW));
            PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,AgentService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n=new Notification.Builder(this,"session").setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("QAgent active").setContentText("Screen and microphone sharing — tap Stop to end").setOngoing(true).addAction(new Notification.Action.Builder(null,"Stop",stop).build()).build();
            startForeground(1,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION|ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            if(PhoneAccess.current==null||!Settings.canDrawOverlays(this))throw new IllegalStateException();
            String key=KeyStoreBox.load(this);if(key.trim().isEmpty())throw new IllegalStateException();
            wm=getSystemService(WindowManager.class);
            Rect bounds=wm.getMaximumWindowMetrics().getBounds();width=bounds.width();height=bounds.height();rotation=wm.getDefaultDisplay().getRotation();
            showOverlay();
            Intent data=Build.VERSION.SDK_INT>=33?intent.getParcelableExtra("projection",Intent.class):intent.getParcelableExtra("projection");
            if(data==null)throw new IllegalStateException();
            startCapture(intent.getIntExtra("result",0),data);
            lastActive=SystemClock.elapsedRealtime();
            live=new LiveClient(new LiveClient.Events(){
                public void ready(){main.post(()->{if(ended)return;ready=true;label("Listening");startMic();});}
                public void error(String t){main.post(()->halt(t));}
                public void action(JSONObject c){main.post(()->handle(c));}
                public void cancel(JSONArray ids){main.post(()->{if(pendingId!=null){for(int i=0;ids!=null&&i<ids.length();i++)if(pendingId.equals(ids.optString(i))){invalidate();break;}}});}
                public void audio(byte[] pcm){if(!ended&&!privateScreen){playing=true;if(!sound.offer(pcm)){sound.clear();main.post(()->halt("Audio output stalled"));}}}
                public void interrupted(){main.post(()->{invalidate();sound.clear();AudioTrack t=track;if(t!=null)try{t.pause();t.flush();t.play();}catch(Exception ignored){}playing=false;});}
                public void turnDone(){main.post(()->{if(!busy){label(listening?"Listening":"Muted");}});}
            });
            startPlayback();live.connect(key);
            main.post(watchdog);
            main.postDelayed(()->{if(!ready&&!ended)halt("Gemini connection timed out");},25000);
        }catch(Exception e){halt("Could not start QAgent; check permissions and API key");}
        return START_NOT_STICKY;
    }
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private Button small(String text,Runnable run){Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setMinWidth(dp(48));b.setMinimumWidth(dp(48));b.setOnClickListener(v->run.run());return b;}
    private void showOverlay(){
        overlay=new LinearLayout(this);overlay.setOrientation(LinearLayout.VERTICAL);overlay.setPadding(dp(8),dp(4),dp(8),dp(4));
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xff202838);bg.setCornerRadius(dp(22));overlay.setBackground(bg);
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
        state=new TextView(this);state.setTextColor(0xffdce5ff);state.setPadding(dp(8),0,dp(8),0);state.setText("Connecting");row.addView(state);
        micButton=small("Mute",()->{if(!ready)return;if(listening){listening=false;if(live!=null)live.endAudio();label("Muted");micButton.setText("Speak");}else{listening=true;lastActive=SystemClock.elapsedRealtime();label("Listening");micButton.setText("Mute");}});
        row.addView(micButton);row.addView(small("Stop",()->{ended=true;invalidate();stopSelf();}));overlay.addView(row);
        overlayParams=new WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);
        overlayParams.gravity=Gravity.TOP|Gravity.LEFT;overlayParams.x=dp(12);overlayParams.y=dp(72);
        wm.addView(overlay,overlayParams);
        state.setOnTouchListener(new View.OnTouchListener(){float x,y;int ox,oy;
            public boolean onTouch(View v,android.view.MotionEvent e){switch(e.getActionMasked()){
                case android.view.MotionEvent.ACTION_DOWN:x=e.getRawX();y=e.getRawY();ox=overlayParams.x;oy=overlayParams.y;return true;
                case android.view.MotionEvent.ACTION_MOVE:overlayParams.x=Math.max(0,Math.min(width-overlay.getWidth(),ox+(int)(e.getRawX()-x)));overlayParams.y=Math.max(0,Math.min(height-overlay.getHeight(),oy+(int)(e.getRawY()-y)));wm.updateViewLayout(overlay,overlayParams);return true;
                default:return true;}}
        });
    }
    private void label(String s){if(!ended&&state!=null)state.setText(s);}
    private void startCapture(int result,Intent data){
        captureThread=new HandlerThread("qagent-capture");captureThread.start();
        Handler h=new Handler(captureThread.getLooper());
        float scale=Math.min(1f,960f/Math.max(width,height));capWidth=Math.max(1,Math.round(width*scale));capHeight=Math.max(1,Math.round(height*scale));
        reader=ImageReader.newInstance(capWidth,capHeight,PixelFormat.RGBA_8888,2);
        projection=getSystemService(MediaProjectionManager.class).getMediaProjection(result,data);
        if(projection==null)throw new IllegalStateException();
        projection.registerCallback(new MediaProjection.Callback(){
            @Override public void onStop(){main.post(()->halt("Screen sharing ended"));}
            @Override public void onCapturedContentResize(int w,int h){if(w!=width||h!=height)main.post(()->halt("Capture size changed; restart"));}
        },main);
        reader.setOnImageAvailableListener(r->{
            try(Image image=r.acquireLatestImage()){
                if(image==null||ended||!ready||privateScreen)return;
                long now=SystemClock.elapsedRealtime();if(now-lastCapture<1000)return;lastCapture=now;
                Image.Plane p=image.getPlanes()[0];int stride=p.getRowStride()/p.getPixelStride();
                Bitmap padded=Bitmap.createBitmap(stride,capHeight,Bitmap.Config.ARGB_8888);Bitmap cropped=null;
                try{ByteBuffer source=p.getBuffer(); ByteBuffer copy=ByteBuffer.allocate(stride*capHeight*4); int available=Math.min(source.remaining(),copy.capacity()); source.limit(source.position()+available);copy.put(source);copy.rewind();padded.copyPixelsFromBuffer(copy);cropped=Bitmap.createBitmap(padded,0,0,capWidth,capHeight);
                    boolean blank=true;for(int yy=0;yy<5;yy++)for(int xx=0;xx<5;xx++)if((cropped.getPixel(xx*(capWidth-1)/4,yy*(capHeight-1)/4)&0x00ffffff)!=0)blank=false;
                    if(blank){frameAt=0;return;}
                    ByteArrayOutputStream out=new ByteArrayOutputStream();cropped.compress(Bitmap.CompressFormat.JPEG,65,out);
                    if(!ended&&!privateScreen&&live!=null&&live.frame(out.toByteArray()))frameAt=now;
                }finally{if(cropped!=null&&cropped!=padded)cropped.recycle();padded.recycle();}
            }catch(Exception e){if(!ended)main.post(()->halt("Screen capture failed"));}
        },h);
        virtualDisplay=projection.createVirtualDisplay("QAgent",capWidth,capHeight,getResources().getDisplayMetrics().densityDpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader.getSurface(),null,h);
        if(virtualDisplay==null)throw new IllegalStateException();
    }
    private void startMic(){
        if(ended)return;
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){halt("Microphone permission revoked");return;}
        try{
            int size=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);if(size<=0)throw new IllegalStateException();
            AudioRecord r=new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(size,3200));recorder=r;
            if(r.getState()!=AudioRecord.STATE_INITIALIZED)throw new IllegalStateException();r.startRecording();if(r.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException();
            listening=true;micThread=new Thread(()->{
                byte[] bytes=new byte[1600];try{while(!ended){if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){main.post(()->halt("Microphone permission revoked"));break;}int read=r.read(bytes,0,bytes.length);if(read<=0){if(!ended)main.post(()->halt("Microphone disconnected"));break;}if(listening&&!privateScreen&&!playing&&ready&&frameAt>0){long energy=0;for(int i=0;i+1<read;i+=2){int v=(short)((bytes[i]&255)|(bytes[i+1]<<8));energy+=Math.abs(v);}if(energy/(read/2+1)>350){speechAt=SystemClock.elapsedRealtime();lastActive=speechAt;}live.mic(Arrays.copyOf(bytes,read));}}}catch(Exception e){if(!ended)main.post(()->halt("Microphone failed"));}
            },"qagent-mic");micThread.start();
        }catch(SecurityException e){halt("Microphone permission revoked");}catch(Exception e){halt("Microphone unavailable");}
    }
    private void startPlayback(){
        int min=AudioTrack.getMinBufferSize(24000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);if(min<=0)throw new IllegalStateException();
        AudioTrack t=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(new AudioFormat.Builder().setSampleRate(24000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(Math.max(min,4800)).setTransferMode(AudioTrack.MODE_STREAM).build();track=t;t.play();
        playbackThread=new Thread(()->{try{while(!ended){byte[] data=sound.poll(250,TimeUnit.MILLISECONDS);if(data==null){playing=false;continue;}playing=true;lastActive=SystemClock.elapsedRealtime();int written=t.write(data,0,data.length);if(written<0&&!ended)throw new IllegalStateException();}}catch(InterruptedException ignored){}catch(Exception e){if(!ended)main.post(()->halt("Audio playback failed"));}},"qagent-audio");playbackThread.start();
    }
    private void handle(JSONObject call){
        if(ended||!ready)return;
        String id=call.optString("id"),name=call.optString("name");JSONObject a=call.optJSONObject("args");if(id.trim().isEmpty()||name.trim().isEmpty())return;
        if(!seen.add(id))return;
        if(speechAt==0||SystemClock.elapsedRealtime()-speechAt>60000){live.result(id,name,false,"No recent spoken user request");return;}
        if(seen.size()>200){halt("Session action limit reached");return;}
        if(busy){live.result(id,name,false,"Wait for previous action");return;}
        if(a==null)a=new JSONObject();
        if(++steps>30){halt("Task action limit reached");return;}
        lastActive=SystemClock.elapsedRealtime();
        PhoneAccess p=PhoneAccess.current;
        if(p==null||privateScreen||p.privateScreen()||!ActionRules.fresh(SystemClock.elapsedRealtime(),frameAt)){live.result(id,name,false,"No fresh shareable screen");return;}
        busy=true;pendingId=id;pendingName=name;long gen=++actionGeneration;label("Acting");
        Consumer<Boolean> done=ok->main.post(()->{if(ended||gen!=actionGeneration)return;main.postDelayed(()->{if(gen==actionGeneration&&!ended)complete(ok,ok?"Action executed; inspect the next frame to verify":"Action failed");},1200);});
        main.postDelayed(()->{if(busy&&gen==actionGeneration)complete(false,"Action timed out");},25000);
        try{switch(name){
            case "finish":complete(true,"Task ended");steps=0;label("Done");return;
            case "navigate":{
                String where=a.optString("where");int code=switch(where){case "back"->PhoneAccess.GLOBAL_ACTION_BACK;case "home"->PhoneAccess.GLOBAL_ACTION_HOME;case "recents"->PhoneAccess.GLOBAL_ACTION_RECENTS;default->0;};
                done.accept(code!=0&&p.performGlobalAction(code));return;}
            case "open_app":{
                String target=a.optString("name");if(target.trim().isEmpty()||target.length()>100){complete(false,"Invalid app name");return;}
                Intent base=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);List<ResolveInfo> matches=new ArrayList<>();
                for(ResolveInfo info:getPackageManager().queryIntentActivities(base,0))if(info.loadLabel(getPackageManager()).toString().equalsIgnoreCase(target))matches.add(info);
                if(matches.size()!=1||matches.get(0).activityInfo.packageName.equals(getPackageName())){complete(false,"No unique matching app");return;}
                ActivityInfo info=matches.get(0).activityInfo;startActivity(base.setClassName(info.packageName,info.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));done.accept(true);return;}
            case "type_text":{
                String text=a.optString("text");if(!ActionRules.text(text)){complete(false,"Invalid text");return;}
                String pkg=p.packageName();ask("Enter text in "+pkg+"?\n"+text,()->{if(stillSafe(p,pkg))done.accept(p.type(text));else complete(false,"Screen changed");});return;}
            case "tap":
            case "swipe":{
                double nx=a.optDouble("x"),ny=a.optDouble("y"),nx2=name.equals("swipe")?a.optDouble("x2"):nx,ny2=name.equals("swipe")?a.optDouble("y2"):ny;
                if(!ActionRules.coordinate(nx)||!ActionRules.coordinate(ny)||!ActionRules.coordinate(nx2)||!ActionRules.coordinate(ny2)){complete(false,"Invalid coordinates");return;}
                int x=(int)(nx*(width-1)/1000),y=(int)(ny*(height-1)/1000),x2=(int)(nx2*(width-1)/1000),y2=(int)(ny2*(height-1)/1000);
                if(onOverlay(x,y)||onOverlay(x2,y)){complete(false,"Target overlaps assistant; move overlay");return;}
                String pkg=p.packageName(),target=p.labelAt(x,y);Runnable act=()->{if(!stillSafe(p,pkg)||onOverlay(x,y)||(!target.isEmpty()&&!target.equals(p.labelAt(x,y)))){complete(false,"Screen target changed");return;}p.gesture(x,y,x2,y2,name.equals("swipe")?420:70,done);};
                if((name.equals("swipe")&&Math.abs(y2-y)>Math.abs(x2-x)*3)||(!name.equals("swipe")&&ActionRules.safeNavigation(target)))act.run();else ask((name.equals("swipe")?"Swipe from ":"Tap ")+(target.trim().isEmpty()?"unlabeled control":target)+" in "+pkg+"? ("+x+", "+y+")",act);return;}
            default:complete(false,"Unsupported action");
        }}catch(Exception e){complete(false,"Action unavailable");}
    }
    private boolean stillSafe(PhoneAccess p,String pkg){return !ended&&PhoneAccess.current==p&&!privateScreen&&!p.privateScreen()&&pkg.equals(p.packageName())&&ActionRules.fresh(SystemClock.elapsedRealtime(),frameAt)&&!getSystemService(KeyguardManager.class).isKeyguardLocked()&&wm.getDefaultDisplay().getRotation()==rotation;}
    private boolean onOverlay(int x,int y){int[] xy=new int[2];overlay.getLocationOnScreen(xy);return x>=xy[0]&&x<xy[0]+overlay.getWidth()&&y>=xy[1]&&y<xy[1]+overlay.getHeight();}
    private void ask(String message,Runnable action){
        label("Confirm");approval=new LinearLayout(this);approval.setOrientation(LinearLayout.VERTICAL);TextView desc=new TextView(this);desc.setTextColor(0xffffffff);desc.setText(message);desc.setMaxWidth(dp(270));ScrollView preview=new ScrollView(this);preview.addView(desc);approval.addView(preview,new LinearLayout.LayoutParams(dp(270),dp(120)));
        LinearLayout buttons=new LinearLayout(this);buttons.addView(small("Allow",()->{removeApproval();action.run();}));buttons.addView(small("Deny",()->complete(false,"User denied action")));approval.addView(buttons);overlay.addView(approval);
    }
    private void removeApproval(){if(approval!=null&&overlay!=null){overlay.removeView(approval);approval=null;}}
    private void complete(boolean ok,String message){String id=pendingId,name=pendingName;invalidate();if(id!=null&&live!=null&&!ended)live.result(id,name,ok,message);label(listening?"Listening":"Muted");}
    private void invalidate(){actionGeneration++;busy=false;pendingId=null;pendingName=null;removeApproval();}
    private void halt(String message){if(ended)return;Toast.makeText(this,message,Toast.LENGTH_LONG).show();ended=true;stopSelf();}
    @Override public void onDestroy(){
        ended=true;ready=false;running=false;listening=false;main.removeCallbacksAndMessages(null);invalidate();
        if(live!=null)live.close();
        AudioRecord r=recorder;recorder=null;if(r!=null){try{r.stop();}catch(Exception ignored){}if(micThread!=null)try{micThread.join(300);}catch(InterruptedException ignored){}r.release();}
        if(playbackThread!=null)playbackThread.interrupt();AudioTrack t=track;track=null;if(t!=null){try{t.pause();t.flush();t.stop();}catch(Exception ignored){}if(playbackThread!=null)try{playbackThread.join(300);}catch(InterruptedException ignored){}t.release();}
        if(virtualDisplay!=null)virtualDisplay.release();if(reader!=null)reader.close();if(projection!=null)projection.stop();if(captureThread!=null)captureThread.quitSafely();
        if(overlay!=null&&wm!=null)try{wm.removeView(overlay);}catch(Exception ignored){}
        stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
    }
}
