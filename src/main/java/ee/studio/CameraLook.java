package ee.studio;

import android.graphics.ColorMatrixColorFilter;

/** The same color transform drives the preview tiles and the full-resolution camera. */
record CameraLook(Filter filter,int intensity,int smooth,int glow,boolean autoFrame,int blur) {
 CameraLook(Filter filter,int intensity,int smooth,int glow){
  this(filter,intensity,smooth,glow,false,0);
 }
 static final CameraLook ORIGINAL=new CameraLook(Filter.ORIGINAL,100,0,0);

 boolean colored(){return filter!=Filter.ORIGINAL && intensity>0;}
 boolean beauty(){return smooth>0 || glow>0;}
 boolean portrait(){return autoFrame || blur>0;}
 boolean active(){return colored() || beauty() || portrait();}
 CameraLook color(Filter preset,int level){return new CameraLook(preset,level,smooth,glow,autoFrame,blur);}
 CameraLook beauty(int amount,int light){return new CameraLook(filter,intensity,amount,light,autoFrame,blur);}
 CameraLook portrait(boolean follow,int level){return new CameraLook(filter,intensity,smooth,glow,follow,level);}

 enum Filter {
  ORIGINAL("Original",1,1,1,1,1,0,0,0),
  DAWN("Aube",1.08f,1.02f,0.93f,1.03f,0.94f,8,3,1),
  BREEZE("Brise",0.91f,1.03f,1.11f,1.08f,0.86f,1,6,11),
  VIVID("Vif",1.02f,1.01f,1.02f,1.15f,1.42f,0,0,0),
  PEACH("Pêche",1.08f,0.96f,0.98f,0.96f,0.86f,13,4,7),
  VELVET("Velours",1f,0.94f,0.91f,0.88f,0.64f,6,6,12),
  MONO("Mono",1,1,1,1.22f,0,0,0,0);

  final String label;
  final ColorMatrixColorFilter thumbnail;
  // Three rows: RGB coefficients and bias, in normalized camera color space.
  final float[] rows=new float[12];

  Filter(String label,float red,float green,float blue,float contrast,float saturation,
         int r,int g,int b){
   this.label=label;
   float[] gains={red,green,blue},offsets={r,g,b},luma={0.2126f,0.7152f,0.0722f};
   float[] matrix=new float[20];
   for(int i=0;i<3;i++){
    for(int j=0;j<3;j++){
     float s=(i==j?saturation:0)+(1-saturation)*luma[j];
     matrix[5*i+j]=rows[4*i+j]=s*gains[i]*contrast;
    }
    rows[4*i+3]=offsets[i]/255f+(1-contrast)*0.5f;
    matrix[5*i+4]=rows[4*i+3]*255;
   }
   matrix[18]=1;
   thumbnail=new ColorMatrixColorFilter(matrix);
  }
 }
}
