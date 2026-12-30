package ee.studio;

import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import ee.studio.CameraLook.Filter;
import java.util.function.IntConsumer;

/** A compact live filter strip and independent portrait controls above the shutter. */
final class LookPanel extends ScrollView {
 private final CameraUi ui;
 private final CameraSetup camera;
 private enum Page { FILTERS, BEAUTY, PORTRAIT }
 private Page current=Page.FILTERS;
 private final LinearLayout filters,beauty,portrait,strip;
 private final HorizontalScrollView scroller;
 private final Button filterTab,beautyTab,portraitTab,reset;
 private final Switch follow;
 private final TextView subjectStatus;
 private final Level strength,smooth,glow,blur;
 private final TextView faceStatus;

 LookPanel(Studio host,CameraUi ui,CameraSetup camera){
  super(host);
  this.ui=ui;
  this.camera=camera;
  setVisibility(GONE);
  setAccessibilityPaneTitle("Filtres, beauté et portrait");
  GradientDrawable surface=new GradientDrawable();
  surface.setColor(0xf8101b1a);
  surface.setCornerRadius(dp(24));
  surface.setStroke(dp(1),0x30c3ffec);
  setBackground(surface);
  setPadding(0,dp(6),0,dp(6));
  LinearLayout content=column();
  addView(content);
  LinearLayout tabs=new LinearLayout(host);
  tabs.setGravity(Gravity.CENTER_VERTICAL);
  tabs.setPadding(dp(10),0,dp(6),0);
  content.addView(tabs);
  filterTab=ui.button("Filtres",v->page(Page.FILTERS));
  beautyTab=ui.button("Beauté",v->page(Page.BEAUTY));
  portraitTab=ui.button("Portrait",v->page(Page.PORTRAIT));
  tabs.addView(filterTab,new LinearLayout.LayoutParams(0,-2,1));
  tabs.addView(beautyTab,new LinearLayout.LayoutParams(0,-2,1));
  tabs.addView(portraitTab,new LinearLayout.LayoutParams(0,-2,1));
  tabs.addView(new View(host),new LinearLayout.LayoutParams(dp(10),1));
  reset=icon("Réinitialiser tous les effets",R.drawable.ic_reset,v->choose(CameraLook.ORIGINAL));
  tabs.addView(reset,new LinearLayout.LayoutParams(dp(48),dp(48)));
  tabs.addView(icon("Fermer les effets",R.drawable.ic_close,v->ui.dismissEffects()),
    new LinearLayout.LayoutParams(dp(48),dp(48)));

  filters=column();
  content.addView(filters);
  scroller=new HorizontalScrollView(host);
  scroller.setHorizontalScrollBarEnabled(false);
  scroller.setClipToPadding(false);
  scroller.setPadding(dp(10),dp(8),dp(10),0);
  filters.addView(scroller);
  strip=new LinearLayout(host);
  scroller.addView(strip);
  for(Filter filter:Filter.values())strip.addView(new Tile(filter));
  strength=new Level("Intensité",100,v->{
   CameraLook old=camera.look;
   choose(old.color(old.filter(),v));
  });
  filters.addView(strength);
  beauty=column();
  content.addView(beauty);
  faceStatus=new TextView(host);
  faceStatus.setTextColor(0xffbdceca);
  faceStatus.setTextSize(13);
  faceStatus.setGravity(Gravity.CENTER);
  faceStatus.setPadding(dp(14),dp(14),dp(14),dp(8));
  beauty.addView(faceStatus);
  smooth=new Level("Lissage",0,v->{
   CameraLook old=camera.look;
   choose(old.beauty(v,old.glow()));
  });
  glow=new Level("Éclat",0,v->{
   CameraLook old=camera.look;
   choose(old.beauty(old.smooth(),v));
  });
  beauty.addView(smooth);
  beauty.addView(glow);
  faceCount(0);

  portrait=column();
  content.addView(portrait);
  follow=ui.cameraSwitch("Cadrage auto");
  follow.setOnCheckedChangeListener((v,enabled)->{
   if(camera.look.autoFrame()!=enabled)choose(camera.look.portrait(enabled,camera.look.blur()));
  });
  var margin=new LinearLayout.LayoutParams(-1,-2);
  margin.setMargins(dp(18),dp(6),dp(18),0);
  portrait.addView(follow,margin);
  subjectStatus=new TextView(host);
  subjectStatus.setTextSize(13);
  subjectStatus.setPadding(dp(18),0,dp(18),dp(10));
  portrait.addView(subjectStatus);
  subject(LookProcessor.Subject.OFF);
  View divider=new View(host);
  divider.setBackgroundColor(0x21d2ffed);
  var rule=new LinearLayout.LayoutParams(-1,dp(1));
  rule.setMargins(dp(18),0,dp(18),dp(4));
  portrait.addView(divider,rule);
  blur=new Level("Flou d’arrière-plan",0,v->choose(camera.look.portrait(camera.look.autoFrame(),v)),true);
  portrait.addView(blur);
 }

