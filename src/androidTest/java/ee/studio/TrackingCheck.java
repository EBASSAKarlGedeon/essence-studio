package ee.studio;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PointF;

/** Synthetic, in-memory fixtures for tap tracking. Never opens a camera. */
final class TrackingCheck {
 private static final int W=144,H=256;
 private int checks;

 static int run(){
  TrackingCheck test=new TrackingCheck();
  test.exercise();
  return test.checks;
 }

 private void check(boolean ok,String label){
  if(!ok)throw new AssertionError(label);
  checks++;
 }

 private void exercise(){
  SubjectTracker tracker=new SubjectTracker();
  Bitmap image=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);
  Bitmap square=Bitmap.createBitmap(W,W,Bitmap.Config.ARGB_8888);
  try{
   image.eraseColor(Color.GRAY);
   check(!tracker.start(image,0.5f,0.5f),"Ignore uniform patch");
   target(image,72,128,0);
   check(tracker.start(image,0.5f,0.5f),"Acquire target");
   for(int[] step:new int[][]{{83,116,28},{98,118,-18},{116,133,40},{103,146,5}}){
    image.eraseColor(Color.GRAY);
    target(image,step[0],step[1],step[2]);
    near(tracker.update(image),step[0],step[1],"Move under changing light");
   }
   image.eraseColor(Color.GRAY);
   check(tracker.update(image)==null,"Lose obscured subject");
   target(image,103,146,5);
   check(tracker.update(image)==null,"Require a new tap after loss");

   check(tracker.start(image,103f/W,146f/H),"Retap");
   image.eraseColor(Color.GRAY);
   target(image,85,146,5);
   target(image,121,146,5);
   check(tracker.update(image)==null,"Reject identical alternatives");

   image.eraseColor(Color.GRAY);
   target(image,12,12,0);
   check(tracker.start(image,4f/W,6f/H),"Tap near edge");
   image.eraseColor(Color.GRAY);
   target(image,25,21,0);
   near(tracker.update(image),17,15,"Keep edge tap offset");
   check(tracker.update(square)==null,"Drop old lock on aspect change");
   square.eraseColor(Color.GRAY);
   target(square,72,72,0);
   check(tracker.start(square,0.5f,0.5f),"Acquire in square preview");
   square.eraseColor(Color.GRAY);
   target(square,60,91,0);
   PointF point=tracker.update(square);
   check(point!=null && Math.abs(point.x*W-60)<1 && Math.abs(point.y*W-91)<1,"Track square preview");
  }finally{
   image.recycle();
   square.recycle();
  }
 }

 private void near(PointF point,int x,int y,String label){
  check(point!=null && Math.abs(point.x*W-x)<1 && Math.abs(point.y*H-y)<1,label);
 }

 private static void target(Bitmap image,int x,int y,int offset){
  for(int i=-12;i<12;i++)for(int j=-12;j<12;j++){
   int l=offset+((i*i+j*j<94)?(i<j?38:206):115);
   image.setPixel(x+i,y+j,Color.rgb(l,l,l));
  }
 }
}
