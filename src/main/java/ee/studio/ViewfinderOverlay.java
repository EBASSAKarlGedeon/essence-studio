package ee.studio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Sits above the PreviewView, outside the camera's video surface. */
final class ViewfinderOverlay extends View {
 private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final float dp;
 static final int AMBER=0xffffcb78;
 private boolean grid,focusing,locked,tracking;
 private float x,y;
 private int color;
 private final Runnable dismiss=this::clearFocusMark;

 ViewfinderOverlay(Context context){
  super(context);
  dp=getResources().getDisplayMetrics().density;
  paint.setStyle(Paint.Style.STROKE);
  setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
 }

 void grid(boolean enabled){
  grid=enabled;
  invalidate();
 }

 void mark(float x,float y){
  locked=tracking=false;
  this.x=x;
  this.y=y;
  color=CameraUi.WHITE;
  focusing=true;
  removeCallbacks(dismiss);
  postDelayed(dismiss,4000);
  invalidate();
 }

 void result(boolean success){
  if(!focusing)return;
  color=success?CameraUi.MINT:0xffffb475;
  removeCallbacks(dismiss);
  postDelayed(dismiss,1800);
  invalidate();
 }

 void lock(){
  removeCallbacks(dismiss);
  locked=focusing=true;
  color=AMBER;
  invalidate();
 }

 void track(float x,float y){
  removeCallbacks(dismiss);
  tracking=focusing=true;
  this.x=x;
  this.y=y;
  color=CameraUi.MINT;
  invalidate();
 }

 void clearFocusMark(){
  removeCallbacks(dismiss);
  locked=tracking=focusing=false;
  invalidate();
 }

 @Override protected void onDraw(Canvas canvas){
  if(grid){
   drawThirds(canvas,0x60000000,1.5f*dp);
   drawThirds(canvas,0x9affffff,Math.max(1,0.65f*dp));
  }
  if(focusing){
   canvas.save();
   canvas.translate(x*getWidth(),y*getHeight());
   drawTarget(canvas,0x80000000,3.5f*dp);
   drawTarget(canvas,color,1.8f*dp);
   canvas.restore();
  }
 }

 private void drawThirds(Canvas c,int tint,float stroke){
  paint.setColor(tint);
  paint.setStrokeWidth(stroke);
  float w=getWidth(),h=getHeight();
  for(int i=1;i<=2;i++){
   c.drawLine(w*i/3f,0,w*i/3f,h,paint);
   c.drawLine(0,h*i/3f,w,h*i/3f,paint);
  }
 }

 private void drawTarget(Canvas c,int tint,float stroke){
  paint.setStrokeWidth(stroke);
  paint.setColor(tint);
  float r=29*dp;
  if(tracking){
   for(int i=0;i<4;i++){
    c.drawLine(-r,-r,-r+11*dp,-r,paint);
    c.drawLine(-r,-r,-r,-r+11*dp,paint);
    c.rotate(90);
   }
   return;
  }
  c.drawCircle(0,0,r,paint);
  if(locked){
   c.drawRoundRect(-7*dp,-2*dp,7*dp,9*dp,2*dp,2*dp,paint);
   c.drawArc(-4*dp,-10*dp,4*dp,4*dp,180,180,false,paint);
   return;
  }
  for(int sign=-1;sign<=1;sign+=2){
   c.drawLine(sign*(r-6*dp),0,sign*r,0,paint);
   c.drawLine(0,sign*(r-6*dp),0,sign*r,paint);
  }
 }
}
