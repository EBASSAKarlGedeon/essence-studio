package ee.studio;

import android.graphics.Bitmap;
import android.graphics.PointF;

/** Serial, per-tap tracker for upright preview samples, typically 144 × 256. */
final class SubjectTracker {
 // A 24 px patch, sampled in 2 × 2 blocks to suppress sensor noise and aliasing.
 private static final int HALF=12, COUNT=HALF*HALF, RANGE=22, SPAN=2*RANGE+1;
 private final float[] original=new float[COUNT],recent=new float[COUNT];
 private final float[] scores=new float[SPAN*SPAN];
 private static final int SIDE=2*(HALF+RANGE);
 private final int[] pixels=new int[SIDE*SIDE];
 private int origin;
 private int width,height,x,y;
 private float offsetX,offsetY;
 private boolean active;

 boolean start(Bitmap frame,float u,float v){
  active=false;
  width=frame.getWidth();
  height=frame.getHeight();
  if(width<2*HALF || height<2*HALF || !(u>=0 && u<=1 && v>=0 && v<=1))return false;
  x=Math.max(HALF,Math.min(width-HALF,Math.round(u*width)));
  y=Math.max(HALF,Math.min(height-HALF,Math.round(v*height)));
  offsetX=u*width-x;
  offsetY=v*height-y;
  read(frame,x,y,x,y);
  active=learn(true);
  return active;
 }

 PointF update(Bitmap frame){
  if(!active)return null;
  active=false;
  if(frame.getWidth()!=width || frame.getHeight()!=height)return null;
  int left=Math.max(HALF,x-RANGE),right=Math.min(width-HALF,x+RANGE);
  int top=Math.max(HALF,y-RANGE),bottom=Math.min(height-HALF,y+RANGE);
  read(frame,left,top,right,bottom);
  float best=0;
  int bx=x,by=y;
  for(int j=top;j<=bottom;j++)for(int i=left;i<=right;i++){
   float score=match(i,j);
   scores[(j-top)*SPAN+(i-left)]=score;
   // Prefer near matches only when visual similarity is nearly tied.
   float rank=score-0.00005f*((i-x)*(i-x)+(j-y)*(j-y));
   if(rank>best){best=rank;bx=i;by=j;}
  }
  if(best<0.64f)return null;
  // A second, separate peak usually indicates repetitive texture or a lookalike.
  for(int j=top;j<=bottom;j++)for(int i=left;i<=right;i++){
   if((i-bx)*(i-bx)+(j-by)*(j-by)>HALF*HALF &&
      scores[(j-top)*SPAN+(i-left)]>=best-0.025f)return null;
  }
  x=bx;
  y=by;
  float u=(x+offsetX)/width,v=(y+offsetY)/height;
  if(u<0 || u>1 || v<0 || v>1)return null;
  if(best>0.76f)learn(false);
  active=true;
  return new PointF(u,v);
 }

 // Copy only the search window. The caller can reuse the bitmap immediately.
 private void read(Bitmap frame,int left,int top,int right,int bottom){
  int w=right-left+2*HALF,h=bottom-top+2*HALF;
  origin=(top-HALF)*SIDE+left-HALF;
  frame.getPixels(pixels,0,SIDE,left-HALF,top-HALF,w,h);
  for(int j=0;j<h;j++)for(int i=j*SIDE;i<j*SIDE+w;i++){
   int c=pixels[i];
   pixels[i]=(((c>>16)&255)+2*((c>>8)&255)+(c&255))>>2;
  }
  // Forward pass keeps the next row and column intact for each four-pixel average.
  for(int j=0;j<h-1;j++)for(int i=j*SIDE;i<j*SIDE+w-1;i++){
   pixels[i]=(pixels[i]+pixels[i+1]+pixels[i+SIDE]+pixels[i+SIDE+1])>>2;
  }
 }

 private boolean learn(boolean first){
  int sum=0,squared=0;
  for(int j=y-HALF;j<y+HALF;j+=2)for(int i=x-HALF;i<x+HALF;i+=2){
   int l=pixels[j*SIDE+i-origin];
   sum+=l;
   squared+=l*l;
  }
  float mean=sum/(float)COUNT;
  float energy=squared-mean*sum;
  if(energy<COUNT*7*7)return false;
  float scale=1f/(float)Math.sqrt(energy);
  int k=0;
  for(int j=y-HALF;j<y+HALF;j+=2)for(int i=x-HALF;i<x+HALF;i+=2){
   float normalized=(pixels[j*SIDE+i-origin]-mean)*scale;
   if(first)original[k]=recent[k]=normalized;
   else recent[k]=recent[k]*0.8f+normalized*0.2f;
   k++;
  }
  return true;
 }

 // Zero-mean normalized cross-correlation tolerates exposure changes. Keep the
 // original tap as a permanent reference so gradual updates cannot drift away.
 private float match(int cx,int cy){
  int sum=0,squared=0,k=0;
  float anchor=0,adaptive=0;
  for(int j=cy-HALF;j<cy+HALF;j+=2)for(int i=cx-HALF;i<cx+HALF;i+=2){
   int l=pixels[j*SIDE+i-origin];
   sum+=l;
   squared+=l*l;
   anchor+=l*original[k];
   adaptive+=l*recent[k];
   k++;
  }
  float energy=squared-sum*(sum/(float)COUNT);
  if(energy<COUNT*4*4)return 0;
  float scale=1f/(float)Math.sqrt(energy);
  if(anchor*scale<0.48f)return 0;
  return (anchor*0.4f+adaptive*0.6f)*scale;
 }
}
