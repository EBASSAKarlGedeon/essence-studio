package ee.studio;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import ee.studio.CameraUi.Delay;
import ee.studio.CameraSetup.Frame;
import ee.studio.CameraSetup.Options;
import ee.studio.CameraSetup.Stabilizer;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** Inline controls above the shutter. Android Back closes just this panel. */
final class QuickSettings extends ScrollView {
 private final CameraUi ui;
 private final CameraSetup camera;
 private final LinearLayout rows,shooting,options;
 private final Switch tracking,level,volume,palm,keepLens,keepLook,keepEv;
 private final Switch stabilization,grid,mirror,framing;
 private final ExposureBar brightness;
 private final Button shootingTab,videoTab,optionsTab;
 private boolean refreshing;
 private final TextView detail;
 private CameraSetup.Lens lens;
 private static final int INK=0xff092d24;

 QuickSettings(Studio host,CameraUi ui,CameraSetup camera){
  super(host);
  this.ui=ui;
  this.camera=camera;
  setVisibility(GONE);
  setAccessibilityPaneTitle("Réglages");
  GradientDrawable surface=new GradientDrawable();
  surface.setColor(0xf8101b1a);
  surface.setCornerRadius(dp(24));
  surface.setStroke(dp(1),0x30c3ffec);
  setBackground(surface);
  setPadding(dp(14),dp(8),dp(14),dp(8));
  LinearLayout content=new LinearLayout(host);
  content.setOrientation(LinearLayout.VERTICAL);
  addView(content);
  LinearLayout tabs=new LinearLayout(host);
  shootingTab=ui.button("Prise de vue",v->showVideo(false));
  videoTab=ui.button("Vidéo",v->showVideo(true));
  options=new LinearLayout(host);
  optionsTab=ui.button("Options",v->page(options));
  tabs.addView(shootingTab,new LinearLayout.LayoutParams(0,-2,1.35f));
  tabs.addView(videoTab,new LinearLayout.LayoutParams(0,-2,1));
  tabs.addView(optionsTab,new LinearLayout.LayoutParams(0,-2,1));
  content.addView(tabs);
  shooting=new LinearLayout(host);
  shooting.setOrientation(LinearLayout.VERTICAL);
  content.addView(shooting);
  rows=new LinearLayout(host);
  rows.setOrientation(LinearLayout.VERTICAL);
  content.addView(rows);
  options.setOrientation(LinearLayout.VERTICAL);
  content.addView(options);

  choices(shooting,"Minuteur",Arrays.asList(Delay.values()),d->d.seconds+" s",d->{
   ui.delay(d);
   refresh();
  });
  TextView light=new TextView(host);
  light.setText(R.string.exposure_label);
  light.setTextSize(15);
  light.setTextColor(CameraUi.WHITE);
  light.setPadding(0,dp(10),0,0);
  shooting.addView(light);
  brightness=new ExposureBar(host,ui,camera);
  shooting.addView(brightness);
  divider(shooting);
  tracking=aid(shooting,"Suivi autofocus",CameraAids.TRACK);
  note(shooting,"Touchez un sujet pour faire le point. Maintenez le doigt pour verrouiller le point et l’exposition.",false);
  divider(shooting);
  framing=toggle("Cadrage auto",enabled->{
   camera.setFraming(enabled);
   refresh();
  });
  shooting.addView(framing);
  divider(shooting);
  grid=toggle("Grille de composition",ui::grid);
  shooting.addView(grid);
  divider(shooting);
  level=aid(shooting,"Niveau d’horizon",CameraAids.LEVEL);
  divider(shooting);
  mirror=toggle("Miroir avant · aperçu et vidéo",checked->{
   Options o=camera.active;
   if(o.front())camera.apply(new Options(true,o.frame(),o.quality(),o.fps(),o.steady(),checked));
  });
  shooting.addView(mirror);
  note(options,"Déclenchement",true);
  volume=aid(options,"Touches de volume",CameraAids.VOLUME);
  note(options,"Appuyez sur + ou − pour démarrer ou arrêter la vidéo.",false);
  divider(options);
  palm=aid(options,"Déclenchement par la paume",CameraAids.PALM);
  note(options,"Caméra avant · gardez la main ouverte une seconde pour lancer le minuteur ou filmer.",false);
  divider(options);
  note(options,"Réglages à conserver",true);
  keepLens=remember("Dernière caméra utilisée",CameraMemory.LENS);
  keepLook=remember("Filtres, beauté et portrait",CameraMemory.LOOK);
  keepEv=remember("Exposition par caméra",CameraMemory.EV);
  stabilization=toggle("Stabilisation vidéo",checked->{
   Options o=camera.active;
   camera.apply(new Options(o.front(),o.frame(),o.quality(),o.fps(),checked,o.mirror()));
  });
  showVideo(false);
  detail=new TextView(host);
  detail.setTextSize(13);
  detail.setTextColor(0xffbdceca);
  detail.setPadding(0,0,0,dp(8));
 }

