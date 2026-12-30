package ee.studio;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.Window;
import androidx.camera.view.PreviewView;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/** Live, preview-only checks. The activity's shutter listener is replaced before resume.
 * No recording, sound playback, gallery access or preview images written to disk. */
public final class ControlsCheck extends Instrumentation {
 private volatile Studio intercepted;
 private int clicks;
 private int palmSeconds;

 @Override public void onCreate(Bundle arguments){
  super.onCreate(arguments);
  palmSeconds=Math.min(150,Math.max(2,Integer.parseInt(arguments.getString("seconds","5"))));
  start();
 }

 @Override public void callActivityOnCreate(Activity activity,Bundle state){
  super.callActivityOnCreate(activity,state);
  if(activity instanceof Studio screen){
   screen.action.setOnClickListener(v->clicks++);
   intercepted=screen;
  }
 }

 private <T> T main(Callable<T> action) throws Exception {
  FutureTask<T> task=new FutureTask<>(action);
  runOnMainSync(task);
  return task.get();
 }

 private static void check(boolean pass,String label){
  if(!pass)throw new AssertionError(label);
 }

 @Override public void onStart(){
  Bundle result=new Bundle();
  Studio host=null;
  SharedPreferences prefs=getTargetContext().getSharedPreferences("camera-controls",0);
  var previous=prefs.getAll();
  try{
   Intent launch=new Intent(Intent.ACTION_MAIN).setClass(getTargetContext(),Studio.class)
    .addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
   host=(Studio)startActivitySync(launch);
   final Studio screen=host;
   check(intercepted==screen,"No shutter interception");
   long until=SystemClock.uptimeMillis()+12000;
   while(!main(()->screen.hasWindowFocus() && screen.action.isEnabled()
     && screen.view.getPreviewStreamState().getValue()==PreviewView.StreamState.STREAMING
     && screen.action.getText().toString().startsWith("Filmer"))){
    check(SystemClock.uptimeMillis()<until,"No live preview");
    SystemClock.sleep(100);
   }
   CameraAids aids=screen.ui.aids;
   main(()->{
    aids.toggle(CameraAids.PALM,false);
    aids.toggle(CameraAids.LEVEL,true);
    volume(screen);
    result.putInt("volumeClicks",clicks);
    return true;
   });
   SystemClock.sleep(650);
   check(main(()->guide(aids.level)),"Live level did not draw");
   main(()->{aids.toggle(CameraAids.LEVEL,false);return true;});
   SystemClock.sleep(150);
   check(!main(()->guide(aids.level)),"Level still visible");
   result.putString("horizon","drawn with sensor, cleared when disabled");
   int before=main(()->{
    int count=clicks;
    aids.toggle(CameraAids.PALM,true);
    check(aids.palmReady(),"Front camera required");
    aids.palmProgress(0.6f);
    check(clicks==count,"Partial palm");
    aids.palmProgress(1f);
    check(clicks==count+1,"Palm shortcut");
    result.putInt("palmShortcutClicks",clicks-count);
    aids.palmProgress(0);
    return clicks;
   });
   Bundle armed=new Bundle();
   armed.putString("preview","Palm detection active, test shutter only");
   sendStatus(1,armed);
   // Show the count in the test activity only. Normal camera controls and code stay unchanged.
   long deadline=SystemClock.uptimeMillis()+palmSeconds*1000L;
   int recognized=0;
   while(SystemClock.uptimeMillis()<deadline){
    recognized=main(()->{
     int count=clicks-before;
     long left=(deadline-SystemClock.uptimeMillis()+999)/1000;
     if(count==0)screen.status.setText("Test sans enregistrement · "+left+" s\nGardez la paume ouverte face à la caméra");
     else screen.status.setText("Paume reconnue · aucun enregistrement");
     return count;
    });
    if(recognized>0){
     SystemClock.sleep(3000);
     break;
    }
    SystemClock.sleep(350);
   }
   main(()->{
    check(aids.palmReady(),"Palm detection became unavailable");
    result.putInt("actualHandClicks",clicks-before);
    aids.toggle(CameraAids.PALM,false);
    int count=clicks;
    aids.palmProgress(1);
    check(clicks==count,"Disabled palm shortcut");
    check(screen.recording==null && !screen.busy && !screen.exporting,"No recording");
    result.putBoolean("previewOnly",true);
    return true;
   });
  }catch(Throwable error){
   result.putString("error",android.util.Log.getStackTraceString(error));
  }finally{
   if(host!=null){
    final Studio screen=host;
    runOnMainSync(()->{
     if(screen==intercepted)screen.ui.aids.toggle(CameraAids.PALM,false);
     screen.finish();
    });
   }
   var restore=prefs.edit();
   for(String key:new String[]{CameraAids.LEVEL,CameraAids.VOLUME,CameraAids.PALM}){
    if(previous.get(key) instanceof Boolean value)restore.putBoolean(key,value);
    else restore.remove(key);
   }
   restore.commit();
   finish(result.containsKey("error")?Activity.RESULT_CANCELED:Activity.RESULT_OK,result);
  }
 }

 private void volume(Studio host){
  var aids=host.ui.aids;
  Window.Callback callback=host;
  aids.toggle(CameraAids.VOLUME,true);
  for(int key:new int[]{KeyEvent.KEYCODE_VOLUME_UP,KeyEvent.KEYCODE_VOLUME_DOWN}){
   int before=clicks;
   check(callback.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,key)),"Volume down");
   check(callback.dispatchKeyEvent(new KeyEvent(0,35,KeyEvent.ACTION_DOWN,key,1)),"Volume repeat");
   check(callback.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,key)),"Volume release");
   check(clicks==before+1,"One shutter per key");
  }
  aids.toggle(CameraAids.VOLUME,false);
  check(!aids.key(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_VOLUME_UP)),"Volume pass-through");
 }

 // Render only the transparent level layer. This does not read camera pixels.
 private boolean guide(HorizonLevel level){
  Bitmap sample=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888);
  try{
   Canvas c=new Canvas(sample);
   c.scale(256f/level.getWidth(),256f/level.getHeight());
   level.draw(c);
   for(int y=0;y<256;y++)for(int x=0;x<256;x++)if(sample.getPixel(x,y)!=0)return true;
   return false;
  }finally{sample.recycle();}
 }
}