 private int dp(int value){return ui.dp(value);}

 private LinearLayout column(){
  LinearLayout layout=new LinearLayout(getContext());
  layout.setOrientation(LinearLayout.VERTICAL);
  return layout;
 }

 private Button icon(String label,int drawable,OnClickListener listener){
  Button b=ui.button("",listener);
  b.setContentDescription(label);
  b.setCompoundDrawablesWithIntrinsicBounds(drawable,0,0,0);
  b.setPadding(dp(12),0,dp(12),0);
  return b;
 }

 void open(){
  setVisibility(VISIBLE);
  page(current);
  update();
 }

 void close(){
  setVisibility(GONE);
  thumbnail(null);
 }

 void faceCount(int n){
  faceStatus.setText(n<0?"Retouche des tons de peau":n==0?"En attente d’un visage":
    n==1?"Visage détecté":n+" visages détectés");
  faceStatus.setTextColor(n>0?CameraUi.MINT:0xffbdceca);
 }

 void thumbnail(Bitmap image){
  for(int i=0;i<strip.getChildCount();i++)((Tile)strip.getChildAt(i)).image(image);
 }

 void subject(LookProcessor.Subject status){
  String text=switch(status){
   case OFF->"Le cadre suit les personnes à l’image.";
   case STARTING->"Détection en cours…";
   case FOUND->"Personne détectée";
   case EMPTY->"En attente d’une personne";
   case ERROR->"Silhouette indisponible";
  };
  subjectStatus.setText(text);
  subjectStatus.setTextColor(status==LookProcessor.Subject.FOUND?CameraUi.MINT:0xffbdceca);
 }

 private void page(Page next){
  current=next;
  tab(filterTab,current==Page.FILTERS);
  tab(beautyTab,current==Page.BEAUTY);
  tab(portraitTab,current==Page.PORTRAIT);
  filters.setVisibility(current==Page.FILTERS?VISIBLE:GONE);
  beauty.setVisibility(current==Page.BEAUTY?VISIBLE:GONE);
  portrait.setVisibility(current==Page.PORTRAIT?VISIBLE:GONE);
  camera.browse(current==Page.FILTERS);
  scrollTo(0,0);
  if(current==Page.FILTERS)post(()->center(false));
 }

 void cameraChanged(){
  thumbnail(null);
  faceCount(0);
  subject(LookProcessor.Subject.OFF);
  if(getVisibility()==VISIBLE){
   camera.browse(current==Page.FILTERS);
   update();
  }
 }

 private void tab(Button button,boolean selected){
  button.setSelected(selected);
  button.setTextSize(15);
  button.setTextColor(selected?CameraUi.MINT:CameraUi.WHITE);
  button.setTypeface(Typeface.DEFAULT,selected?Typeface.BOLD:Typeface.NORMAL);
  button.setBackground(ui.surface(selected?0xff223d36:0x01101b1a,0x4672ffdc,18));
 }

 private void choose(CameraLook look){
  camera.select(look);
  update();
  ui.effectLabel();
 }

 private void update(){
  CameraLook look=camera.look;
  reset.setEnabled(!CameraLook.ORIGINAL.equals(look));
  reset.setAlpha(reset.isEnabled()?1f:0.45f);
  for(int i=0;i<strip.getChildCount();i++){
   Tile tile=(Tile)strip.getChildAt(i);
   boolean selected=tile.filter==look.filter();
   if(tile.isSelected()==selected)continue;
   tile.setSelected(selected);
   tile.setTextColor(selected?CameraUi.MINT:CameraUi.WHITE);
   tile.setTypeface(Typeface.DEFAULT,selected?Typeface.BOLD:Typeface.NORMAL);
   if(selected && current==Page.FILTERS)post(()->center(true));
  }
  boolean color=look.filter()!=Filter.ORIGINAL;
  strength.set(color?look.intensity():0,color);
  smooth.set(look.smooth(),true);
  glow.set(look.glow(),true);
  follow.setChecked(look.autoFrame());
  blur.set(look.blur(),true);
 }

 private void center(boolean animate){
  View tile=strip.getChildAt(camera.look.filter().ordinal());
  int x=tile.getLeft()+(tile.getWidth()-scroller.getWidth())/2+scroller.getPaddingLeft();
  if(animate && android.animation.ValueAnimator.areAnimatorsEnabled())scroller.smoothScrollTo(x,0);
  else scroller.scrollTo(x,0);
 }

 @Override protected void onMeasure(int width,int height){
  int max=getRootView().getHeight()-dp(300);
  if(max>0)height=MeasureSpec.makeMeasureSpec(Math.min(MeasureSpec.getSize(height),max),MeasureSpec.AT_MOST);
  super.onMeasure(width,height);
 }

