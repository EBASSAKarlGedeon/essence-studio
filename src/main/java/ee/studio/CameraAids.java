package ee.studio;

import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import androidx.lifecycle.Lifecycle;

/** Focus and hands-free inputs are local to the camera screen. All shortcuts use its shutter. */
final class CameraAids {
 static final String TRACK="tracking", LEVEL="level", VOLUME="volume", PALM="palm";
 private final Studio host;
 private final CameraUi ui;
 private final CameraSetup camera;
 private final SharedPreferences prefs;
 private final ViewfinderOverlay overlay;
 final HorizonLevel level;
 private final ShutterKeys keys=new ShutterKeys();
 private final PreviewAnalysis analysis;
 private final Button target,hand;
 private boolean holding,tracking,armed;
 private long metered;
 private float lastX,lastY;

 CameraAids(Studio host,CameraUi ui,CameraSetup camera,SharedPreferences prefs,
            LinearLayout header,ViewfinderOverlay overlay,HorizonLevel level){
  this.host=host;
  this.ui=ui;
  this.camera=camera;
  this.prefs=prefs;
  this.overlay=overlay;
  this.level=level;
  level.enabled(enabled(LEVEL));
  target=badge(header,v->clearTarget());
  hand=badge(header,v->toggle(PALM,false));
  analysis=new PreviewAnalysis(host,this);
 }

 private Button badge(LinearLayout header,View.OnClickListener listener){
  Button b=ui.button("",listener);
  b.setTextSize(14);
  b.setPadding(ui.dp(16),0,ui.dp(12),0);
  b.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.ic_close,0);
  b.setCompoundDrawablePadding(ui.dp(8));
  b.setBackground(ui.surface(0xe10b1514,0x4072ffdc,24));
  b.setVisibility(View.GONE);
  var params=new LinearLayout.LayoutParams(-2,-2);
  params.topMargin=ui.dp(6);
  header.addView(b,params);
  return b;
 }

 private void show(Button button,String label,String hint,int color){
  if(!label.contentEquals(button.getText())){
   button.setText(label);
   button.setContentDescription(label+", "+hint);
   button.setTextColor(color);
   button.setCompoundDrawableTintList(ColorStateList.valueOf(color));
  }
  button.setVisibility(View.VISIBLE);
 }

 boolean enabled(String key){return prefs.getBoolean(key,VOLUME.equals(key));}
 void toggle(String key,boolean on){
  prefs.edit().putBoolean(key,on).apply();
  if(LEVEL.equals(key))level.enabled(on);
  if(TRACK.equals(key) && !on && tracking)clearTarget();
  if(PALM.equals(key))updatePalm();
 }

 private boolean ready(){
  return camera.editable() && host.action!=null && host.action.isEnabled()
    && host.action.getText().toString().startsWith("Filmer");
 }
 private boolean active(){
  return host.hasWindowFocus() && host.getLifecycle().getCurrentState()==Lifecycle.State.RESUMED;
 }
 boolean key(KeyEvent event){
  boolean available=enabled(VOLUME) && active() && host.action!=null && host.action.isEnabled()
     && !host.exporting && (ready() || host.busy || host.recording!=null);
  return keys.dispatch(event,available,()->host.action.performClick());
 }

 boolean palmReady(){return armed && active() && ready() && !ui.panelOpen();}
 void updatePalm(){
  armed=enabled(PALM) && ready() && camera.active.front() && !ui.panelOpen();
  analysis.enablePalm(armed);
  if(!armed)hand.setVisibility(View.GONE);
  else palmProgress(0);
 }
 void palmFailed(){
  toggle(PALM,false);
  ui.feedback("Détection de la paume indisponible");
 }
 void palmProgress(float amount){
  if(!armed || !palmReady()){hand.setVisibility(View.GONE);return;}
  if(amount>=1){
   host.action.performClick();
   return;
  }
  if(amount>0)show(hand,"Gardez la main ouverte","désactiver",CameraUi.MINT);
  else if(tracking || holding)hand.setVisibility(View.GONE);
  else show(hand,"Montrez la paume","désactiver",CameraUi.WHITE);
 }

 void clearTarget(){
  if(tracking || holding)camera.releaseFocus();
  tracking=holding=false;
  analysis.stop();
  overlay.clearFocusMark();
  target.setVisibility(View.GONE);
  if(armed)palmProgress(0);
 }

 void focus(float x,float y,boolean lock){
  clearTarget();
  float u=x/host.view.getWidth(),v=y/host.view.getHeight();
  overlay.mark(displayX(u),v);
  if(!camera.focus(x,y,lock))return;
  if(lock){
   holding=true;
   show(target,"Verrouillage…","annuler",CameraUi.WHITE);
  }else if(enabled(TRACK) && camera.lens().af){
   tracking=true;
   lastX=u;
   lastY=v;
   metered=SystemClock.uptimeMillis();
   analysis.start(u,v);
  }
  if(armed)palmProgress(0);
 }
 private float displayX(float u){return host.view.getScaleX()<0?1-u:u;}
 void focusResult(boolean ok){if(!tracking && !holding)overlay.result(ok);}

 void locked(boolean af,boolean ae){
  if(!holding)return;
  overlay.lock();
  String label=af && ae?"AF / AE verrouillés":af?"Mise au point verrouillée":"Exposition verrouillée";
  show(target,label,"déverrouiller",ViewfinderOverlay.AMBER);
  target.announceForAccessibility(label);
 }

 void lockFailed(String message){
  clearTarget();
  if(camera.editable())ui.feedback(message);
 }

 void tracked(float x,float y){
  if(!tracking)return;
  show(target,"Suivi actif","arrêter le suivi",CameraUi.MINT);
  overlay.track(displayX(x),y);
  long now=SystemClock.uptimeMillis();
  // Give the lens time to settle. Refresh even for changes in depth with little lateral motion.
  if(now-metered<600 || (now-metered<2200 && Math.hypot(lastX-x,lastY-y)<0.035))return;
  metered=now;
  lastX=x;
  lastY=y;
  camera.follow(x*host.view.getWidth(),y*host.view.getHeight());
 }

 void trackingLost(){
  clearTarget();
  if(camera.editable())ui.feedback("Suivi interrompu · touchez un détail du sujet");
 }
}
