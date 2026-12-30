package ee.studio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.View;

/** Preview-only level for the portrait viewfinder. Near flat, roll gives way to a two-axis target. */
final class HorizonLevel extends View implements SensorEventListener {
 private final SensorManager sensors;
 private final Sensor sensor;
 private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final float dp;
 private boolean requested,visible,listening,flat,level;
 private long last;
 private float x,y,z,roll,dx,dy;

 HorizonLevel(Context context){
  super(context);
  sensors=context.getSystemService(SensorManager.class);
  Sensor gravity=sensors==null?null:sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
  sensor=gravity==null && sensors!=null?sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER):gravity;
  dp=getResources().getDisplayMetrics().density;
  paint.setStrokeCap(Paint.Cap.ROUND);
  paint.setStyle(Paint.Style.STROKE);
  setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
 }

 boolean available(){return sensor!=null;}

 void enabled(boolean on){
  requested=on;
  updateListener();
 }

 @Override public void onVisibilityAggregated(boolean isVisible){
  super.onVisibilityAggregated(isVisible);
  visible=isVisible;
  updateListener();
 }

 @Override public void onWindowFocusChanged(boolean focused){
  super.onWindowFocusChanged(focused);
  updateListener();
 }

 @Override protected void onDetachedFromWindow(){
  visible=false;
  updateListener();
  super.onDetachedFromWindow();
 }

 private void updateListener(){
  boolean need=requested && visible && hasWindowFocus() && available();
  if(need==listening)return;
  if(need){
   listening=sensors.registerListener(this,sensor,SensorManager.SENSOR_DELAY_GAME);
  }else{
   sensors.unregisterListener(this);
   listening=level=flat=false;
   last=0;
   invalidate();
  }
 }

 // The phone's Y axis points up, Canvas Y points down. The line is symmetric past 90°.
 static float rollDegrees(float x,float y){
  float angle=(float)Math.toDegrees(Math.atan2(x,y));
  return angle-180f*Math.round(angle/180f);
 }

 static boolean overhead(float planarFraction,boolean wasOverhead){
  return planarFraction<(wasOverhead?0.28f:0.21f);
 }

 static boolean aligned(float degrees,boolean wasAligned){
  return Math.abs(degrees)<=(wasAligned?1.5f:1f);
 }

 @Override public void onAccuracyChanged(Sensor sensor,int accuracy){}

 @Override public void onSensorChanged(SensorEvent event){
  if(!listening || event.timestamp<=last)return;
  // Filter the gravity vector before computing angles, so crossing ±180° never swings the line.
  float a=last==0?1f:1f-(float)Math.exp((last-event.timestamp)/90_000_000d);
  x+=a*(event.values[0]-x);
  y+=a*(event.values[1]-y);
  z+=a*(event.values[2]-z);
  float planar=(float)Math.hypot(x,y);
  float magnitude=(float)Math.hypot(planar,z);
  if(magnitude<1f)return;
  last=event.timestamp;
  float fraction=planar/magnitude;
  flat=overhead(fraction,flat);
  roll=rollDegrees(x,y);
  level=aligned(flat?(float)Math.toDegrees(Math.asin(fraction)):roll,level);
  dx=120*dp*x/magnitude;
  dy=-120*dp*y/magnitude;
  postInvalidateOnAnimation();
 }

 @Override protected void onDraw(Canvas c){
  if(last==0)return;
  c.save();
  c.translate(getWidth()/2f,getHeight()/2f+Math.min(52*dp,getHeight()*0.12f));
  drawGuide(c,0x99000000,3.6f*dp);
  drawGuide(c,level?CameraUi.MINT:CameraUi.WHITE,1.8f*dp);
  c.restore();
 }

 private void drawGuide(Canvas c,int tint,float stroke){
  paint.setColor(tint);
  paint.setStrokeWidth(stroke);
  if(flat){
   c.drawCircle(0,0,8*dp,paint);
   paint.setStrokeWidth(stroke+4*dp);
   c.drawPoint(level?0:dx,level?0:dy,paint);
  }else if(level){
   c.drawLine(-48*dp,0,48*dp,0,paint);
  }else{
   c.drawLine(-48*dp,0,-35*dp,0,paint);
   c.drawLine(35*dp,0,48*dp,0,paint);
   c.save();
   c.rotate(roll);
   c.drawLine(-30*dp,0,30*dp,0,paint);
   c.restore();
  }
 }
}