 private final class Level extends LinearLayout {
  private final SeekBar slider;
  private final Button amount;
  Level(String name,int initial,IntConsumer change){this(name,initial,change,false);}
  Level(String name,int initial,IntConsumer change,boolean stacked){
   super(LookPanel.this.getContext());
   setGravity(Gravity.CENTER_VERTICAL);
   setPadding(dp(18),0,dp(16),0);
   TextView label=new TextView(getContext());
   label.setText(name);
   label.setTextSize(15);
   label.setTextColor(CameraUi.WHITE);
   label.setMinWidth((int)Math.ceil(label.getPaint().measureText("Intensité")));
   if(stacked){
    setOrientation(VERTICAL);
    label.setPadding(0,dp(6),0,0);
   }
   addView(label,new LinearLayout.LayoutParams(stacked?-1:-2,-2));
   LinearLayout controls=new LinearLayout(getContext());
   controls.setGravity(Gravity.CENTER_VERTICAL);
   addView(controls,new LinearLayout.LayoutParams(stacked?-1:0,-2,stacked?0:1));
   slider=new SeekBar(getContext());
   slider.setMax(100);
   slider.setContentDescription(name);
   slider.setProgressTintList(ColorStateList.valueOf(CameraUi.MINT));
   slider.setThumbTintList(ColorStateList.valueOf(CameraUi.MINT));
   slider.setProgressBackgroundTintList(ColorStateList.valueOf(0xff718681));
   controls.addView(slider,new LinearLayout.LayoutParams(0,dp(48),1));
   amount=ui.button("",v->change.accept(initial));
   amount.setTextColor(CameraUi.MINT);
   amount.setTextSize(14);
   amount.setGravity(Gravity.CENTER);
   amount.setMinWidth(dp(54));
   amount.setMinimumWidth(dp(54));
   amount.setContentDescription("Réinitialiser "+name.toLowerCase(java.util.Locale.FRENCH));
   controls.addView(amount,new LinearLayout.LayoutParams(-2,-2));
   slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
    @Override public void onStartTrackingTouch(SeekBar bar){}
    @Override public void onStopTrackingTouch(SeekBar bar){}
    @Override public void onProgressChanged(SeekBar bar,int progress,boolean user){
     if(user)change.accept(progress);
    }
   });
  }
  void set(int value,boolean enabled){
   slider.setEnabled(enabled);
   amount.setEnabled(enabled);
   setAlpha(enabled?1f:0.54f);
   if(slider.getProgress()!=value)slider.setProgress(value);
   String text=value+" %";
   amount.setText(text);
   slider.setStateDescription(text);
  }
 }

 // Keep the platform button for Studio’s native Material theme.
 @android.annotation.SuppressLint("AppCompatCustomView")
 private final class Tile extends Button {
  private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
  private final Paint outline=new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Filter filter;
  private final Shader palette;
  private final int size;
  private BitmapShader preview;

  Tile(Filter filter){
   super(LookPanel.this.getContext());
   this.filter=filter;
   size=dp(56);
   palette=new LinearGradient(0,0,size,0,
     new int[]{0xff184f57,0xff6baea1,0xffe1ddbd,0xffe8a47f,0xffa65b54},null,Shader.TileMode.CLAMP);
   paint.setColorFilter(filter.thumbnail);
   outline.setStyle(Paint.Style.STROKE);
   outline.setColor(CameraUi.MINT);
   outline.setStrokeWidth(dp(2));
   setStateListAnimator(null);
   setBackground(ui.surface(0x01101b1a,0x4472ffdc,16));
   setMinWidth(dp(74));
   setMinimumWidth(dp(74));
   setText(filter.label);
   setAllCaps(false);
   setLetterSpacing(0);
   setTextSize(13);
   setTextColor(CameraUi.WHITE);
   setGravity(Gravity.CENTER_HORIZONTAL);
   setPadding(dp(7),dp(68),dp(7),dp(3));
   setContentDescription("Filtre "+filter.label);
   setOnClickListener(v->{
    CameraLook old=camera.look;
    int strength=filter==Filter.ORIGINAL || old.intensity()==0?100:old.intensity();
    choose(old.color(filter,strength));
   });
  }

  void image(Bitmap bitmap){
   preview=null;
   paint.setShader(null);
   if(bitmap!=null){
    preview=new BitmapShader(bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
    Matrix matrix=new Matrix();
    matrix.setScale(size/(float)bitmap.getWidth(),size/(float)bitmap.getHeight());
    preview.setLocalMatrix(matrix);
   }
   invalidate();
  }

  @Override protected void onDraw(Canvas canvas){
   super.onDraw(canvas);
   canvas.save();
   canvas.translate((getWidth()-size)/2f,dp(5));
   paint.setShader(preview==null?palette:preview);
   canvas.drawRoundRect(0,0,size,size,dp(13),dp(13),paint);
   if(preview!=null){
    paint.setShader(palette);
    canvas.drawRoundRect(dp(6),size-dp(6),size-dp(6),size-dp(3),dp(2),dp(2),paint);
   }
   if(isSelected()){
    int edge=dp(3);
    canvas.drawRoundRect(-edge,-edge,size+edge,size+edge,dp(16),dp(16),outline);
   }
   canvas.restore();
  }
 }
}