 private int dp(int n){return ui.dp(n);}

 private Switch toggle(String name,Consumer<Boolean> apply){
  Switch control=ui.cameraSwitch(name);
  control.setOnCheckedChangeListener((v,checked)->{
   if(!refreshing && camera.editable())apply.accept(checked);
  });
  return control;
 }

 private Switch aid(LinearLayout parent,String label,String key){
  Switch control=toggle(label,on->ui.aids.toggle(key,on));
  parent.addView(control);
  return control;
 }

 private Switch remember(String label,String key){
  Switch control=toggle(label,on->camera.memory.keep(key,on,camera));
  options.addView(control);
  return control;
 }

 private void note(LinearLayout parent,String message,boolean title){
  TextView text=new TextView(getContext());
  text.setText(message);
  text.setTextSize(title?14:13);
  text.setTextColor(title?CameraUi.MINT:0xffbdceca);
  if(title)text.setTypeface(Typeface.DEFAULT_BOLD);
  text.setPadding(0,title?dp(14):0,dp(4),title?dp(2):dp(10));
  parent.addView(text);
 }

 void showVideo(boolean video){page(video?rows:shooting);}

 private void page(LinearLayout current){
  shooting.setVisibility(current==shooting?VISIBLE:GONE);
  rows.setVisibility(current==rows?VISIBLE:GONE);
  options.setVisibility(current==options?VISIBLE:GONE);
  tab(shootingTab,current==shooting);
  tab(videoTab,current==rows);
  tab(optionsTab,current==options);
  scrollTo(0,0);
 }

 private void tab(Button button,boolean active){
  button.setSelected(active);
  button.setTextSize(15);
  button.setTextColor(active?CameraUi.MINT:CameraUi.WHITE);
  button.setBackground(ui.surface(active?0xff223d36:0x010b1613,0x4672ffdc,18));
 }

 void exposureChanged(){brightness.refresh();}

 @Override protected void onMeasure(int width,int height){
  int max=getRootView().getHeight()-dp(300);
  if(max>0)height=MeasureSpec.makeMeasureSpec(Math.min(MeasureSpec.getSize(height),max),MeasureSpec.AT_MOST);
  super.onMeasure(width,height);
 }

