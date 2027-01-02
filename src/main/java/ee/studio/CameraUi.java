package ee.studio;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.WindowInsets;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.camera.core.ZoomState;
import androidx.camera.lifecycle.ProcessCameraProvider;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;

final class CameraUi {
 static final int MINT=0xff91efd1, WHITE=0xfff5faf8;
 private static final int GLASS=0xbb0b1514;
 enum Length {
  DEFAULT(0,"Défaut"), FIFTEEN(15,"15 s"), MINUTE(60,"60 s"), FIVE(300,"5 min"), TEN(600,"10 min");
  final int seconds;
  final String label;
  Length(int seconds,String label){this.seconds=seconds;this.label=label;}
 }
 private Length length=Length.DEFAULT;
 Length length(){return length;}
 void length(Length next){
  length=next;
  controls.edit().putInt("videoSeconds",next.seconds).apply();
 }

 enum Delay {
  NONE(0), SHORT(3), MEDIUM(5), LONG(10);
  final int seconds;
  Delay(int seconds){this.seconds=seconds;}
 }

 private final Studio host;
 private final FrameLayout root;
 private final LightBar lightBar;
 private boolean screenLit;
 private final android.content.SharedPreferences controls;
 private final ViewfinderOverlay overlay;
 final CameraAids aids;
 private final ExposureBar exposure;
 private final Runnable dismissExposure=this::hideExposure;
 private Delay delay=Delay.SHORT;
 private boolean grid;
 private final CameraSetup camera;
 private final QuickSettings settings;
 private final LookPanel effects;
 private final Button effectsButton;
 private final LinearLayout header, sources, tools, shortcuts, zoomBar, dock;
 private final Button summary,tune,flip;
 private final DecimalFormat zoomFormat=new DecimalFormat("0.#");
 private int safeTop,safeBottom;
 private float minZoom,maxZoom;
 private boolean expanded;
 private final OnBackPressedCallback back=new OnBackPressedCallback(false){
  @Override public void handleOnBackPressed(){
   if(lightBar.open())showLights(false);
   else if(effectsOpen())dismissEffects();
   else expand(false);
  }
 };

 int dp(int value){return Math.round(value*host.getResources().getDisplayMetrics().density);}

 CameraUi(Studio studio,FrameLayout root){
  host=studio;
  this.root=root;
  camera=new CameraSetup(host,this);
  controls=host.getSharedPreferences("camera-controls",Studio.MODE_PRIVATE);
  int savedLength=controls.getInt("videoSeconds",0);
  for(Length item:Length.values())if(item.seconds==savedLength)length=item;
  int seconds=controls.getInt("timer",3);
  for(Delay item:Delay.values())if(seconds==item.seconds)delay=item;
  grid=controls.getBoolean("grid",false);
  HorizonLevel level=new HorizonLevel(host);
  root.addView(level,root.indexOfChild(host.view)+1,new FrameLayout.LayoutParams(-1,-1));
  overlay=new ViewfinderOverlay(host);
  overlay.grid(grid);
  root.addView(overlay,root.indexOfChild(level)+1,new FrameLayout.LayoutParams(-1,-1));
  root.setBackgroundColor(0xff050a09);
  host.getOnBackPressedDispatcher().addCallback(host,back);
  host.count.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));

  header=column();
  header.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
    new int[]{0xf0050a09,0x9905100e,0x0005100e}));
  root.addView(header,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
  LinearLayout heading=row();
  TextView title=new TextView(host);
  title.setText(R.string.app_name);
  title.setTextSize(18);
  title.setSingleLine();
  title.setEllipsize(android.text.TextUtils.TruncateAt.END);
  title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
  title.setTextColor(WHITE);
  title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
  title.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_wave,0,0,0);
  title.setCompoundDrawablePadding(dp(9));
  heading.addView(title,new LinearLayout.LayoutParams(0,-2,1));
  summary=button("",v->{
   if(!expanded)settingsPage(true);
   expand(!expanded);
  });
  summary.setTextColor(WHITE);
  summary.setTextSize(13);
  summary.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.ic_down,0);
  summary.setCompoundDrawablePadding(dp(6));
  summary.setPadding(dp(8),0,0,0);
  summary.setVisibility(View.INVISIBLE);
  heading.addView(summary,new LinearLayout.LayoutParams(-2,-2));
  header.addView(heading);

  host.status=new TextView(host);
  host.status.setGravity(Gravity.CENTER);
  host.status.setTextSize(14);
  host.status.setShadowLayer(dp(3),0,dp(1),0xff000000);
  host.status.setBackground(surface(0xaf07100f,0,18));
  host.status.setTextColor(WHITE);
  host.status.setLineSpacing(dp(2),1);
  host.status.setPadding(dp(14),dp(8),dp(14),dp(8));
  var statusParams=new LinearLayout.LayoutParams(-2,-2);
  statusParams.topMargin=dp(8);
  header.addView(host.status,statusParams);
  sources=row();
  header.addView(sources,new LinearLayout.LayoutParams(-2,-2));

  aids=new CameraAids(host,this,camera,controls,header,overlay,level);
  dock=column();
  dock.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
    new int[]{0x0005100e,0x9305100e,0xf5050a09}));
  root.addView(dock,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
  settings=new QuickSettings(host,this,camera);
  var sheetParams=new LinearLayout.LayoutParams(-1,-2);
  sheetParams.bottomMargin=dp(12);
  dock.addView(settings,sheetParams);
  effects=new LookPanel(host,this,camera);
  dock.addView(effects,new LinearLayout.LayoutParams(sheetParams));
  effectsButton=button("Effets",v->{
   if(!camera.startEffects())return;
   hideExposure();
   effects.open();
   back.setEnabled(true);
   effectVisibility();
   reveal(effects);
  });
  effectsButton.setTextSize(14);
  effectsButton.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_effects,0,0,0);
  effectsButton.setCompoundDrawablePadding(dp(6));
  effectsButton.setPadding(dp(14),0,dp(14),0);
  lightBar=new LightBar(host,this,camera,effectsButton);
  var effectParams=new LinearLayout.LayoutParams(-1,-2);
  effectParams.bottomMargin=dp(8);
  dock.addView(lightBar,effectParams);
  effectLabel();
  exposure=new ExposureBar(host,this,camera);
  exposure.setVisibility(View.GONE);
  exposure.setBackground(surface(0xea0b1514,0,24));
  exposure.setPadding(dp(16),0,dp(6),0);
  var exposureParams=new LinearLayout.LayoutParams(-1,-2);
  exposureParams.bottomMargin=dp(8);
  dock.addView(exposure,exposureParams);
  tools=row();
  dock.addView(tools);
  zoomBar=row();
  zoomBar.setBackground(surface(GLASS,0,28));
  FrameLayout center=new FrameLayout(host);
  center.addView(zoomBar,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
  tools.addView(center,new LinearLayout.LayoutParams(0,-2,1));
  tune=button("",v->{
   if(!expanded)settingsPage(false);
   expand(!expanded);
  });
  tune.setContentDescription("Réglages de la caméra");
  tune.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_tune,0,0,0);
  tune.setPadding(dp(12),0,dp(12),0);
  tune.setBackground(surface(GLASS,0x5078ffdc,24));
  tools.addView(tune,new LinearLayout.LayoutParams(dp(48),dp(48)));

  shortcuts=row();
  shortcuts.setPadding(0,dp(12),0,0);
  dock.addView(shortcuts);
  flip=button("Inverser",v->camera.flip());
  flip.setContentDescription("Passer à la caméra arrière");
  sideButton(flip,R.drawable.ic_flip);
  updateAvailability();

  root.setOnApplyWindowInsetsListener((v,i)->{
   var safe=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
   safeTop=safe.top;
   safeBottom=safe.bottom;
   header.setPadding(dp(18)+safe.left,dp(6)+safe.top,dp(18)+safe.right,dp(24));
   dock.setPadding(dp(12)+safe.left,dp(24),dp(12)+safe.right,dp(16)+safe.bottom);
   layoutPreview(root);
   return i;
  });
  root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
   if(r-l!=or-ol || b-t!=ob-ot)layoutPreview(v);
  });
  configureGestures();
 }

 private LinearLayout row(){
  LinearLayout row=new LinearLayout(host);
  row.setGravity(Gravity.CENTER);
  return row;
 }

 private LinearLayout column(){
  LinearLayout column=row();
  column.setOrientation(LinearLayout.VERTICAL);
  column.setGravity(Gravity.CENTER_HORIZONTAL);
  return column;
 }

 void connect(ProcessCameraProvider provider){camera.connect(provider);}

 private void settingsPage(boolean video){settings.showVideo(video);}

 private boolean effectsOpen(){return effects.getVisibility()==View.VISIBLE;}

 void dismissEffects(){
  if(!effectsOpen())return;
  effects.close();
  back.setEnabled(expanded);
  camera.finishEffects();
  effectVisibility();
 }

 void thumbnail(android.graphics.Bitmap image){effects.thumbnail(image);}
 void faceCount(int count){effects.faceCount(count);}
 void subject(LookProcessor.Subject status){effects.subject(status);}

 Switch cameraSwitch(String name){
  Switch control=new Switch(host);
  control.setText(name);
  control.setTextSize(15);
  control.setTextColor(CameraUi.WHITE);
  control.setMinHeight(dp(48));
  control.setSwitchPadding(dp(8));
  int[][] states={{android.R.attr.state_checked},{}};
  control.setThumbTintList(new ColorStateList(states,new int[]{CameraUi.MINT,0xffbfceca}));
  control.setTrackTintList(new ColorStateList(states,new int[]{0xff2c775f,0xff40504d}));
  return control;
 }

 void effectLabel(){
  CameraLook look=camera.look;
  String label=look.colored()?look.filter().label:look.beauty()?"Beauté":"Effets";
  if(look.beauty() && look.colored())label+=" · Beauté";
  if(look.portrait()){
   String mode=look.blur()>0?(look.autoFrame()?"Portrait auto":"Portrait"):"Cadrage auto";
   label=look.colored()?look.filter().label+" · "+mode:mode;
  }
  if(label.contentEquals(effectsButton.getText()) && effectsButton.getContentDescription()!=null)return;
  effectsButton.setText(label);
  effectsButton.setContentDescription(look.active()?"Effets actifs, "+label:"Filtres, beauté et portrait");
  effectsButton.setSelected(look.active());
  int tint=look.active()?MINT:WHITE;
  effectsButton.setTextColor(tint);
  effectsButton.setCompoundDrawableTintList(ColorStateList.valueOf(tint));
  effectsButton.setBackground(surface(look.active()?0xf01b4036:GLASS,0x5078ffdc,24));
 }

 boolean panelOpen(){return expanded || effectsOpen() || lightBar.open();}
 private void effectVisibility(){
  lightBar.setVisibility(expanded || effectsOpen() || exposure.getVisibility()==View.VISIBLE
    ?View.GONE:tools.getVisibility());
  aids.updatePalm();
 }

 void showLights(boolean show){
  lightBar.show(show);
  aids.updatePalm();
  back.setEnabled(lightBar.open() || effectsOpen() || expanded);
 }

 void lightChanged(){lightBar.refresh();}

 void screenLight(boolean on){
  screenLit=on;
  root.setBackgroundColor(on?0xfffff8ec:0xff050a09);
  layoutPreview(root);
 }

 Delay delay(){return delay;}
 int countdownMillis(){return delay.seconds*1000;}
 String recordLabel(boolean silent){
  String label=silent?"Filmer sans son":"Filmer";
  return delay.seconds==0?label:label+" · "+delay.seconds+" s";
 }
 void delay(Delay next){
  delay=next;
  controls.edit().putInt("timer",next.seconds).apply();
  if(host.action.getText().toString().startsWith("Filmer"))host.action.setText(recordLabel(host.silent()));
 }

 boolean grid(){return grid;}
 void grid(boolean enabled){
  grid=enabled;
  overlay.grid(enabled);
  controls.edit().putBoolean("grid",enabled).apply();
 }

 void exposureChanged(){
  exposure.refresh();
  settings.exposureChanged();
 }
 void holdExposure(){exposure.removeCallbacks(dismissExposure);}
 void keepExposureVisible(){
  holdExposure();
  if(exposure.getVisibility()==View.VISIBLE)exposure.postDelayed(dismissExposure,5000);
 }
 private void hideExposure(){
  holdExposure();
  exposure.setVisibility(View.GONE);
  effectVisibility();
 }

 private void focusAt(float x,float y,boolean lock){
  if(!camera.editable())return;
  if(lightBar.open()){showLights(false);return;}
  if(expanded){expand(false);return;}
  if(effectsOpen()){dismissEffects();return;}
  aids.focus(x,y,lock);
  if(camera.exposure().isExposureCompensationSupported()){
   exposure.refresh();
   exposure.setVisibility(View.VISIBLE);
   effectVisibility();
   keepExposureVisible();
  }
 }

 void feedback(String text){
  Toast.makeText(host,text,Toast.LENGTH_SHORT).show();
 }

 private void layoutPreview(View root){
  if(root.getWidth()==0 || root.getHeight()==0)return;
  float ratio=camera.active==null?9f/16f:camera.active.frame().ratio.floatValue();
  int space=root.getHeight()-safeTop-safeBottom;
  if(space<=0)return;
  int width=Math.min(root.getWidth(),Math.round(space*ratio));
  // The luminous surround is outside the viewfinder. Keep the full camera frame and guide aligned.
  if(screenLit)width=Math.round(width*0.82f);
  int height=Math.round(width/ratio);
  int margin=Math.max(0,(space-height-dp(62))/2);
  FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)host.view.getLayoutParams();
  if(p.width==width && p.height==height && p.topMargin==safeTop+margin)return;
  p.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;
  p.width=width;
  p.height=height;
  p.topMargin=safeTop+margin;
  host.view.setLayoutParams(p);
  overlay.setLayoutParams(new FrameLayout.LayoutParams(p));
  aids.level.setLayoutParams(new FrameLayout.LayoutParams(p));
 }

 void cameraChanged(){
  CameraSetup.Options o=camera.active;
  if(o==null)return;
  if(lightBar.open())showLights(false);
  hideExposure();
  // PreviewView already mirrors the front camera. Undo that default for an unmirrored take.
  host.view.setScaleX(o.front() && !o.mirror()?-1f:1f);
  String description=o.frame().label()+"    "+CameraSetup.name(o.quality())+" · "+(o.fps()==0?"Auto":o.fps());
  summary.setText(description);
  summary.setContentDescription("Réglages vidéo, "+summary.getText());
  summary.setVisibility(View.VISIBLE);
  flip.setContentDescription(o.front()?"Passer à la caméra arrière":"Passer à la caméra avant");
  settings.refresh();
  effects.cameraChanged();
  effectLabel();
  layoutPreview(host.view.getRootView());
  zoomChanged(camera.zoomState());
  updateAvailability();
 }

 private void updateAvailability(){
  boolean enabled=camera.editable();
  aids.updatePalm();
  lightBar.refresh();
  flip.setEnabled(enabled && camera.canFlip());
  flip.setAlpha(flip.isEnabled()?1f:0.45f);
  tune.setEnabled(enabled);
  tune.setAlpha(enabled?1f:0.45f);
  summary.setEnabled(enabled);
  effectsButton.setEnabled(enabled);
  effectsButton.setAlpha(enabled?1f:0.45f);
  if(enabled)camera.restorePreviewIfNeeded();
  for(int i=0;i<zoomBar.getChildCount();i++)zoomBar.getChildAt(i).setEnabled(enabled);
  zoomBar.setAlpha(enabled?1f:0.45f);
  if(!enabled){
   if(lightBar.open())showLights(false);
   hideExposure();
   if(expanded)expand(false);
   dismissEffects();
  }
 }

 private void expand(boolean show){
  if(show && !camera.editable())return;
  if(show){
   if(lightBar.open())showLights(false);
   dismissEffects();
   hideExposure();
  }
  expanded=show;
  back.setEnabled(show);
  tune.setSelected(show);
  tune.setContentDescription(show?"Fermer les réglages":"Réglages de la caméra");
  tune.setCompoundDrawablesWithIntrinsicBounds(show?R.drawable.ic_close:R.drawable.ic_tune,0,0,0);
  tune.setCompoundDrawableTintList(ColorStateList.valueOf(show?0xff0c241f:WHITE));
  tune.setBackground(surface(show?MINT:GLASS,0x5084ddc5,24));
  summary.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,show?R.drawable.ic_up:R.drawable.ic_down,0);
  if(show)settings.refresh();
  settings.setVisibility(show?View.VISIBLE:View.GONE);
  effectVisibility();
  if(show)reveal(settings);
 }

 private void reveal(View panel){
  if(!android.animation.ValueAnimator.areAnimatorsEnabled())return;
  panel.setTranslationY(dp(14));
  panel.setAlpha(0f);
  panel.animate().translationY(0).alpha(1f).setDuration(175).start();
 }

 private void configureGestures(){
  ScaleGestureDetector pinch=new ScaleGestureDetector(host,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
   private float ratio;
   @Override public boolean onScaleBegin(ScaleGestureDetector detector){
    hideExposure();
    ratio=camera.zoom();
    return camera.editable();
   }
   @Override public boolean onScale(ScaleGestureDetector detector){
    ZoomState state=camera.zoomState();
    if(state==null)return false;
    ratio=Math.min(state.getMaxZoomRatio(),Math.max(state.getMinZoomRatio(),ratio*detector.getScaleFactor()));
    camera.zoomTo(ratio);
    return true;
   }
  });
  host.view.setContentDescription("Aperçu · touchez pour faire le point, maintenez pour verrouiller le point et l’exposition");
  // Accessibility clicks have no pointer location. Focus the center in that case.
  android.graphics.PointF tapPoint=new android.graphics.PointF(-1,-1);
  host.view.setOnClickListener(v->{
   if(tapPoint.x<0)focusAt(v.getWidth()/2f,v.getHeight()/2f,false);
   else focusAt(tapPoint.x,tapPoint.y,false);
  });
  host.view.setOnLongClickListener(v->{
   if(!camera.editable())return false;
   if(tapPoint.x<0)focusAt(v.getWidth()/2f,v.getHeight()/2f,true);
   else focusAt(tapPoint.x,tapPoint.y,true);
   return true;
  });
  int slop=android.view.ViewConfiguration.get(host).getScaledTouchSlop();
  host.view.setOnTouchListener(new View.OnTouchListener(){
   private boolean tap;
   private float downX,downY;
   private final Runnable lock=()->{
    if(!tap || !host.hasWindowFocus())return;
    tap=false;
    tapPoint.set(downX,downY);
    host.view.performLongClick();
    tapPoint.set(-1,-1);
   };
   @Override public boolean onTouch(View v,MotionEvent event){
    int action=event.getActionMasked();
    if(action==MotionEvent.ACTION_DOWN){
     tap=true;
     downX=event.getX();
     downY=event.getY();
     v.removeCallbacks(lock);
     v.postDelayed(lock,android.view.ViewConfiguration.getLongPressTimeout());
    }
    if(event.getPointerCount()>1 || action==MotionEvent.ACTION_CANCEL ||
       Math.hypot(event.getX()-downX,event.getY()-downY)>slop)tap=false;
    if(!tap || action==MotionEvent.ACTION_UP)v.removeCallbacks(lock);
    pinch.onTouchEvent(event);
    if(action==MotionEvent.ACTION_UP && tap){
     tapPoint.set(event.getX(),event.getY());
     v.performClick();
     tapPoint.set(-1,-1);
    }
    return true;
   }
  });
 }

 void zoomChanged(ZoomState state){
  if(state==null || state.getMinZoomRatio()>=state.getMaxZoomRatio()){
   zoomBar.setVisibility(View.INVISIBLE);
   return;
  }
  zoomBar.setVisibility(View.VISIBLE);
  if(minZoom!=state.getMinZoomRatio() || maxZoom!=state.getMaxZoomRatio()){
   minZoom=state.getMinZoomRatio();
   maxZoom=state.getMaxZoomRatio();
   zoomBar.removeAllViews();
   List<Float> stops=new ArrayList<>();
   if(minZoom<0.99f)stops.add(minZoom);
   for(float z:new float[]{1f,2f,4f}){
    if(z>=minZoom && z<maxZoom && stops.size()<3)stops.add(z);
   }
   stops.add(maxZoom);
   for(float z:stops){
    Button b=button("",v->camera.zoomTo(z));
    b.setTag(z);
    b.setTextSize(14);
    b.setContentDescription("Zoom "+zoomFormat.format(z)+" fois");
    b.setEnabled(camera.editable());
    zoomBar.addView(b,new LinearLayout.LayoutParams(dp(54),dp(48),1));
   }
  }
  float current=state.getZoomRatio();
  float closest=Float.MAX_VALUE;
  int selected=0;
  for(int i=0;i<zoomBar.getChildCount();i++){
   float z=(float)zoomBar.getChildAt(i).getTag();
   float distance=Math.abs((float)Math.log(z/current));
   if(distance<closest){closest=distance;selected=i;}
  }
  for(int i=0;i<zoomBar.getChildCount();i++){
   Button b=(Button)zoomBar.getChildAt(i);
   boolean active=selected==i;
   if(b.isSelected()!=active || b.getText().length()==0){
    b.setSelected(active);
    b.setTypeface(Typeface.DEFAULT,active?Typeface.BOLD:Typeface.NORMAL);
    b.setTextColor(active?MINT:WHITE);
    b.setBackground(surface(active?0xff203b34:0x01070d0c,0x4481fbd4,24));
   }
   String label=zoomFormat.format(active?current:(float)b.getTag())+(active?"×":"");
   if(!label.contentEquals(b.getText()))b.setText(label);
   b.setStateDescription(active?"Zoom actuel "+label:null);
  }
 }

 Button button(String label,View.OnClickListener listener){
  Button b=new Button(host);
  style(b,label,listener);
  return b;
 }

 private void style(Button b,String label,View.OnClickListener listener){
  b.setAllCaps(false);
  b.setText(label);
  b.setGravity(Gravity.CENTER);
  b.setLetterSpacing(0);
  b.setOnClickListener(listener);
  b.setTextColor(WHITE);
  b.setMinWidth(0);
  b.setMinimumWidth(0);
  b.setMinHeight(dp(48));
  b.setMinimumHeight(dp(48));
  b.setStateListAnimator(null);
  b.setBackground(surface(0x01070d0c,0x4072ffdc,24));
  b.setPadding(0,0,0,0);
 }

 private void sideButton(Button b,int icon){
  b.setTextSize(13);
  b.setCompoundDrawablePadding(dp(21));
  GradientDrawable circle=new GradientDrawable();
  circle.setShape(GradientDrawable.OVAL);
  circle.setColor(0xff192421);
  circle.setStroke(dp(1),0x40d3f9eb);
  LayerDrawable badge=new LayerDrawable(new Drawable[]{circle,host.getDrawable(icon)});
  int inset=dp(13);
  badge.setLayerInset(1,inset,inset,inset,inset);
  badge.setLayerSize(1,dp(26),dp(26));
  badge.setBounds(0,0,dp(52),dp(52));
  b.setCompoundDrawables(null,badge,null,null);
  b.setPadding(0,dp(18),0,dp(4));
  b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},
    new int[]{0xff9caba7,WHITE}));
  shortcuts.addView(b,icon==R.drawable.ic_play?0:-1,new LinearLayout.LayoutParams(0,-2,1));
 }

 static void recordingStarted(Button action){
  if(action instanceof ShutterButton shutter && shutter.isEnabled())shutter.showShutterOnly(true);
 }

 // Preserve each shortcut's own visibility and the shutter's position.
 // Keep the platform button for Studio’s native Material theme.
 @android.annotation.SuppressLint("AppCompatCustomView")
 private final class ShutterButton extends Button {
  private boolean isolated;

  private final android.graphics.Paint arc=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
  private float remaining=-1f;

  ShutterButton(){
   super(CameraUi.this.host);
   arc.setStyle(android.graphics.Paint.Style.STROKE);
   arc.setStrokeWidth(dp(5));
   arc.setStrokeCap(android.graphics.Paint.Cap.ROUND);
  }

  // Read the playback clock only while the shutter is showing the stop icon.
  private final Runnable sampleSound=new Runnable(){
   @Override public void run(){
    if(!isolated || !isAttachedToWindow())return;
    if(host.limitUs>0 && host.recording!=null){
     remaining=Math.max(0f,1f-host.elapsedUs/(float)host.limitUs);
     postInvalidateOnAnimation();
     postDelayed(this,50);
     return;
    }
    if(host.player==null)return;
    long durationMs=(host.targetUs-host.offsetUs)/1000;
    if(durationMs>0){
     try{
      float elapsed=host.playbackEnded?1f:host.player.getCurrentPosition()/(float)durationMs;
      remaining=Math.max(0f,Math.min(1f,1f-elapsed));
     }catch(IllegalStateException released){
      remaining=-1f;
      invalidate();
      return;
     }
     postInvalidateOnAnimation();
    }
    if(!host.playbackEnded)postDelayed(this,50);
   }
  };

  @Override protected void onDetachedFromWindow(){
   removeCallbacks(sampleSound);
   super.onDetachedFromWindow();
  }

  void showShutterOnly(boolean capture){
   if(isolated==capture)return;
   isolated=capture;
   removeCallbacks(sampleSound);
   remaining=-1f;
   if(capture && (host.player!=null || host.limitUs>0))post(sampleSound);
   int visibility=capture?View.INVISIBLE:View.VISIBLE;
   overlay.setVisibility(visibility);
   aids.level.setVisibility(visibility);
   header.setVisibility(visibility);
   tools.setVisibility(visibility);
   effectVisibility();
   host.count.setVisibility(visibility);
   for(int i=0;i<shortcuts.getChildCount();i++){
    View child=shortcuts.getChildAt(i);
    if(child!=this)child.setVisibility(visibility);
   }
   dock.getBackground().setAlpha(capture?0:255);
   invalidate();
  }

  @Override public void setEnabled(boolean enabled){
   super.setEnabled(enabled);
   if(!enabled)showShutterOnly(false);
  }

  @Override protected void onDraw(android.graphics.Canvas canvas){
   if(!isolated){
    super.onDraw(canvas);
    return;
   }
   // Keep the accessible button label, but paint only its circular control.
   android.graphics.drawable.Drawable icon=getCompoundDrawables()[1];
   canvas.save();
   canvas.translate((getWidth()-icon.getBounds().width())/2f,getPaddingTop());
   icon.draw(canvas);
   if(remaining>=0f){
    float size=icon.getBounds().width();
    float inset=arc.getStrokeWidth()/2f;
    arc.setColor(0xff384643);
    canvas.drawCircle(size/2f,size/2f,size/2f-inset,arc);
    if(remaining>0f){
     arc.setColor(MINT);
     canvas.drawArc(inset,inset,size-inset,size-inset,-90f,-360f*remaining,false,arc);
    }
   }
   canvas.restore();
  }
 }

 Button reviewButton(){
  LastTakeButton review=new LastTakeButton(host,dp(52));
  style(review,"Revoir",v->review.openTake());
  sideButton(review,R.drawable.ic_play);
  return review;
 }

 Button control(String label,int icon,View.OnClickListener listener){
  if(icon==R.drawable.ic_folder){
   Button folder=button("",listener);
   folder.setContentDescription(label);
   folder.setCompoundDrawablesWithIntrinsicBounds(icon,0,0,0);
   folder.setPadding(dp(12),0,dp(12),0);
   folder.setBackground(surface(GLASS,0x5078ffdc,24));
   // Reserve this slot when a shared source hides the folder, keeping zoom centered.
   FrameLayout slot=new FrameLayout(host);
   slot.addView(folder,new FrameLayout.LayoutParams(dp(48),dp(48)));
   tools.addView(slot,0,new LinearLayout.LayoutParams(dp(48),dp(48)));
   return folder;
  }
  if(icon!=0){
   Button source=button(label,listener);
   source.setTextSize(14);
   source.setCompoundDrawablesRelativeWithIntrinsicBounds(icon,0,0,0);
   source.setCompoundDrawablePadding(dp(8));
   source.setBackground(surface(GLASS,0x5078ffdc,24));
   source.setPadding(dp(14),0,dp(14),0);
   var p=new LinearLayout.LayoutParams(-2,-2);
   p.setMargins(dp(4),dp(8),dp(4),0);
   p.gravity=Gravity.TOP;
   sources.addView(source,p);
   return source;
  }
  ShutterButton b=new ShutterButton();
  style(b,label,v->{
   if(lightBar.open())showLights(false);
   if(expanded)expand(false);
   dismissEffects();
   listener.onClick(v);
  });
   b.setTextSize(14);
   b.setTypeface(Typeface.DEFAULT_BOLD);
   b.setPadding(0,dp(4),0,dp(4));
   b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},
     new int[]{0xffa2b3ae,WHITE}));
   b.setCompoundDrawablePadding(dp(8));
   b.setBackground(null);
   b.addTextChangedListener(new android.text.TextWatcher(){
    public void beforeTextChanged(CharSequence s,int start,int count,int after){}
    public void afterTextChanged(android.text.Editable s){}
    public void onTextChanged(CharSequence s,int start,int before,int count){
     boolean stop=host.getString(R.string.stop_recording).contentEquals(s);
     boolean cancel=host.getString(R.string.cancel_take).contentEquals(s);
     boolean ready=s.toString().startsWith("Filmer");
     b.setCompoundDrawablesRelative(null,shutter(stop,cancel,ready),null,null);
     if(!stop)b.showShutterOnly(false);
     updateAvailability();
    }
   });
   shortcuts.addView(b,1,new LinearLayout.LayoutParams(0,-2,1.45f));
  return b;
 }

 android.graphics.drawable.Drawable shutter(boolean stop,boolean cancel,boolean ready){
  GradientDrawable ring=new GradientDrawable();
  ring.setShape(GradientDrawable.OVAL);
  ring.setSize(dp(82),dp(82));
  ring.setColor(0x9905100e);
  ring.setStroke(dp(3),stop?0xffff9187:WHITE);
  GradientDrawable core=new GradientDrawable();
  core.setColor(stop?0xffff8078:ready?MINT:0xff243e39);
  core.setCornerRadius(dp(stop?8:36));
  android.graphics.drawable.Drawable symbol=host.getDrawable(cancel?
    android.R.drawable.ic_menu_close_clear_cancel:ready||stop?R.drawable.ic_wave:
    R.drawable.studio_camera).mutate();
  symbol.setTint(stop?0x00000000:ready?0xff103c34:WHITE);
  android.graphics.drawable.LayerDrawable layers=new android.graphics.drawable.LayerDrawable(
    new android.graphics.drawable.Drawable[]{ring,core,symbol});
  int edge=dp(stop?24:8);
  layers.setLayerInset(1,edge,edge,edge,edge);
  int inset=dp(ready||stop||cancel?27:14);
  layers.setLayerSize(2,dp(82)-2*inset,dp(82)-2*inset);
  layers.setLayerInset(2,inset,inset,inset,inset);
  layers.setBounds(0,0,dp(82),dp(82));
  return layers;
 }
 RippleDrawable surface(int color,int ripple,int radius){
  GradientDrawable shape=new GradientDrawable();
  shape.setColor(color);
  shape.setCornerRadius(dp(radius));
  return new RippleDrawable(ColorStateList.valueOf(ripple),shape,null);
 }
}