 void refresh(){
  if(camera.active==null)return;
  if(lens!=camera.lens()){
   lens=camera.lens();
   rows.removeAllViews();
   choices(rows,"Durée",Arrays.asList(CameraUi.Length.values()),item->item.label,item->{
    ui.length(item);
    refresh();
   });
   note(rows,"Défaut : durée du son. Pour une durée fixe, le son se répète si nécessaire.",false);
   choices(rows,"Format",Arrays.asList(Frame.values()),Frame::label,frame->{
    Options o=camera.active;
    camera.apply(new Options(o.front(),frame,o.quality(),o.fps(),o.steady(),o.mirror()));
   });
   choices(rows,"Résolution",lens.qualities,CameraSetup::name,quality->{
    Options o=camera.active;
    camera.apply(new Options(o.front(),o.frame(),quality,o.fps(),o.steady(),o.mirror()));
   });
   choices(rows,"Images/s",lens.rates,fps->fps==0?"Auto":String.valueOf(fps),fps->{
    Options o=camera.active;
    camera.apply(new Options(o.front(),o.frame(),o.quality(),fps,o.steady(),o.mirror()));
   });
   rows.addView(stabilization,new LinearLayout.LayoutParams(-1,-2));
   rows.addView(detail,new LinearLayout.LayoutParams(-1,-2));
  }
  Options o=camera.active;
  updateChoices(rows,o);
  updateChoices(shooting,o);
  brightness.refresh();
  refreshing=true;
  framing.setChecked(camera.look.autoFrame());
  grid.setChecked(ui.grid());
  tracking.setEnabled(lens.af);
  tracking.setAlpha(lens.af?1f:0.55f);
  tracking.setChecked(lens.af && ui.aids.enabled(CameraAids.TRACK));
  tracking.setText(lens.af?"Suivi autofocus":"Suivi autofocus indisponible");
  level.setEnabled(ui.aids.level.available());
  level.setChecked(level.isEnabled() && ui.aids.enabled(CameraAids.LEVEL));
  volume.setChecked(ui.aids.enabled(CameraAids.VOLUME));
  palm.setChecked(ui.aids.enabled(CameraAids.PALM));
  keepLens.setChecked(camera.memory.keeps(CameraMemory.LENS));
  keepLook.setChecked(camera.memory.keeps(CameraMemory.LOOK));
  keepEv.setChecked(camera.memory.keeps(CameraMemory.EV));
  mirror.setChecked(o.front() && o.mirror());
  mirror.setEnabled(o.front() && camera.editable());
  mirror.setText(o.front()?"Miroir avant · aperçu et vidéo":"Miroir · caméra avant uniquement");
  mirror.setAlpha(o.front()?1f:0.6f);
  boolean supported=lens.stabilizer!=Stabilizer.NONE;
  stabilization.setEnabled(supported && camera.editable());
  stabilization.setChecked(o.steady());
  refreshing=false;
  stabilization.setText(lens.stabilizer==Stabilizer.OPTICAL?"Stabilisation optique":"Stabilisation vidéo");
  detail.setVisibility(supported?GONE:VISIBLE);
  detail.setText(o.front()?"Indisponible sur la caméra avant":"Indisponible sur la caméra arrière");
 }

 private <T> void choices(LinearLayout parent,String label,List<T> items,Function<T,String> format,Consumer<T> select){
  LinearLayout group=new LinearLayout(getContext());
  group.setGravity(Gravity.CENTER_VERTICAL);
  group.setPadding(0,dp(4),0,dp(4));
  var config=getResources().getConfiguration();
  boolean stacked=config.screenWidthDp < (150+items.size()*56)*config.fontScale;
  if(stacked)group.setOrientation(LinearLayout.VERTICAL);
  TextView title=new TextView(getContext());
  title.setText(label);
  title.setTextColor(CameraUi.WHITE);
  title.setTextSize(15);
  if(stacked)title.setPadding(0,dp(6),0,dp(4));
  group.addView(title,new LinearLayout.LayoutParams(stacked?-1:dp(96),-2));
  LinearLayout line=null;
  int columns=stacked?Math.max(2,(int)((config.screenWidthDp-48)/(60*config.fontScale))):items.size();
  for(int i=0;i<items.size();i++){
   if(i%columns==0){
    line=new LinearLayout(getContext());
    group.addView(line,new LinearLayout.LayoutParams(-1,-2));
   }
   T value=items.get(i);
   String name=format.apply(value);
   Button option=ui.button(name,v->select.accept(value));
   option.setTag(value);
   option.setContentDescription(label+", "+name);
   option.setTextSize(14);
   option.setMinHeight(dp(48));
   option.setPadding(0,dp(6),0,dp(6));
   LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);
   p.setMargins(dp(2),0,dp(2),0);
   line.addView(option,p);
  }
  parent.addView(group,new LinearLayout.LayoutParams(-1,-2));
  divider(parent);
 }

 private void divider(LinearLayout parent){
  View divider=new View(getContext());
  divider.setBackgroundColor(0x21d2ffed);
  parent.addView(divider,new LinearLayout.LayoutParams(-1,dp(1)));
 }

 private void updateChoices(LinearLayout parent,Options o){
  for(int i=0;i<parent.getChildCount();i++){
   View child=parent.getChildAt(i);
   if(child instanceof LinearLayout group)updateChoices(group,o);
   if(!(child instanceof Button b) || b.getTag()==null)continue;
   Object value=b.getTag();
   boolean selected=value==o.frame() || value==o.quality() || value.equals(o.fps()) || value==ui.delay() || value==ui.length();
   b.setSelected(selected);
   b.setEnabled(camera.editable());
   b.setTextColor(selected?INK:CameraUi.WHITE);
   b.setTypeface(Typeface.DEFAULT,selected?Typeface.BOLD:Typeface.NORMAL);
   b.setBackground(ui.surface(selected?CameraUi.MINT:0x01101b1a,0x4770eaca,16));
  }
 }
}
